package dev.masterlxz.oficina.versoes;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** Textos didáticos para mostrar versões (datas e nomes curtos). */
public final class VersionText {
	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.ROOT);

	private VersionText() {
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

	public static String error(Throwable error) {
		if (error == null) {
			return "erro desconhecido";
		}
		String message = error.getMessage();
		if (message == null || message.isBlank()) {
			message = error.getClass().getSimpleName();
		}
		return truncate(message.lines().findFirst().orElse(message).strip(), 180);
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

	public static String row(Snapshot snapshot) {
		return VersionText.shortHash(snapshot.hash()) + "  " + date(snapshot.date()) + "  " + snapshot.message();
	}
}
