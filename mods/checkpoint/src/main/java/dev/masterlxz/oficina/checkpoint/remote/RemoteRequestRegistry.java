package dev.masterlxz.oficina.checkpoint.remote;

import java.util.function.BiConsumer;

/** Correlates request ids and chunks with client callbacks, ignoring stale responses. */
public final class RemoteRequestRegistry {
	public int begin(BiConsumer<RemoteProtocol.Response, String> callback) {
		return 0;
	}

	public void accept(int requestId, int chunkIndex, int chunkCount, byte[] chunk) {
	}

	public void fail(int requestId, String error) {
	}

	public void clear() {
	}

	public boolean isPending(int requestId) {
		return false;
	}
}
