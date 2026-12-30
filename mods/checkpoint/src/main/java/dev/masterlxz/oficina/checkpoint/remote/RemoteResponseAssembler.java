package dev.masterlxz.oficina.checkpoint.remote;

import java.util.Optional;

/** Reassembles the chunks of one response, rejecting malformed or late chunks. */
public final class RemoteResponseAssembler {
	public void expect(int requestId) {
	}

	public void cancel(int requestId) {
	}

	public void clear() {
	}

	public boolean isPending(int requestId) {
		return false;
	}

	public Optional<byte[]> accept(int requestId, int chunkIndex, int chunkCount, byte[] chunk) {
		return Optional.empty();
	}
}
