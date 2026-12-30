package dev.masterlxz.oficina.checkpoint.remote;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Reassembles the chunks of one response, rejecting malformed or late chunks. */
public final class RemoteResponseAssembler {
	private static final class Pending {
		private int chunkCount = -1;
		private byte[][] chunks;
		private int received;
	}

	private final Map<Integer, Pending> pending = new HashMap<>();

	public void expect(int requestId) {
		if (pending.containsKey(requestId)) {
			throw new IllegalArgumentException("Request is already pending.");
		}
		pending.put(requestId, new Pending());
	}

	public void cancel(int requestId) {
		pending.remove(requestId);
	}

	public void clear() {
		pending.clear();
	}

	public boolean isPending(int requestId) {
		return pending.containsKey(requestId);
	}

	public Optional<byte[]> accept(int requestId, int chunkIndex, int chunkCount, byte[] chunk) {
		Pending state = pending.get(requestId);
		if (state == null) {
			return Optional.empty();
		}
		try {
			if (chunkCount < 1 || chunkCount > RemoteProtocol.MAX_CHUNKS + 1) {
				throw new IllegalArgumentException("Invalid chunk count.");
			}
			if (chunkIndex < 0 || chunkIndex >= chunkCount) {
				throw new IllegalArgumentException("Invalid chunk index.");
			}
			if (chunk == null || chunk.length > RemoteProtocol.MAX_CHUNK_BYTES) {
				throw new IllegalArgumentException("Invalid chunk size.");
			}
			if (state.chunkCount == -1) {
				state.chunkCount = chunkCount;
				state.chunks = new byte[chunkCount][];
			} else if (state.chunkCount != chunkCount) {
				throw new IllegalArgumentException("Inconsistent chunk count.");
			}
			if (state.chunks[chunkIndex] != null) {
				throw new IllegalArgumentException("Duplicate chunk.");
			}
			state.chunks[chunkIndex] = chunk.clone();
			state.received++;
			if (state.received < state.chunkCount) {
				return Optional.empty();
			}
			int total = 0;
			for (byte[] part : state.chunks) {
				if (part == null) {
					throw new IllegalArgumentException("Missing chunk.");
				}
				total += part.length;
				if (total > RemoteProtocol.MAX_RESPONSE_BYTES) {
					throw new IllegalArgumentException("Response is too large.");
				}
			}
			byte[] response = new byte[total];
			int offset = 0;
			for (byte[] part : state.chunks) {
				System.arraycopy(part, 0, response, offset, part.length);
				offset += part.length;
			}
			pending.remove(requestId);
			return Optional.of(response);
		} catch (RuntimeException e) {
			pending.remove(requestId);
			throw e;
		}
	}
}
