package dev.masterlxz.oficina.checkpoint;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Applies a pending restore to the world (used before the server loads levels). */
public final class PendingRestoreApplier {
	private PendingRestoreApplier() {
	}

	public static Optional<RestoreResult> apply(Path worldDir, Path pendingFile) throws IOException {
		return Optional.empty();
	}
}
