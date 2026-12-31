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
		if (action.action() != PendingRestore.Action.RESTORE) {
			return Optional.empty();
		}
		RestoreResult result = new CheckpointStore(worldDir).restoreCheckpointByHash(action.target());
		try {
			PendingRestore.delete(pendingFile);
		} catch (IOException | RuntimeException e) {
			throw new IOException("Restore applied, but could not delete pending restore file "
					+ pendingFile + ": " + e.getMessage(), e);
		}
		return Optional.of(new Applied(action, result));
	}
}
