package dev.masterlxz.oficina.checkpoint;

import java.util.Optional;

/** Finishes a checkpoint save and reports the result, optionally storing its screenshot. */
public final class CheckpointSaveFlow {
	private CheckpointSaveFlow() {
	}

	public static String finishSave(CheckpointStore store, String name, Optional<String> hash,
			byte[] screenshot, Throwable screenshotError) {
		if (hash.isEmpty()) {
			return "Nothing changed since the last checkpoint.";
		}
		Throwable shotError = screenshotError;
		if (screenshot != null && shotError == null) {
			try {
				store.saveScreenshot(hash.get(), screenshot);
			} catch (Throwable t) {
				CheckpointMod.LOGGER.warn("Could not save the checkpoint screenshot for {}", hash.get(), t);
				shotError = t;
			}
		}
		if (shotError != null) {
			return CheckpointText.screenshotFailed(shotError);
		}
		return "Checkpoint saved: \"" + name + "\" (" + CheckpointText.shortHash(hash.get()) + ").";
	}
}
