package dev.masterlxz.oficina.checkpoint;

import dev.masterlxz.oficina.checkpoint.remote.CheckpointNetwork;
import dev.masterlxz.oficina.checkpoint.remote.RemoteCheckpointService;
import dev.masterlxz.oficina.checkpoint.remote.RemoteProtocol;
import dev.masterlxz.oficina.checkpoint.remote.RemoteRequestPayload;
import dev.masterlxz.oficina.checkpoint.remote.RemoteUploadAssembler;
import dev.masterlxz.oficina.checkpoint.remote.RemoteUploadPayload;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-side lifecycle hooks: pending checkpoint actions are applied when the
 * dedicated server stops, after the world is closed and session.lock is
 * released; the next start then reads the files left by the action.
 */
public final class CheckpointServer {
	private static final Map<UUID, RemoteUploadAssembler> UPLOADS = new HashMap<>();

	private CheckpointServer() {
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STARTING.register(CheckpointServer::onServerStarting);
		ServerLifecycleEvents.SERVER_STOPPED.register(CheckpointServer::onServerStopped);
		ServerPlayNetworking.registerGlobalReceiver(RemoteRequestPayload.TYPE, CheckpointServer::onRemoteRequest);
		ServerPlayNetworking.registerGlobalReceiver(RemoteUploadPayload.TYPE, CheckpointServer::onRemoteUpload);
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			synchronized (UPLOADS) {
				UPLOADS.remove(handler.getPlayer().getUUID());
			}
		});
	}

	static void onRemoteRequest(RemoteRequestPayload payload, ServerPlayNetworking.Context context) {
		MinecraftServer server = context.server();
		ServerPlayer player = context.player();
		if (server == null || player == null || !server.isDedicatedServer()) {
			return;
		}
		boolean allowed = player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
		byte[] response;
		try {
			response = RemoteCheckpointService.handleRequest(payload.data(), true, allowed,
					server.getWorldPath(LevelResource.ROOT),
					PendingRestore.path(server.getServerDirectory()),
					() -> server.saveEverything(false, true, true));
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Remote checkpoint request failed", t);
			return;
		}
		if (response == null) {
			return;
		}
		try {
			CheckpointNetwork.sendResponse(player, payload.requestId(), response);
		} catch (Throwable t) {
			CheckpointMod.LOGGER.warn("Could not send the checkpoint response", t);
		}
	}

	static void onRemoteUpload(RemoteUploadPayload payload, ServerPlayNetworking.Context context) {
		MinecraftServer server = context.server();
		ServerPlayer player = context.player();
		if (server == null || player == null || !server.isDedicatedServer()) {
			return;
		}
		boolean allowed = player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
		if (!allowed) {
			if (payload.chunkIndex() == 0) {
				sendUploadError(player, payload.requestId(), RemoteCheckpointService.NEED_CHEATS);
			}
			return;
		}
		UUID uuid = player.getUUID();
		RemoteUploadAssembler assembler;
		synchronized (UPLOADS) {
			assembler = UPLOADS.computeIfAbsent(uuid, id -> new RemoteUploadAssembler());
		}
		byte[] request;
		try {
			Optional<byte[]> complete = assembler.accept(payload.requestId(), payload.chunkIndex(),
					payload.chunkCount(), payload.chunk());
			if (complete.isEmpty()) {
				return;
			}
			request = complete.get();
		} catch (RuntimeException e) {
			CheckpointMod.LOGGER.warn("Malformed checkpoint upload from {}", uuid, e);
			sendUploadError(player, payload.requestId(), CheckpointText.error(null));
			return;
		}
		byte[] response;
		try {
			response = RemoteCheckpointService.handleRequest(request, true, allowed,
					server.getWorldPath(LevelResource.ROOT),
					PendingRestore.path(server.getServerDirectory()),
					() -> server.saveEverything(false, true, true));
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Remote checkpoint upload request failed", t);
			return;
		}
		if (response == null) {
			return;
		}
		try {
			CheckpointNetwork.sendResponse(player, payload.requestId(), response);
		} catch (Throwable t) {
			CheckpointMod.LOGGER.warn("Could not send the checkpoint response", t);
		}
	}

	private static void sendUploadError(ServerPlayer player, int requestId, String error) {
		if (requestId <= 0) {
			return;
		}
		try {
			CheckpointNetwork.sendResponse(player, requestId,
					RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(error)));
		} catch (Throwable t) {
			CheckpointMod.LOGGER.warn("Could not send the checkpoint upload error", t);
		}
	}

	static void onServerStarting(MinecraftServer server) {
		boolean dedicated = server.isDedicatedServer();
		if (!dedicated) {
			return;
		}
		Path pendingFile = PendingRestore.path(server.getServerDirectory());
		try {
			Optional<PendingRestore> pending = readPending(dedicated, pendingFile);
			if (pending.isPresent()) {
				CheckpointMod.LOGGER.warn(
						"Pending checkpoint action found at {}; it will be applied when this server stops; if a previous stop reported the action applied but could not delete this file, inspect the world and remove the file",
						pendingFile);
			}
		} catch (IOException | RuntimeException t) {
			CheckpointMod.LOGGER.error("Could not check pending action at {}: {}", pendingFile, t.getMessage(), t);
		}
	}

	static void onServerStopped(MinecraftServer server) {
		boolean dedicated = server.isDedicatedServer();
		if (!dedicated) {
			return;
		}
		synchronized (UPLOADS) {
			UPLOADS.clear();
		}
		Path pendingFile = PendingRestore.path(server.getServerDirectory());
		Path worldDir = server.getWorldPath(LevelResource.ROOT);
		try {
			Optional<PendingRestoreApplier.Applied> result = applyPending(dedicated, worldDir, pendingFile);
			if (result.isPresent()) {
				PendingRestoreApplier.Applied applied = result.get();
				RestoreResult restored = applied.result();
				if (applied.pending().action() == PendingRestore.Action.SWITCH) {
					if (restored.savedTimelineName().isPresent()) {
						CheckpointMod.LOGGER.info(
								"Pending switch applied: world is at checkpoint \"{}\"; the previous Main was kept as \"{}\"; the world at this checkpoint will be loaded on the next start",
								restored.target().message(), restored.savedTimelineName().get());
					} else {
						CheckpointMod.LOGGER.info(
								"Pending switch applied: world is at checkpoint \"{}\"; the world at this checkpoint will be loaded on the next start",
								restored.target().message());
					}
				} else if (restored.alreadyAtTarget()) {
					CheckpointMod.LOGGER.info("Pending restore: world is at checkpoint \"{}\"",
							restored.target().message());
				} else {
					CheckpointMod.LOGGER.info("Pending restore applied: world is back at checkpoint \"{}\"; it will be loaded on the next start",
							restored.target().message());
				}
			}
		} catch (IOException | RuntimeException t) {
			CheckpointMod.LOGGER.error("Pending checkpoint action error: {}", t.getMessage(), t);
			CheckpointMod.LOGGER.error(
					"If the pending action file is still at {}, inspect the world and fix or remove it before the next stop",
					pendingFile);
		}
	}

	static Optional<PendingRestore> readPending(boolean dedicatedServer, Path pendingFile) throws IOException {
		if (!dedicatedServer) {
			return Optional.empty();
		}
		return PendingRestore.read(pendingFile);
	}

	static Optional<PendingRestoreApplier.Applied> applyPending(boolean dedicatedServer, Path worldDir, Path pendingFile) throws IOException {
		if (!dedicatedServer) {
			return Optional.empty();
		}
		return PendingRestoreApplier.apply(worldDir, pendingFile);
	}
}
