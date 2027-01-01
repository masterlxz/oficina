package dev.masterlxz.oficina.checkpoint;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.ToIntFunction;

/** Didactic text helpers for showing checkpoints (dates and short codes). */
public final class CheckpointText {
	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

	private CheckpointText() {
	}

	public static String shortHash(String hash) {
		return hash.length() <= 7 ? hash : hash.substring(0, 7);
	}

	public static String cleanDisplay(String text) {
		if (text == null || text.isEmpty()) {
			return "";
		}
		StringBuilder cleaned = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); ) {
			int codePoint = text.codePointAt(i);
			if (codePoint != '§' && Character.getType(codePoint) != Character.FORMAT) {
				cleaned.appendCodePoint(codePoint);
			}
			i += Character.charCount(codePoint);
		}
		return cleaned.toString();
	}

	public static String truncate(String text, int maxCodePoints) {
		if (text == null) {
			return "";
		}
		int count = text.codePointCount(0, text.length());
		if (count <= maxCodePoints || maxCodePoints <= 0) {
			return text;
		}
		int end = text.offsetByCodePoints(0, Math.max(0, maxCodePoints - 1));
		return text.substring(0, end) + "…";
	}

	public static String fit(String text, int maxPixels, ToIntFunction<String> width) {
		if (text == null || text.isEmpty() || maxPixels <= 0) {
			return "";
		}
		if (width.applyAsInt(text) <= maxPixels) {
			return text;
		}
		String ellipsis = "…";
		int end = text.length();
		while (end > 0) {
			end = text.offsetByCodePoints(end, -1);
			String candidate = text.substring(0, end) + ellipsis;
			if (width.applyAsInt(candidate) <= maxPixels) {
				return candidate;
			}
		}
		return ellipsis;
	}

	public static String error(Throwable error) {
		if (error == null) {
			return "unknown error";
		}
		String message = error.getMessage();
		if (message == null || message.isBlank()) {
			message = error.getClass().getSimpleName();
		}
		String stripped = message.strip();
		String firstLine = stripped.lines().findFirst().orElse(stripped).strip();
		if (firstLine.isEmpty()) {
			firstLine = error.getClass().getSimpleName();
		}
		return truncate(firstLine, 180);
	}

	public static String date(String isoDate, ZoneId zone) {
		try {
			return OffsetDateTime.parse(isoDate).atZoneSameInstant(zone).format(DATE_TIME);
		} catch (DateTimeParseException e) {
			return isoDate.length() > 16 ? isoDate.substring(0, 16).replace('T', ' ') : isoDate;
		}
	}

	public static String date(String isoDate) {
		return date(isoDate, ZoneId.systemDefault());
	}

	public static String subtitle(Checkpoint checkpoint, boolean current) {
		String base = date(checkpoint.date()) + " — " + shortHash(checkpoint.hash());
		return current ? "Current — " + base : base;
	}

	public static List<String> wrap(String text, int maxWidth, ToIntFunction<String> width) {
		List<String> lines = new ArrayList<>();
		if (text == null || text.isEmpty() || maxWidth <= 0) {
			return lines;
		}
		StringBuilder line = new StringBuilder();
		String[] words = text.split("\\s+");
		for (String word : words) {
			if (word.isEmpty()) {
				continue;
			}
			String candidate = line.isEmpty() ? word : line + " " + word;
			if (width.applyAsInt(candidate) <= maxWidth) {
				line.setLength(0);
				line.append(candidate);
				continue;
			}
			if (!line.isEmpty()) {
				lines.add(line.toString());
				line.setLength(0);
			}
			if (width.applyAsInt(word) <= maxWidth) {
				line.append(word);
				continue;
			}
			String rest = word;
			while (!rest.isEmpty() && width.applyAsInt(rest) > maxWidth) {
				int firstEnd = rest.offsetByCodePoints(0, 1);
				int end = rest.length();
				while (end > firstEnd && width.applyAsInt(rest.substring(0, end)) > maxWidth) {
					end = rest.offsetByCodePoints(end, -1);
				}
				lines.add(rest.substring(0, end));
				rest = rest.substring(end);
			}
			line.append(rest);
		}
		if (!line.isEmpty()) {
			lines.add(line.toString());
		}
		return lines;
	}

	public static String deleteConfirm(String name, int removeCount, int totalCount) {
		String shownName = truncate(name == null ? "" : name, 50);
		StringBuilder text = new StringBuilder("Delete \"").append(shownName).append('"');
		if (removeCount > 1) {
			int newer = removeCount - 1;
			text.append(" and the ").append(newer)
					.append(newer == 1 ? " newer checkpoint" : " newer checkpoints");
		}
		text.append("? World files on disk are not changed.");
		if (totalCount > 0 && removeCount >= totalCount) {
			text.append(" This empties the Main timeline; the next save starts a new one.");
		}
		return text.toString();
	}

	public static String deleteResult(int removed, boolean emptied) {
		String result = "Deleted " + removed + (removed == 1 ? " checkpoint." : " checkpoints.");
		return emptied ? result + " The Main timeline is empty; the next save starts a new one." : result;
	}

	public static String switchConfirm(String timelineName, boolean mainHasCommits, boolean sameTop, boolean inWorld) {
		String shownName = truncate(timelineName == null ? "" : timelineName, 50);
		if (!inWorld) {
			if (sameTop) {
				return "Switch to \"" + shownName + "\"? It is already at the current Main top, so no side timeline "
						+ "will be kept; unsaved changes will be discarded.";
			}
			if (mainHasCommits) {
				return "Switch to \"" + shownName + "\"? The current Main top will be kept as a new side timeline, "
						+ "and unsaved changes will be discarded.";
			}
			return "Switch to \"" + shownName + "\"? The Main timeline is empty, so nothing is kept as a side "
					+ "timeline; unsaved changes will be discarded.";
		}
		String leaveAndReopen = " The game will leave the world, apply this timeline and reopen the world.";
		if (sameTop) {
			return "Switch to \"" + shownName + "\"? It is already at the current Main top, so no side timeline "
					+ "will be kept." + leaveAndReopen + " Unsaved changes will be discarded.";
		}
		if (mainHasCommits) {
			return "Switch to \"" + shownName + "\"? The current Main top will be kept as a new side timeline."
					+ leaveAndReopen + " Unsaved changes will be discarded.";
		}
		return "Switch to \"" + shownName + "\"? The Main timeline is empty, so nothing is kept as a side "
				+ "timeline." + leaveAndReopen + " Unsaved changes will be discarded.";
	}

	public static String restoreConfirm(String checkpointName, boolean olderCheckpoint, boolean inWorld) {
		String shownName = truncate(checkpointName == null ? "" : checkpointName, 50);
		String prompt = "Go back to checkpoint \"" + shownName + "\"? "
				+ (inWorld
						? "The game will leave the world, apply the checkpoint and reopen the world. "
								+ "Unsaved changes will be discarded."
						: "Unsaved changes will be discarded.");
		if (olderCheckpoint) {
			prompt += " The current Main timeline will be kept as a side timeline.";
		}
		return prompt;
	}

	public static String restoreConfirmRemote(String checkpointName, boolean olderCheckpoint) {
		String shownName = truncate(checkpointName == null ? "" : checkpointName, 50);
		String prompt = "Go back to checkpoint \"" + shownName + "\"? The server will apply it when it restarts. "
				+ "Unsaved changes will be discarded.";
		if (olderCheckpoint) {
			prompt += " The current Main timeline will be kept as a side timeline.";
		}
		return prompt;
	}

	public static String switchConfirmRemote(String timelineName, boolean mainHasCommits, boolean sameTop) {
		String shownName = truncate(timelineName == null ? "" : timelineName, 50);
		String variant;
		if (sameTop) {
			variant = "It is already at the current Main top, so no side timeline will be kept.";
		} else if (mainHasCommits) {
			variant = "The current Main top will be kept as a new side timeline.";
		} else {
			variant = "The Main timeline is empty, so nothing is kept as a side timeline.";
		}
		return "Switch to \"" + shownName + "\"? The server will apply it when it restarts. "
				+ variant + " Unsaved changes will be discarded.";
	}

	public static String restoreScheduled(String checkpointName) {
		return "Going back to \"" + truncate(checkpointName == null ? "" : checkpointName, 50)
				+ "\" scheduled. Restart the server to apply it.";
	}

	public static String switchScheduled(String timelineName) {
		return "Switch to \"" + truncate(timelineName == null ? "" : timelineName, 50)
				+ "\" scheduled. Restart the server to apply it.";
	}

	public static String restoreResult(String checkpointName, RestoreResult restored) {
		String shownName = truncate(checkpointName == null ? "" : checkpointName, 60);
		if (restored.alreadyAtTarget()) {
			return "The world is at checkpoint \"" + shownName + "\".";
		}
		if (restored.savedTimelineName().isPresent()) {
			return "World is back at \"" + shownName + "\". The previous Main timeline was kept as \""
					+ truncate(restored.savedTimelineName().get(), 60) + "\".";
		}
		return "World is back at \"" + shownName + "\".";
	}

	public static String goingBack(String checkpointName) {
		return "Going back to \"" + truncate(checkpointName == null ? "" : checkpointName, 50) + "\"...";
	}

	public static String switchingTo(String timelineName) {
		return "Switching to \"" + truncate(timelineName == null ? "" : timelineName, 50) + "\"...";
	}

	public static String switchResult(String timelineName, Optional<String> keptName) {
		String shownName = truncate(timelineName == null ? "" : timelineName, 50);
		String result = "Switched to \"" + shownName + "\".";
		if (keptName != null && keptName.isPresent()) {
			result += " The previous Main was kept as \"" + truncate(keptName.get(), 50) + "\".";
		}
		return result;
	}

	public static String renameResult(String newName) {
		return "Timeline renamed to \"" + truncate(newName == null ? "" : newName, 50) + "\".";
	}

	public static String editResult() {
		return "Checkpoint updated.";
	}

	public static String editScreenshotFailed(Throwable error) {
		String message = cleanDisplay(error(error));
		if (message.isBlank()) {
			message = error(null);
		}
		if (!message.endsWith(".")) {
			message += ".";
		}
		return "Checkpoint updated, but the screenshot could not be saved: " + message;
	}

	public static String editScreenshotFailed(String message) {
		String text = message == null || message.isBlank() ? error(null) : cleanDisplay(message);
		if (text.isBlank()) {
			text = error(null);
		}
		if (!text.endsWith(".")) {
			text += ".";
		}
		return "Checkpoint updated, but the screenshot could not be saved: " + text;
	}

	public static String saveResult(String name, Optional<String> hash) {
		if (hash == null || hash.isEmpty()) {
			return "Nothing changed since the last checkpoint.";
		}
		return "Checkpoint saved: \"" + name + "\" (" + shortHash(hash.get()) + ").";
	}

	public static String screenshotFailed(Throwable error) {
		String message = error(error);
		if (!message.endsWith(".")) {
			message += ".";
		}
		return "Checkpoint saved, but the screenshot could not be saved: " + message;
	}

	public static String screenshotFailed(String message) {
		String text = message == null || message.isBlank() ? error(null) : cleanDisplay(message);
		if (!text.endsWith(".")) {
			text += ".";
		}
		return "Checkpoint saved, but the screenshot could not be saved: " + text;
	}
}
