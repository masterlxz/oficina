package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.CheckpointText;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;

/** Correlates request ids and chunks with client callbacks, ignoring stale responses. */
public final class RemoteRequestRegistry {
	private final RemoteResponseAssembler assembler = new RemoteResponseAssembler();
	private final Map<Integer, BiConsumer<RemoteProtocol.Response, String>> callbacks = new HashMap<>();
	private int nextRequestId;

	public int begin(BiConsumer<RemoteProtocol.Response, String> callback) {
		if (callback == null) {
			throw new IllegalArgumentException("Missing callback.");
		}
		int requestId = nextRequestId + 1;
		if (requestId <= 0) {
			requestId = 1;
		}
		nextRequestId = requestId;
		callbacks.put(requestId, callback);
		assembler.expect(requestId);
		return requestId;
	}

	public void accept(int requestId, int chunkIndex, int chunkCount, byte[] chunk) {
		if (!callbacks.containsKey(requestId)) {
			return;
		}
		try {
			Optional<byte[]> complete = assembler.accept(requestId, chunkIndex, chunkCount, chunk);
			if (complete.isEmpty()) {
				return;
			}
			RemoteProtocol.Response response = RemoteProtocol.decodeResponse(complete.get());
			BiConsumer<RemoteProtocol.Response, String> callback = callbacks.remove(requestId);
			if (callback != null) {
				callback.accept(response, null);
			}
		} catch (RuntimeException e) {
			BiConsumer<RemoteProtocol.Response, String> callback = callbacks.remove(requestId);
			assembler.cancel(requestId);
			if (callback != null) {
				callback.accept(null, CheckpointText.error(e));
			}
		}
	}

	public void fail(int requestId, String error) {
		BiConsumer<RemoteProtocol.Response, String> callback = callbacks.remove(requestId);
		assembler.cancel(requestId);
		if (callback != null) {
			callback.accept(null, error);
		}
	}

	public void clear() {
		callbacks.clear();
		assembler.clear();
	}

	public boolean isPending(int requestId) {
		return callbacks.containsKey(requestId);
	}
}
