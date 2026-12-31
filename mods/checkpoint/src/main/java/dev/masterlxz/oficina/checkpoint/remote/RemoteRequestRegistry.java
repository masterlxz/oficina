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
	public static final long LIST_TIMEOUT_NANOS = 30_000_000_000L;
	public static final long SAVE_TIMEOUT_NANOS = 0L;
	public static final long CAPABILITY_TIMEOUT_NANOS = 5_000_000_000L;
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
	private final long listTimeoutNanos;
	private final long saveTimeoutNanos;
	private final RemoteResponseAssembler assembler = new RemoteResponseAssembler();
	private final Map<Integer, Pending> pending = new LinkedHashMap<>();
	private int nextRequestId;

	public RemoteRequestRegistry() {
		this(System::nanoTime, LIST_TIMEOUT_NANOS, SAVE_TIMEOUT_NANOS);
	}

	RemoteRequestRegistry(LongSupplier nowNanos, long timeoutNanos) {
		this(nowNanos, timeoutNanos, timeoutNanos);
	}

	RemoteRequestRegistry(LongSupplier nowNanos, long listTimeoutNanos, long saveTimeoutNanos) {
		if (nowNanos == null || listTimeoutNanos < 0 || saveTimeoutNanos < 0) {
			throw new IllegalArgumentException("Invalid registry clock or timeout.");
		}
		this.nowNanos = nowNanos;
		this.listTimeoutNanos = listTimeoutNanos;
		this.saveTimeoutNanos = saveTimeoutNanos;
	}

	public int begin(RemoteProtocol.Kind kind, BiConsumer<RemoteProtocol.Response, String> callback) {
		if (kind == null || callback == null) {
			throw new IllegalArgumentException("Missing kind or callback.");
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
		long now = nowNanos.getAsLong();
		long timeout = switch (kind) {
			case SAVE -> saveTimeoutNanos;
			case SAVE_SCREENSHOT -> listTimeoutNanos;
			case CAPABILITY -> CAPABILITY_TIMEOUT_NANOS;
			case LIST, THUMBNAILS, GO_BACK, SWITCH, RENAME, DELETE -> listTimeoutNanos;
		};
		long deadline = timeout <= 0 || now > Long.MAX_VALUE - timeout ? Long.MAX_VALUE : now + timeout;
		pending.put(requestId, new Pending(kind, callback, deadline));
		if (pending.size() > MAX_PENDING) {
			int oldest = pending.keySet().iterator().next();
			Pending evicted = pending.remove(oldest);
			assembler.cancel(oldest);
			if (evicted != null) {
				try {
					evicted.callback.accept(null, CheckpointText.error(null));
				} catch (RuntimeException e) {
					pending.remove(requestId);
					assembler.cancel(requestId);
					throw e;
				}
			}
		}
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
		RuntimeException failure = null;
		for (int requestId : expired) {
			Pending entry = pending.remove(requestId);
			if (entry == null) {
				continue;
			}
			assembler.cancel(requestId);
			try {
				entry.callback.accept(null, CheckpointText.error(null));
			} catch (RuntimeException e) {
				if (failure == null) {
					failure = e;
				}
			}
		}
		if (failure != null) {
			throw failure;
		}
	}

	public void clear() {
		pending.clear();
		assembler.clear();
	}

	public boolean isPending(int requestId) {
		return pending.containsKey(requestId);
	}

	int pendingCount() {
		return pending.size();
	}
}
