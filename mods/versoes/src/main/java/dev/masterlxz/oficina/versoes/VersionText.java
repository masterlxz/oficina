package dev.masterlxz.oficina.versoes;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** Textos didáticos para mostrar versões (datas e nomes curtos). */
public final class VersionText {
	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

	private VersionText() {
	}

	public static String shortHash(String hash) {
		return hash.length() <= 7 ? hash : hash.substring(0, 7);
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
