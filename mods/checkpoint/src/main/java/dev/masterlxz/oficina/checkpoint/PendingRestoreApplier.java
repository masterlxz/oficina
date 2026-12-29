package dev.masterlxz.oficina.checkpoint;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Applies a pending restore to the world (used before the server loads levels). */
public final class PendingRestoreApplier {
	private PendingRestoreApplier() {
	}

	public static Optional<RestoreResult> apply(Path worldDir, Path pendingFile) throws IOException {
		Optional<PendingRestore> pending = PendingRestore.read(pendingFile);
		if (pending.isEmpty()) {
			return Optional.empty();
		}
		RestoreResult result = new CheckpointStore(worldDir).restoreCheckpoint(pending.get().hash());
		PendingRestore.delete(pendingFile);
		return Optional.of(result);
	}
}
