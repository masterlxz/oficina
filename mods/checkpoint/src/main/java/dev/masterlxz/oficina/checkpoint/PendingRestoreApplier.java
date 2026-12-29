package dev.masterlxz.oficina.checkpoint;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Applies a pending restore to the world (used after the server closes the world, before exiting). */
public final class PendingRestoreApplier {
	private PendingRestoreApplier() {
	}

	public static Optional<RestoreResult> apply(Path worldDir, Path pendingFile) throws IOException {
		Optional<PendingRestore> pending = PendingRestore.read(pendingFile);
		if (pending.isEmpty()) {
			return Optional.empty();
		}
		RestoreResult result = new CheckpointStore(worldDir).restoreCheckpointByHash(pending.get().hash());
		try {
			if (pending.get().hash().isEmpty()) {
				PendingRestore.delete(pendingFile);
			}
		} catch (IOException | RuntimeException e) {
			throw new IOException("Restore applied, but could not delete pending restore file "
					+ pendingFile + ": " + e.getMessage(), e);
		}
		return Optional.of(result);
	}
}
