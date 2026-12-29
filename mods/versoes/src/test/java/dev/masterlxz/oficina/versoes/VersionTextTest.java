package dev.masterlxz.oficina.versoes;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionTextTest {
	@Test
	void formatsDateInTheChosenZone() {
		String iso = "2026-12-29T17:05:00Z";

		assertEquals("29/12/2026 17:05", VersionText.date(iso, ZoneId.of("UTC")));
		assertEquals("29/12/2026 14:05", VersionText.date(iso, ZoneId.of("America/Sao_Paulo")));
	}

	@Test
	void invalidDateFallsBackToRawText() {
		assertEquals("sem-data", VersionText.date("sem-data", ZoneId.of("UTC")));
		assertEquals("2026-12-29 17:05", VersionText.date("2026-12-29T17:05:00", ZoneId.of("UTC")));
	}

	@Test
	void truncateKeepsWholeCodePointsAndErrorUsesFirstLine() {
		assertEquals("abc…", VersionText.truncate("abcdef", 4));
		assertEquals("a😀…", VersionText.truncate("a😀😀😀", 3));
		assertEquals("curto", VersionText.truncate("curto", 10));
		assertEquals("linha um", VersionText.error(new RuntimeException("linha um\nlinha dois")));
		assertEquals("linha um", VersionText.error(new RuntimeException("\nlinha um\nlinha dois")));
		assertEquals("IllegalStateException", VersionText.error(new IllegalStateException()));
	}

	@Test
	void fitUsesTheMeasuredWidthAndWholeCodePoints() {
		assertEquals("abc", VersionText.fit("abc", 30, String::length));
		assertEquals("ab…", VersionText.fit("abcdef", 3, String::length));
		assertEquals("a😀…", VersionText.fit("a😀😀😀", 3, s -> s.codePointCount(0, s.length())));
		assertEquals("", VersionText.fit("abc", 0, String::length));
	}

	@Test
	void shortHashAndRowUseSevenCharactersAndTheMessage() {
		Snapshot snapshot = new Snapshot("0123456789abcdef0123456789abcdef01234567",
				"2026-12-29T17:05:00Z", "Antes da casa");

		assertEquals("0123456", VersionText.shortHash(snapshot.hash()));
		String row = VersionText.row(snapshot);
		assertTrue(row.contains("0123456"));
		assertTrue(row.contains("Antes da casa"));
		assertTrue(row.contains("2026"));
	}
}
