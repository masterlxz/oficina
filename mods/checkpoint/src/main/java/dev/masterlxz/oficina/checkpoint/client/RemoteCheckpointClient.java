package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.remote.RemoteCapability;
import dev.masterlxz.oficina.checkpoint.remote.RemoteProtocol;
import dev.masterlxz.oficina.checkpoint.remote.RemoteRequestPayload;
import dev.masterlxz.oficina.checkpoint.remote.RemoteRequestRegistry;
import dev.masterlxz.oficina.checkpoint.remote.RemoteResponsePayload;
import dev.masterlxz.oficina.checkpoint.remote.RemoteUploadPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.function.BiConsumer;

/** Client side of the remote checkpoint requests (one pending callback per request id). */
final class RemoteCheckpointClient {
	private static final RemoteRequestRegistry REGISTRY = new RemoteRequestRegistry();
	private static final RemoteCapability CAPABILITY = new RemoteCapability();
	private static final Queue<Runnable> DEFERRED = new ArrayDeque<>();
	private static volatile boolean clearRequested;
	private static int capabilityRequestId = -1;
	private static int capabilityGeneration;

	private RemoteCheckpointClient() {
	}

	static boolean isAvailable() {
		return ClientPlayNetworking.canSend(RemoteRequestPayload.TYPE);
	}

	static int requestCapability(BiConsumer<RemoteProtocol.Response, String> callback) {
		if (capabilityRequestId >= 0) {
			REGISTRY.cancel(capabilityRequestId);
		}
		int generation = ++capabilityGeneration;
		int requestId = send(RemoteProtocol.Kind.CAPABILITY, "", (response, error) -> {
			if (generation != capabilityGeneration) {
				return;
			}
			CAPABILITY.apply(response, error);
			callback.accept(response, error);
		});
		capabilityRequestId = requestId;
		return requestId;
	}

	static boolean capabilityVisible() {
		return CAPABILITY.visible();
	}

	static boolean capabilityLegacy() {
		return CAPABILITY.access() == RemoteCapability.Access.LEGACY;
	}

	static boolean hasFeature(int feature) {
		return CAPABILITY.hasFeature(feature);
	}

	static int list(String timelineId, BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(RemoteProtocol.Kind.LIST, timelineId, callback);
	}

	static int save(String name, BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(RemoteProtocol.Kind.SAVE, name, callback);
	}

	static int saveWithScreenshot(String name, byte[] png, BiConsumer<RemoteProtocol.Response, String> callback) {
		return sendUpload(RemoteProtocol.Kind.SAVE_SCREENSHOT, name, null, png, callback);
	}

	static int edit(String hash, String name, byte[] png, BiConsumer<RemoteProtocol.Response, String> callback) {
		if (png == null) {
			return send(RemoteProtocol.Kind.EDIT, hash, name, callback);
		}
		return sendUpload(RemoteProtocol.Kind.EDIT, hash, name, png, callback);
	}

	private static int sendUpload(RemoteProtocol.Kind kind, String argument, String secondArgument, byte[] png,
			BiConsumer<RemoteProtocol.Response, String> callback) {
		byte[] data;
		try {
			data = RemoteProtocol.encodeRequest(kind, argument, secondArgument, png);
		} catch (RuntimeException e) {
			String error = CheckpointText.error(e);
			DEFERRED.add(() -> callback.accept(null, error));
			return -1;
		}
		int requestId;
		try {
			requestId = REGISTRY.begin(kind, callback);
		} catch (RuntimeException e) {
			String error = CheckpointText.error(e);
			DEFERRED.add(() -> callback.accept(null, error));
			return -1;
		}
		try {
			List<byte[]> chunks = RemoteProtocol.splitUploadChunks(data);
			for (int i = 0; i < chunks.size(); i++) {
				ClientPlayNetworking.send(new RemoteUploadPayload(requestId, i, chunks.size(), chunks.get(i)));
			}
		} catch (Throwable t) {
			String error = CheckpointText.error(t);
			DEFERRED.add(() -> REGISTRY.fail(requestId, error));
		}
		return requestId;
	}

	static int thumbnails(List<String> hashes, BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(RemoteProtocol.Kind.THUMBNAILS, String.join(",", hashes), callback);
	}

	static int goBack(String hash, BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(RemoteProtocol.Kind.GO_BACK, hash, callback);
	}

	static int switchTimeline(String timelineId, BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(RemoteProtocol.Kind.SWITCH, timelineId, callback);
	}

	static int rename(String timelineId, String name, BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(RemoteProtocol.Kind.RENAME, timelineId, name, callback);
	}

	static int delete(String hash, String expectedMainTop,
			BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(RemoteProtocol.Kind.DELETE, hash, expectedMainTop, callback);
	}

	private static int send(RemoteProtocol.Kind kind, String argument,
			BiConsumer<RemoteProtocol.Response, String> callback) {
		return send(kind, argument, null, callback);
	}

	private static int send(RemoteProtocol.Kind kind, String argument, String secondArgument,
			BiConsumer<RemoteProtocol.Response, String> callback) {
		byte[] data;
		try {
			data = RemoteProtocol.encodeRequest(kind, argument, secondArgument);
		} catch (RuntimeException e) {
			String error = CheckpointText.error(e);
			DEFERRED.add(() -> callback.accept(null, error));
			return -1;
		}
		int requestId;
		try {
			requestId = REGISTRY.begin(kind, callback);
		} catch (RuntimeException e) {
			String error = CheckpointText.error(e);
			DEFERRED.add(() -> callback.accept(null, error));
			return -1;
		}
		try {
			ClientPlayNetworking.send(new RemoteRequestPayload(requestId, data));
		} catch (Throwable t) {
			String error = CheckpointText.error(t);
			DEFERRED.add(() -> REGISTRY.fail(requestId, error));
		}
		return requestId;
	}

	static void onResponse(RemoteResponsePayload payload) {
		REGISTRY.accept(payload.requestId(), payload.chunkIndex(), payload.chunkCount(), payload.chunk());
	}

	static void tick() {
		if (clearRequested) {
			clearRequested = false;
			clear();
		}
		RuntimeException failure = null;
		Runnable task;
		while ((task = DEFERRED.poll()) != null) {
			try {
				task.run();
			} catch (RuntimeException e) {
				if (failure == null) {
					failure = e;
				}
			}
		}
		try {
			REGISTRY.expire();
		} catch (RuntimeException e) {
			if (failure == null) {
				failure = e;
			}
		}
		if (failure != null) {
			throw failure;
		}
	}

	static void cancel(int requestId) {
		if (requestId >= 0) {
			REGISTRY.cancel(requestId);
		}
	}

	static void requestClear() {
		clearRequested = true;
	}

	private static void clear() {
		DEFERRED.clear();
		REGISTRY.clear();
		capabilityRequestId = -1;
		capabilityGeneration++;
		CAPABILITY.reset();
	}
}
