package dev.masterlxz.oficina.checkpoint;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Server-side lifecycle hooks: pending restores are applied when the dedicated
 * server stops, after the world is closed and session.lock is released; the
 * next start then reads the restored files.
 */
public final class CheckpointServer {
	private CheckpointServer() {
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STARTING.register(CheckpointServer::onServerStarting);
		ServerLifecycleEvents.SERVER_STOPPED.register(CheckpointServer::onServerStopped);
	}

	static void onServerStarting(MinecraftServer server) {
		if (!server.isDedicatedServer()) {
			return;
		}
		Path pendingFile = PendingRestore.path(server.getServerDirectory());
		try {
			Optional<PendingRestore> pending = PendingRestore.read(pendingFile);
			if (pending.isPresent()) {
				CheckpointMod.LOGGER.warn(
						"Pending checkpoint restore found at {}; it will be applied when this server stops",
						pendingFile);
			}
		} catch (IOException | RuntimeException t) {
			CheckpointMod.LOGGER.error("Could not check pending restore at {}: {}", pendingFile, t.getMessage(), t);
		}
	}

	static void onServerStopped(MinecraftServer server) {
		if (!server.isDedicatedServer()) {
			return;
		}
		Path pendingFile = PendingRestore.path(server.getServerDirectory());
		Path worldDir = server.getWorldPath(LevelResource.ROOT);
		try {
			var result = PendingRestoreApplier.apply(worldDir, pendingFile);
			if (result.isPresent()) {
				RestoreResult restored = result.get();
				if (restored.alreadyAtTarget()) {
					CheckpointMod.LOGGER.info("Pending restore: world already matches checkpoint \"{}\"",
							restored.target().message());
				} else {
					CheckpointMod.LOGGER.info("Pending restore applied: world is back at checkpoint \"{}\"; it will be loaded on the next start",
							restored.target().message());
				}
			}
		} catch (IOException | RuntimeException t) {
			CheckpointMod.LOGGER.error("Pending restore error: {}", t.getMessage(), t);
			CheckpointMod.LOGGER.error(
					"If the pending restore file is still at {}, inspect the world and fix or remove it before the next stop",
					pendingFile);
		}
	}
}
