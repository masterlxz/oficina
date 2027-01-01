package dev.masterlxz.oficina.checkpoint;

/** Applies an edit to an existing checkpoint and reports the result message and error flag. */
public final class EditCheckpointFlow {
	public record Result(String message, boolean error) {
	}

	public record RemoteResult(String message, boolean error, boolean keepScreen) {
	}

	private EditCheckpointFlow() {
	}

	public static boolean remoteEditVisible(boolean remote, boolean canEdit, boolean serverHasEditFeature) {
		return canEdit && (!remote || serverHasEditFeature);
	}

	public static boolean photoCaptureAllowed(boolean remote, boolean worldClosed, boolean serverHasScreenshotFeature) {
		return remote ? !worldClosed : serverHasScreenshotFeature;
	}

	public static RemoteResult remoteResult(boolean nameChanged, String transportError, boolean responseOk,
			String responseError, String responseScreenshotError, Throwable localScreenshotError) {
		if (transportError != null) {
			return new RemoteResult("Could not edit the checkpoint: " + transportError, true, true);
		}
		if (!responseOk) {
			String serverError = responseError == null ? "unknown error" : responseError;
			return new RemoteResult("Could not edit the checkpoint: " + serverError, true, true);
		}
		if (responseScreenshotError != null) {
			return new RemoteResult(CheckpointText.editScreenshotFailed(responseScreenshotError), false, false);
		}
		if (localScreenshotError != null) {
			if (!nameChanged) {
				return new RemoteResult("Could not edit the checkpoint: " + CheckpointText.error(localScreenshotError),
						true, true);
			}
			return new RemoteResult(CheckpointText.editScreenshotFailed(localScreenshotError), false, false);
		}
		return new RemoteResult(CheckpointText.editResult(), false, false);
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
					if (nameChanged) {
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
