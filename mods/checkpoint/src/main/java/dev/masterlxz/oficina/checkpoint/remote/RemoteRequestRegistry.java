package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.CheckpointText;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

/** Correlates request ids and chunks with client callbacks, ignoring stale responses. */
public final class RemoteRequestRegistry {
	public static final long DEFAULT_TIMEOUT_NANOS = 120_000_000_000L;
	static final int MAX_PENDING = 8;

	private static final class Pending {
		private final RemoteProtocol.Kind kind;
		private final BiConsumer<RemoteProtocol.Response, String> callback;
		private final long deadlineNanos;

		private Pending(RemoteProtocol.Kind kind, BiConsumer<RemoteProtocol.Response, String> callback,
				long deadlineNanos) {
			this.kind = kind;
			this.callback = callback;
			this.deadlineNanos = deadlineNanos;
		}
	}

	private final LongSupplier nowNanos;
	private final long timeoutNanos;
	private final RemoteResponseAssembler assembler = new RemoteResponseAssembler();
	private final Map<Integer, Pending> pending = new LinkedHashMap<>();
	private int nextRequestId;

	public RemoteRequestRegistry() {
		this(System::nanoTime, DEFAULT_TIMEOUT_NANOS);
	}

	RemoteRequestRegistry(LongSupplier nowNanos, long timeoutNanos) {
		if (nowNanos == null || timeoutNanos <= 0) {
			throw new IllegalArgumentException("Invalid registry clock or timeout.");
		}
		this.nowNanos = nowNanos;
		this.timeoutNanos = timeoutNanos;
	}

	public int begin(RemoteProtocol.Kind kind, BiConsumer<RemoteProtocol.Response, String> callback) {
		if (kind == null || callback == null) {
			throw new IllegalArgumentException("Missing kind or callback.");
		}
		if (pending.size() >= MAX_PENDING) {
			int oldest = pending.keySet().iterator().next();
			Pending evicted = pending.remove(oldest);
			assembler.cancel(oldest);
			if (evicted != null) {
				evicted.callback.accept(null, CheckpointText.error(null));
			}
		}
		int requestId;
		do {
			requestId = nextRequestId + 1;
			if (requestId <= 0) {
				requestId = 1;
			}
			nextRequestId = requestId;
		} while (pending.containsKey(requestId));
		assembler.expect(requestId);
		pending.put(requestId, new Pending(kind, callback, nowNanos.getAsLong() + timeoutNanos));
		return requestId;
	}

	public void accept(int requestId, int chunkIndex, int chunkCount, byte[] chunk) {
		Pending entry = pending.get(requestId);
		if (entry == null) {
			return;
		}
		RemoteProtocol.Response response = null;
		String error = null;
		try {
			Optional<byte[]> complete = assembler.accept(requestId, chunkIndex, chunkCount, chunk);
			if (complete.isEmpty()) {
				return;
			}
			RemoteProtocol.Response decoded = RemoteProtocol.decodeResponse(complete.get());
			if (decoded.ok() && decoded.kind() != entry.kind) {
				error = CheckpointText.error(null);
			} else {
				response = decoded;
			}
		} catch (RuntimeException e) {
			pending.remove(requestId);
			assembler.cancel(requestId);
			entry.callback.accept(null, CheckpointText.error(e));
			return;
		}
		pending.remove(requestId);
		entry.callback.accept(response, error);
	}

	public void fail(int requestId, String error) {
		Pending entry = pending.remove(requestId);
		assembler.cancel(requestId);
		if (entry != null) {
			entry.callback.accept(null, error);
		}
	}

	public void cancel(int requestId) {
		pending.remove(requestId);
		assembler.cancel(requestId);
	}

	public void expire() {
		long now = nowNanos.getAsLong();
		List<Integer> expired = new ArrayList<>();
		for (Map.Entry<Integer, Pending> entry : pending.entrySet()) {
			if (now >= entry.getValue().deadlineNanos) {
				expired.add(entry.getKey());
			}
		}
		for (int requestId : expired) {
			Pending entry = pending.remove(requestId);
			if (entry == null) {
				continue;
			}
			assembler.cancel(requestId);
			entry.callback.accept(null, CheckpointText.error(null));
		}
	}

	public void clear() {
		pending.clear();
		assembler.clear();
	}

	public boolean isPending(int requestId) {
		return pending.containsKey(requestId);
	}
}
