package dev.masterlxz.oficina.checkpoint;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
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

	public static String deleteConfirm(String name, int removeCount, int totalCount) {
		return "";
	}

	public static String deleteResult(int removed, boolean emptied) {
		return "";
	}

	public static String switchConfirm(String timelineName, boolean mainHasCommits) {
		return "";
	}

	public static String switchResult(String timelineName, Optional<String> keptName) {
		return "";
	}

	public static String renameResult(String newName) {
		return "";
	}
}
