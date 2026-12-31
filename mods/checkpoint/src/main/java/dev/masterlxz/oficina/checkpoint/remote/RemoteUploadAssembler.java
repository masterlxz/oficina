package dev.masterlxz.oficina.checkpoint.remote;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

/** Reassembles chunked client uploads with a bounded pending count (pure, no Minecraft types). */
public final class RemoteUploadAssembler {
	public static final int MAX_PENDING = 4;
	public static final long PENDING_TIMEOUT_NANOS = 120_000_000_000L;

	private static final class Pending {
		private int chunkCount = -1;
		private byte[][] chunks;
		private int received;
		private long deadlineNanos;
	}

	private final LongSupplier nowNanos;
	private final long pendingTimeoutNanos;
	private final Map<Integer, Pending> pending = new LinkedHashMap<>();

	public RemoteUploadAssembler() {
		this(System::nanoTime, PENDING_TIMEOUT_NANOS);
	}

	RemoteUploadAssembler(LongSupplier nowNanos, long pendingTimeoutNanos) {
		if (nowNanos == null || pendingTimeoutNanos < 0) {
			throw new IllegalArgumentException("Invalid upload assembler clock or timeout.");
		}
		this.nowNanos = nowNanos;
		this.pendingTimeoutNanos = pendingTimeoutNanos;
	}

	public Optional<byte[]> accept(int requestId, int chunkIndex, int chunkCount, byte[] chunk) {
		long now = nowNanos.getAsLong();
		purgeExpired(now);
		if (chunkCount < 1 || chunkCount > RemoteProtocol.MAX_UPLOAD_CHUNKS) {
			pending.remove(requestId);
			throw new IllegalArgumentException("Invalid chunk count.");
		}
		if (chunkIndex < 0 || chunkIndex >= chunkCount) {
			pending.remove(requestId);
			throw new IllegalArgumentException("Invalid chunk index.");
		}
		if (chunk == null || chunk.length < 1 || chunk.length > RemoteProtocol.MAX_CHUNK_BYTES) {
			pending.remove(requestId);
			throw new IllegalArgumentException("Invalid chunk size.");
		}
		Pending state = pending.get(requestId);
		if (state == null) {
			if (pending.size() >= MAX_PENDING) {
				Iterator<Integer> oldest = pending.keySet().iterator();
				oldest.next();
				oldest.remove();
			}
			state = new Pending();
			pending.put(requestId, state);
		}
		try {
			if (state.chunkCount == -1) {
				state.chunkCount = chunkCount;
				state.chunks = new byte[chunkCount][];
			} else if (state.chunkCount != chunkCount) {
				throw new IllegalArgumentException("Inconsistent chunk count.");
			}
			if (false && state.chunks[chunkIndex] != null) {
				throw new IllegalArgumentException("Duplicate chunk.");
			}
			state.chunks[chunkIndex] = chunk.clone();
			state.received++;
			state.deadlineNanos = pendingTimeoutNanos <= 0 || now > Long.MAX_VALUE - pendingTimeoutNanos
					? Long.MAX_VALUE : now + pendingTimeoutNanos;
			if (state.received < state.chunkCount) {
				return Optional.empty();
			}
			int total = 0;
			for (byte[] part : state.chunks) {
				if (part == null) {
					throw new IllegalArgumentException("Missing chunk.");
				}
				total += part.length;
				if (total > RemoteProtocol.MAX_UPLOAD_REQUEST_BYTES) {
					throw new IllegalArgumentException("Request is too large.");
				}
			}
			byte[] request = new byte[total];
			int offset = 0;
			for (byte[] part : state.chunks) {
				System.arraycopy(part, 0, request, offset, part.length);
				offset += part.length;
			}
			pending.remove(requestId);
			return Optional.of(request);
		} catch (RuntimeException e) {
			pending.remove(requestId);
			throw e;
		}
	}

	private void purgeExpired(long now) {
		Iterator<Map.Entry<Integer, Pending>> iterator = pending.entrySet().iterator();
		while (iterator.hasNext()) {
			if (now >= iterator.next().getValue().deadlineNanos) {
				iterator.remove();
			}
		}
	}

	public void cancel(int requestId) {
		pending.remove(requestId);
	}

	public void clear() {
		pending.clear();
	}

	int pendingCount() {
		return pending.size();
	}
}
