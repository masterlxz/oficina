package dev.masterlxz.oficina.checkpoint;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Applies a pending checkpoint action to the world (used after the server closes the world). */
public final class PendingRestoreApplier {
	public record Applied(PendingRestore pending, RestoreResult result) {
	}

	private PendingRestoreApplier() {
	}

	public static Optional<Applied> apply(Path worldDir, Path pendingFile) throws IOException {
		Optional<PendingRestore> pending = PendingRestore.read(pendingFile);
		if (pending.isEmpty()) {
			return Optional.empty();
		}
		PendingRestore action = pending.get();
		CheckpointStore store = new CheckpointStore(worldDir);
		RestoreResult result = switch (action.action()) {
			case RESTORE -> store.restoreCheckpointByHash(action.target());
			case SWITCH -> store.switchTimeline(action.target());
		};
		try {
			if (action.action() == PendingRestore.Action.RESTORE) {
				PendingRestore.delete(pendingFile);
			}
		} catch (IOException | RuntimeException e) {
			String label = action.action() == PendingRestore.Action.SWITCH ? "Switch" : "Restore";
			throw new IOException(label + " applied, but could not delete pending action file "
					+ pendingFile + ": " + e.getMessage(), e);
		}
		return Optional.of(new Applied(action, result));
	}
}
