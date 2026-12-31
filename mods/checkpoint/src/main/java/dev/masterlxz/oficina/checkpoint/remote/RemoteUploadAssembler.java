package dev.masterlxz.oficina.checkpoint.remote;

import java.util.Optional;

/** Reassembles chunked client uploads with a bounded pending count (pure, no Minecraft types). */
public final class RemoteUploadAssembler {
	public static final int MAX_PENDING = 4;

	public Optional<byte[]> accept(int requestId, int chunkIndex, int chunkCount, byte[] chunk) {
		return Optional.empty();
	}

	public void cancel(int requestId) {
	}

	public void clear() {
	}

	int pendingCount() {
		return 0;
	}
}
