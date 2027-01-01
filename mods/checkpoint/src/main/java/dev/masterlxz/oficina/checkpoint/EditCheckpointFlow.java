package dev.masterlxz.oficina.checkpoint;

/** Applies an edit to an existing checkpoint and reports the result message and error flag. */
public final class EditCheckpointFlow {
	public record Result(String message, boolean error) {
	}

	private EditCheckpointFlow() {
	}

	public static Result apply(CheckpointStore store, String hash, String currentName, String name,
			boolean takePhoto, byte[] screenshot, Throwable screenshotError) {
		String normalizedName = name == null ? null : name.strip();
		String normalizedCurrent = currentName == null ? null : currentName.strip();
		boolean nameChanged = normalizedName == null
				? normalizedCurrent != null
				: !normalizedName.equals(normalizedCurrent);
		if (!nameChanged && !takePhoto) {
			return new Result(null, false);
		}
		if (screenshotError != null && !nameChanged) {
			return new Result("Could not edit the checkpoint: " + CheckpointText.error(screenshotError), true);
		}
		try {
			if (nameChanged) {
				store.editCheckpointName(hash, name);
			}
			if (takePhoto) {
				if (screenshotError != null) {
					return new Result(CheckpointText.editScreenshotFailed(screenshotError), false);
				}
				try {
					store.editCheckpointScreenshot(hash, screenshot);
					return new Result(CheckpointText.editResult(), false);
				} catch (Throwable t) {
					if (nameChanged || !nameChanged) {
						CheckpointMod.LOGGER.warn("Could not save the checkpoint screenshot for {}", hash, t);
						return new Result(CheckpointText.editScreenshotFailed(t), false);
					}
					CheckpointMod.LOGGER.error("Failed to edit checkpoint screenshot {}", hash, t);
					return new Result("Could not edit the checkpoint: " + CheckpointText.error(t), true);
				}
			}
			return new Result(CheckpointText.editResult(), false);
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Failed to edit checkpoint {}", hash, t);
			return new Result("Could not edit the checkpoint: " + CheckpointText.error(t), true);
		}
	}
}
