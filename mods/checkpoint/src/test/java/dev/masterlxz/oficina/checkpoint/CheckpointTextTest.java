package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckpointTextTest {
	@Test
	void formatsDateInTheChosenZone() {
		String iso = "2026-12-29T17:05:00Z";

		assertEquals("2026-12-29 17:05", CheckpointText.date(iso, ZoneId.of("UTC")));
		assertEquals("2026-12-29 14:05", CheckpointText.date(iso, ZoneId.of("America/Sao_Paulo")));
	}

	@Test
	void invalidDateFallsBackToRawText() {
		assertEquals("no-date", CheckpointText.date("no-date", ZoneId.of("UTC")));
		assertEquals("2026-12-29 17:05", CheckpointText.date("2026-12-29T17:05:00", ZoneId.of("UTC")));
	}

	@Test
	void truncateKeepsWholeCodePointsAndErrorUsesFirstLine() {
		assertEquals("abc…", CheckpointText.truncate("abcdef", 4));
		assertEquals("a😀…", CheckpointText.truncate("a😀😀😀", 3));
		assertEquals("short", CheckpointText.truncate("short", 10));
		assertEquals("line one", CheckpointText.error(new RuntimeException("line one\nline two")));
		assertEquals("line one", CheckpointText.error(new RuntimeException("\nline one\nline two")));
		assertEquals("IllegalStateException", CheckpointText.error(new IllegalStateException()));
		assertEquals("unknown error", CheckpointText.error(null));
	}

	@Test
	void fitUsesTheMeasuredWidthAndWholeCodePoints() {
		assertEquals("abc", CheckpointText.fit("abc", 30, String::length));
		assertEquals("ab…", CheckpointText.fit("abcdef", 3, String::length));
		assertEquals("a😀…", CheckpointText.fit("a😀😀😀", 3, s -> s.codePointCount(0, s.length())));
		assertEquals("", CheckpointText.fit("abc", 0, String::length));
	}

	@Test
	void subtitleShowsCurrentMarkerOnlyForCurrentAndIncludesDateAndHash() {
		Checkpoint checkpoint = new Checkpoint("0123456789abcdef0123456789abcdef01234567",
				"2026-12-29T17:05:00Z", "Before the house");

		String current = CheckpointText.subtitle(checkpoint, true);
		String older = CheckpointText.subtitle(checkpoint, false);
		String shownDate = CheckpointText.date(checkpoint.date());

		assertTrue(current.startsWith("Current — "));
		assertFalse(older.startsWith("Current"));
		assertTrue(current.contains(shownDate));
		assertTrue(current.contains("0123456"));
		assertTrue(older.contains(shownDate));
		assertTrue(older.contains("0123456"));
		assertEquals("0123456", CheckpointText.shortHash(checkpoint.hash()));
	}
}
