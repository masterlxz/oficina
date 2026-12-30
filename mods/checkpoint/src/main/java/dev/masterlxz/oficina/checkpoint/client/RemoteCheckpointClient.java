package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.remote.RemoteProtocol;
import dev.masterlxz.oficina.checkpoint.remote.RemoteRequestPayload;
import dev.masterlxz.oficina.checkpoint.remote.RemoteRequestRegistry;
import dev.masterlxz.oficina.checkpoint.remote.RemoteResponsePayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

import java.util.function.BiConsumer;

/** Client side of the remote checkpoint requests (one pending callback per request id). */
final class RemoteCheckpointClient {
	private static final RemoteRequestRegistry REGISTRY = new RemoteRequestRegistry();

	private RemoteCheckpointClient() {
	}

	static boolean isAvailable() {
		return ClientPlayNetworking.canSend(RemoteRequestPayload.TYPE);
	}

	static int list(String timelineId, BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(RemoteProtocol.Kind.LIST, timelineId, callback);
	}

	static int save(String name, BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(RemoteProtocol.Kind.SAVE, name, callback);
	}

	private static int send(RemoteProtocol.Kind kind, String argument,
			BiConsumer<RemoteProtocol.Response, String> callback) {
		byte[] data;
		try {
			data = RemoteProtocol.encodeRequest(kind, argument);
		} catch (RuntimeException e) {
			failLater(callback, CheckpointText.error(e));
			return -1;
		}
		int requestId = REGISTRY.begin(kind, callback);
		try {
			ClientPlayNetworking.send(new RemoteRequestPayload(requestId, data));
		} catch (Throwable t) {
			String error = CheckpointText.error(t);
			Minecraft client = Minecraft.getInstance();
			if (client != null) {
				try {
					client.execute(() -> REGISTRY.fail(requestId, error));
				} catch (Throwable e) {
					REGISTRY.fail(requestId, error);
				}
			} else {
				REGISTRY.fail(requestId, error);
			}
		}
		return requestId;
	}

	private static void failLater(BiConsumer<RemoteProtocol.Response, String> callback, String error) {
		Minecraft client = Minecraft.getInstance();
		if (client != null) {
			try {
				client.execute(() -> callback.accept(null, error));
				return;
			} catch (Throwable ignored) {
			}
		}
		callback.accept(null, error);
	}

	static void onResponse(RemoteResponsePayload payload) {
		REGISTRY.accept(payload.requestId(), payload.chunkIndex(), payload.chunkCount(), payload.chunk());
	}

	static void tick() {
		REGISTRY.expire();
	}

	static void cancel(int requestId) {
		if (requestId >= 0) {
			REGISTRY.cancel(requestId);
		}
	}

	static void clear() {
		REGISTRY.clear();
	}
}
