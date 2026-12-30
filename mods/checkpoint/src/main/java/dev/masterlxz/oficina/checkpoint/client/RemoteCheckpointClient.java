package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.remote.RemoteProtocol;
import dev.masterlxz.oficina.checkpoint.remote.RemoteRequestPayload;
import dev.masterlxz.oficina.checkpoint.remote.RemoteRequestRegistry;
import dev.masterlxz.oficina.checkpoint.remote.RemoteResponsePayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.util.function.BiConsumer;

/** Client side of the remote checkpoint requests (one pending callback per request id). */
final class RemoteCheckpointClient {
	private static final RemoteRequestRegistry REGISTRY = new RemoteRequestRegistry();

	private RemoteCheckpointClient() {
	}

	static boolean isAvailable() {
		return ClientPlayNetworking.canSend(RemoteRequestPayload.TYPE);
	}

	static void list(String timelineId, BiConsumer<RemoteProtocol.Response, String> callback) {
		send(RemoteProtocol.Kind.LIST, timelineId, callback);
	}

	static void save(String name, BiConsumer<RemoteProtocol.Response, String> callback) {
		send(RemoteProtocol.Kind.SAVE, name, callback);
	}

	private static void send(RemoteProtocol.Kind kind, String argument,
			BiConsumer<RemoteProtocol.Response, String> callback) {
		byte[] data;
		try {
			data = RemoteProtocol.encodeRequest(kind, argument);
		} catch (RuntimeException e) {
			callback.accept(null, CheckpointText.error(e));
			return;
		}
		int requestId = REGISTRY.begin(callback);
		try {
			ClientPlayNetworking.send(new RemoteRequestPayload(requestId, data));
		} catch (Throwable t) {
			REGISTRY.fail(requestId, CheckpointText.error(t));
		}
	}

	static void onResponse(RemoteResponsePayload payload) {
		REGISTRY.accept(payload.requestId(), payload.chunkIndex(), payload.chunkCount(), payload.chunk());
	}

	static void clear() {
		REGISTRY.clear();
	}
}
