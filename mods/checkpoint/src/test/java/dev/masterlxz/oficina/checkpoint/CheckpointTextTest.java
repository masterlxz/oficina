package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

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

	@Test
	void deleteConfirmDescribesCascadeAndEmptying() {
		assertEquals("Delete \"B\"? World files on disk are not changed.",
				CheckpointText.deleteConfirm("B", 1, 3));
		assertEquals("Delete \"B\" and the 1 newer checkpoint? World files on disk are not changed.",
				CheckpointText.deleteConfirm("B", 2, 3));
		assertEquals("Delete \"A\" and the 2 newer checkpoints? World files on disk are not changed. "
						+ "This empties the Main timeline; the next save starts a new one.",
				CheckpointText.deleteConfirm("A", 3, 3));
		assertEquals("Delete \"A\"? World files on disk are not changed. "
						+ "This empties the Main timeline; the next save starts a new one.",
				CheckpointText.deleteConfirm("A", 1, 1));
	}

	@Test
	void deleteResultShowsCountAndEmptiedNote() {
		assertEquals("Deleted 1 checkpoint.", CheckpointText.deleteResult(1, false));
		assertEquals("Deleted 2 checkpoints.", CheckpointText.deleteResult(2, false));
		assertEquals("Deleted 3 checkpoints. The Main timeline is empty; the next save starts a new one.",
				CheckpointText.deleteResult(3, true));
	}

	@Test
	void switchConfirmDependsOnWhetherMainHasCommitsKept() {
		assertEquals("Switch to \"Timeline 1\"? The current Main top will be kept as a new side timeline, "
						+ "and unsaved changes will be discarded.",
				CheckpointText.switchConfirm("Timeline 1", true, false, false));
		assertEquals("Switch to \"Timeline 1\"? The Main timeline is empty, so nothing is kept as a side timeline; "
						+ "unsaved changes will be discarded.",
				CheckpointText.switchConfirm("Timeline 1", false, false, false));
		assertEquals("Switch to \"Timeline 1\"? It is already at the current Main top, so no side timeline "
						+ "will be kept; unsaved changes will be discarded.",
				CheckpointText.switchConfirm("Timeline 1", true, true, false));
	}

	@Test
	void switchConfirmInWorldWarnsThatTheWorldLeavesAndReopens() {
		String leaveAndReopen = " The game will leave the world, apply this timeline and reopen the world.";
		assertEquals("Switch to \"Timeline 1\"? The current Main top will be kept as a new side timeline."
						+ leaveAndReopen + " Unsaved changes will be discarded.",
				CheckpointText.switchConfirm("Timeline 1", true, false, true));
		assertEquals("Switch to \"Timeline 1\"? The Main timeline is empty, so nothing is kept as a side timeline."
						+ leaveAndReopen + " Unsaved changes will be discarded.",
				CheckpointText.switchConfirm("Timeline 1", false, false, true));
		assertEquals("Switch to \"Timeline 1\"? It is already at the current Main top, so no side timeline "
						+ "will be kept." + leaveAndReopen + " Unsaved changes will be discarded.",
				CheckpointText.switchConfirm("Timeline 1", true, true, true));
	}

	@Test
	void restoreConfirmMentionsLeavingAndReopeningOnlyInWorld() {
		assertEquals("Go back to checkpoint \"Before the house\"? Unsaved changes will be discarded.",
				CheckpointText.restoreConfirm("Before the house", false, false));
		assertEquals("Go back to checkpoint \"Before the house\"? Unsaved changes will be discarded. "
						+ "The current Main timeline will be kept as a side timeline.",
				CheckpointText.restoreConfirm("Before the house", true, false));
		assertEquals("Go back to checkpoint \"Before the house\"? The game will leave the world, "
						+ "apply the checkpoint and reopen the world. Unsaved changes will be discarded.",
				CheckpointText.restoreConfirm("Before the house", false, true));
		assertEquals("Go back to checkpoint \"Before the house\"? The game will leave the world, "
						+ "apply the checkpoint and reopen the world. Unsaved changes will be discarded. "
						+ "The current Main timeline will be kept as a side timeline.",
				CheckpointText.restoreConfirm("Before the house", true, true));
	}

	@Test
	void restoreResultAndWaitingMessagesUseTheLimits() {
		Checkpoint target = new Checkpoint("0123456789abcdef0123456789abcdef01234567",
				"2026-12-29T17:05:00Z", "Before the house");
		assertEquals("The world is at checkpoint \"Before the house\".",
				CheckpointText.restoreResult("Before the house",
						new RestoreResult(target, true, Optional.empty())));
		assertEquals("World is back at \"Before the house\". "
						+ "The previous Main timeline was kept as \"Timeline 1\".",
				CheckpointText.restoreResult("Before the house",
						new RestoreResult(target, false, Optional.of("Timeline 1"))));
		assertEquals("World is back at \"Before the house\".",
				CheckpointText.restoreResult("Before the house",
						new RestoreResult(target, false, Optional.empty())));
		String longName = "A".repeat(60);
		assertEquals("World is back at \"" + longName + "\". "
						+ "The previous Main timeline was kept as \"" + longName + "\".",
				CheckpointText.restoreResult(longName,
						new RestoreResult(target, false, Optional.of(longName))));
		String restoreLong = "A".repeat(61);
		String shownRestore = "A".repeat(59) + "…";
		assertEquals("World is back at \"" + shownRestore + "\". "
						+ "The previous Main timeline was kept as \"" + shownRestore + "\".",
				CheckpointText.restoreResult(restoreLong,
						new RestoreResult(target, false, Optional.of(restoreLong))));
		assertEquals("Going back to \"Before the house\"...",
				CheckpointText.goingBack("Before the house"));
		assertEquals("Switching to \"Timeline 1\"...",
				CheckpointText.switchingTo("Timeline 1"));
		String name50 = "A".repeat(50);
		String name51 = "A".repeat(51);
		String shown51 = "A".repeat(49) + "…";
		assertEquals("Going back to \"" + name50 + "\"...", CheckpointText.goingBack(name50));
		assertEquals("Switching to \"" + name50 + "\"...", CheckpointText.switchingTo(name50));
		assertEquals("Going back to \"" + shown51 + "\"...", CheckpointText.goingBack(name51));
		assertEquals("Switching to \"" + shown51 + "\"...", CheckpointText.switchingTo(name51));
		assertEquals("Going back to \"" + shown51 + "\"...", CheckpointText.goingBack(longName));
		assertEquals("Switching to \"" + shown51 + "\"...", CheckpointText.switchingTo(longName));
	}

	@Test
	void switchResultMentionsTheKeptTimelineOnlyWhenPresent() {
		assertEquals("Switched to \"Timeline 1\". The previous Main was kept as \"Timeline 2\".",
				CheckpointText.switchResult("Timeline 1", Optional.of("Timeline 2")));
		assertEquals("Switched to \"Timeline 1\".",
				CheckpointText.switchResult("Timeline 1", Optional.empty()));
	}

	@Test
	void renameResultShowsTheNewName() {
		assertEquals("Timeline renamed to \"Casa antiga\".", CheckpointText.renameResult("Casa antiga"));
	}

	@Test
	void saveResultShowsSavedHashOrUnchangedMessage() {
		assertEquals("Nothing changed since the last checkpoint.",
				CheckpointText.saveResult("Before", Optional.empty()));
		assertEquals("Nothing changed since the last checkpoint.",
				CheckpointText.saveResult("Before", null));
		assertEquals("Checkpoint saved: \"Before the house\" (0123456).",
				CheckpointText.saveResult("Before the house",
						Optional.of("0123456789abcdef0123456789abcdef01234567")));
	}

	@Test
	void screenshotFailureMessageUsesFirstLineAndHandlesNull() {
		assertEquals("Checkpoint saved, but the screenshot could not be saved: disk full.",
				CheckpointText.screenshotFailed(new RuntimeException("disk full\nmore")));
		assertEquals("Checkpoint saved, but the screenshot could not be saved: unknown error.",
				CheckpointText.screenshotFailed((Throwable) null));
		assertEquals("Checkpoint saved, but the screenshot could not be saved: disk full.",
				CheckpointText.screenshotFailed(new IllegalStateException("disk full.")));
	}

	@Test
	void editResultAndScreenshotFailureUseApprovedWording() {
		assertEquals("Checkpoint updated.", CheckpointText.editResult());
		assertEquals("Checkpoint updated, but the screenshot could not be saved: disk full.",
				CheckpointText.editScreenshotFailed(new RuntimeException("disk full\nmore")));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: unknown error.",
				CheckpointText.editScreenshotFailed((Throwable) null));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: disk full.",
				CheckpointText.editScreenshotFailed(new IllegalStateException("disk full.")));
		assertEquals(
				"Checkpoint updated, but the screenshot could not be saved: The checkpoint screenshot is too big.",
				CheckpointText.editScreenshotFailed("The checkpoint screenshot is too big."));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: disk full.",
				CheckpointText.editScreenshotFailed("disk full"));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: unknown error.",
				CheckpointText.editScreenshotFailed((String) null));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: unknown error.",
				CheckpointText.editScreenshotFailed("   "));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: badname.",
				CheckpointText.editScreenshotFailed("bad\u00a7name"));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: clean.",
				CheckpointText.editScreenshotFailed(new IllegalStateException("clean\u00a7")));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: unknown error.",
				CheckpointText.editScreenshotFailed(new IllegalStateException("\u00a7")));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: unknown error.",
				CheckpointText.editScreenshotFailed("\u00a7"));
	}

	@Test
	void screenshotFailedStringUsesMessageAndCleansFormatting() {
		assertEquals("Checkpoint saved, but the screenshot could not be saved: The checkpoint screenshot is too big.",
				CheckpointText.screenshotFailed("The checkpoint screenshot is too big."));
		assertEquals("Checkpoint saved, but the screenshot could not be saved: disk full.",
				CheckpointText.screenshotFailed("disk full"));
		assertEquals("Checkpoint saved, but the screenshot could not be saved: unknown error.",
				CheckpointText.screenshotFailed((String) null));
		assertEquals("Checkpoint saved, but the screenshot could not be saved: unknown error.",
				CheckpointText.screenshotFailed("   "));
		assertEquals("Checkpoint saved, but the screenshot could not be saved: badname.",
				CheckpointText.screenshotFailed("bad\u00a7name"));
	}

	@Test
	void confirmationsAndResultsTruncateLongNamesAndHandleNull() {
		String longName = "A".repeat(60);
		String shown = "A".repeat(49) + "…";

		assertEquals("Timeline renamed to \"" + shown + "\".", CheckpointText.renameResult(longName));
		assertEquals("Timeline renamed to \"\".", CheckpointText.renameResult(null));
		assertEquals("Delete \"" + shown + "\"? World files on disk are not changed.",
				CheckpointText.deleteConfirm(longName, 1, 2));
		assertEquals("Delete \"\"? World files on disk are not changed.",
				CheckpointText.deleteConfirm(null, 1, 2));
		assertTrue(CheckpointText.switchConfirm(longName, true, false, false)
				.startsWith("Switch to \"" + shown + "\"? "));
		assertTrue(CheckpointText.switchConfirm(null, false, false, false).startsWith("Switch to \"\"? "));
		assertTrue(CheckpointText.restoreConfirm(longName, false, false)
				.startsWith("Go back to checkpoint \"" + shown + "\"? "));
		assertTrue(CheckpointText.restoreConfirm(null, false, true)
				.startsWith("Go back to checkpoint \"\"? "));
		assertEquals("Switched to \"" + shown + "\". The previous Main was kept as \"" + shown + "\".",
				CheckpointText.switchResult(longName, Optional.of(longName)));
		assertEquals("Switched to \"\".", CheckpointText.switchResult(null, null));
	}

	@Test
	void wrapBreaksWordsAndSplitsWordsWiderThanTheLine() {
		assertEquals(List.of("one two", "three"), CheckpointText.wrap("one two three", 7, String::length));
		assertEquals(List.of("ab cd"), CheckpointText.wrap("  ab   cd  ", 5, String::length));
		assertEquals(List.of("abcd", "efgh", "ij"), CheckpointText.wrap("abcdefghij", 4, String::length));
		assertEquals(List.of("a😀", "😀b"), CheckpointText.wrap("a😀😀b", 2,
				text -> text.codePointCount(0, text.length())));
		assertEquals(List.of(), CheckpointText.wrap(null, 10, String::length));
		assertEquals(List.of(), CheckpointText.wrap("abc", 0, String::length));
		assertEquals(List.of("a b"), CheckpointText.wrap("a\nb", 5, String::length));
		assertEquals(List.of("😀"), CheckpointText.wrap("😀", 1, String::length));
		assertEquals(List.of("😀", "x"), CheckpointText.wrap("😀x", 1, String::length));
	}

	@Test
	void cleanDisplayStripsSectionSignAndFormatCharacters() {
		assertEquals("plain cname", CheckpointText.cleanDisplay("plain §cname\u202E"));
		assertEquals("keep \uD83D\uDE00", CheckpointText.cleanDisplay("keep \uD83D\uDE00"));
		assertEquals("", CheckpointText.cleanDisplay(null));
	}

	@Test
	void remoteConfirmationsAndScheduledResultsUseServerRestartWording() {
		String longName = "A".repeat(60);
		String shown = "A".repeat(49) + "…";

		assertEquals("Go back to checkpoint \"Before the house\"? The server will apply it when it restarts. "
						+ "Unsaved changes will be discarded.",
				CheckpointText.restoreConfirmRemote("Before the house", false));
		assertEquals("Go back to checkpoint \"Before the house\"? The server will apply it when it restarts. "
						+ "Unsaved changes will be discarded. "
						+ "The current Main timeline will be kept as a side timeline.",
				CheckpointText.restoreConfirmRemote("Before the house", true));
		assertEquals("Switch to \"Timeline 1\"? The server will apply it when it restarts. "
						+ "The current Main top will be kept as a new side timeline. "
						+ "Unsaved changes will be discarded.",
				CheckpointText.switchConfirmRemote("Timeline 1", true, false));
		assertEquals("Switch to \"Timeline 1\"? The server will apply it when it restarts. "
						+ "It is already at the current Main top, so no side timeline will be kept. "
						+ "Unsaved changes will be discarded.",
				CheckpointText.switchConfirmRemote("Timeline 1", true, true));
		assertEquals("Switch to \"Timeline 1\"? The server will apply it when it restarts. "
						+ "The Main timeline is empty, so nothing is kept as a side timeline. "
						+ "Unsaved changes will be discarded.",
				CheckpointText.switchConfirmRemote("Timeline 1", false, false));
		assertEquals("Going back to \"Before the house\" scheduled. Restart the server to apply it.",
				CheckpointText.restoreScheduled("Before the house"));
		assertEquals("Switch to \"Timeline 1\" scheduled. Restart the server to apply it.",
				CheckpointText.switchScheduled("Timeline 1"));
		assertEquals("Going back to \"" + shown + "\" scheduled. Restart the server to apply it.",
				CheckpointText.restoreScheduled(longName));
		assertEquals("Switch to \"" + shown + "\" scheduled. Restart the server to apply it.",
				CheckpointText.switchScheduled(longName));
		assertEquals("Going back to \"\" scheduled. Restart the server to apply it.",
				CheckpointText.restoreScheduled(null));
		assertEquals("Switch to \"\" scheduled. Restart the server to apply it.",
				CheckpointText.switchScheduled(null));
		assertTrue(CheckpointText.restoreConfirmRemote(longName, false)
				.startsWith("Go back to checkpoint \"" + shown + "\"? "));
		assertTrue(CheckpointText.restoreConfirmRemote(null, true)
				.startsWith("Go back to checkpoint \"\"? "));
		assertTrue(CheckpointText.switchConfirmRemote(longName, false, true)
				.startsWith("Switch to \"" + shown + "\"? "));
		assertTrue(CheckpointText.switchConfirmRemote(null, false, false)
				.startsWith("Switch to \"\"? "));
	}
}
