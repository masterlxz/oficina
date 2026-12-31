package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckpointTimelineTest {
	@TempDir
	Path root;
	Path worldDir;

	@BeforeEach
	void setUp() throws Exception {
		worldDir = Files.createDirectories(root.resolve("world"));
		write(worldDir.resolve("level.dat"), "world");
		write(worldDir.resolve("session.lock"), "lock");
	}

	@Test
	void listTimelinesReturnsMainFirstAndCanBeReRead() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		assertEquals(List.of(new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true)), store.listTimelines());

		store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");

		List<Timeline> timelines = new CheckpointStore(worldDir).listTimelines();
		assertEquals(List.of(
				new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true),
				new Timeline("t1", "Timeline 1", false)), timelines);
	}

	@Test
	void listCheckpointsSanitizesFormattingCharactersFromLegacySubjects() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		git("-c", "user.name=t", "-c", "user.email=t@t", "commit", "--allow-empty", "-m", "old §cname\u202E");

		assertEquals(List.of("old cname", "A"),
				new CheckpointStore(worldDir).listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void listCheckpointsByTimelineReturnsSideHistoryAndRejectsUnknown() throws Exception {
		CheckpointStore unversioned = new CheckpointStore(worldDir);
		assertTrue(unversioned.listCheckpoints("Main").isEmpty());
		assertEquals(List.of(new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true)), unversioned.listTimelines());
		assertFalse(Files.exists(worldDir.resolve(".git")));
		IllegalArgumentException noRepo = assertThrows(IllegalArgumentException.class,
				() -> unversioned.listCheckpoints("Timeline 1"));
		assertTrue(noRepo.getMessage().contains("There are no checkpoints in this world yet"), noRepo.getMessage());
		assertFalse(Files.exists(worldDir.resolve(".git")));

		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("C").orElseThrow();

		assertEquals(List.of("C", "A"), store.listCheckpoints("Main").stream().map(Checkpoint::message).toList());
		assertEquals(List.of("B", "A"), store.listCheckpoints("Timeline 1").stream().map(Checkpoint::message).toList());
		assertEquals(List.of("B", "A"), store.listCheckpoints("  timeline 1  ").stream().map(Checkpoint::message).toList());
		assertEquals(List.of("B", "A"), store.listCheckpoints("t1").stream().map(Checkpoint::message).toList());
		assertEquals(List.of(hashB, hashA), store.listCheckpoints("t1").stream().map(Checkpoint::hash).toList());
		assertEquals(List.of("C", "A"), store.listCheckpoints("  MAIN ").stream().map(Checkpoint::message).toList());
		IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
				() -> store.listCheckpoints("Nope"));
		assertTrue(unknown.getMessage().contains("Could not find timeline"), unknown.getMessage());
		assertTrue(assertThrows(IllegalArgumentException.class, () -> store.listCheckpoints((String) null))
				.getMessage().contains("Could not find timeline"));
		assertTrue(assertThrows(IllegalArgumentException.class, () -> store.listCheckpoints("   "))
				.getMessage().contains("Could not find timeline"));

		store.switchTimeline("Timeline 1");
		assertEquals(List.of("B", "A"), store.listCheckpoints("Main").stream().map(Checkpoint::message).toList());
		assertEquals(List.of("C", "A"), store.listCheckpoints("Timeline 2").stream().map(Checkpoint::message).toList());
	}

	@Test
	void restoreOldCheckpointAutoNamesTimelinesInOrderAndPersistsThem() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String first = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();

		RestoreResult firstRestore = store.restoreCheckpoint("A");
		assertEquals(Optional.of("Timeline 1"), firstRestore.savedTimelineName());
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("C").orElseThrow();
		RestoreResult secondRestore = store.restoreCheckpoint("A");

		assertEquals(Optional.of("Timeline 2"), secondRestore.savedTimelineName());
		assertEquals(first, git("rev-parse", "refs/heads/main").strip());
		assertEquals(List.of("Timeline 1", "Timeline 2"), sideNames(new CheckpointStore(worldDir)));
	}

	@Test
	void restoreOnLegacyVersoesRepoPreservesOldMainAsSideTimeline() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		Path dotGit = worldDir.resolve(".git");
		Files.delete(dotGit.resolve(CheckpointStore.MARKER_NAME));
		Files.delete(dotGit.resolve(CheckpointStore.HOOKS_DIR_NAME));
		write(dotGit.resolve(CheckpointStore.LEGACY_MARKER_NAME), CheckpointStore.LEGACY_MARKER_CONTENT);
		Files.createDirectory(dotGit.resolve(CheckpointStore.LEGACY_HOOKS_DIR_NAME));

		RestoreResult result = store.restoreCheckpoint("A");

		assertFalse(result.alreadyAtTarget());
		assertEquals(hashA, result.target().hash());
		assertEquals(Optional.of("Timeline 1"), result.savedTimelineName());
		assertEquals(hashA, git("rev-parse", "refs/heads/main").strip());
		assertEquals(hashB, git("rev-parse", "refs/checkpoint/timelines/t1").strip());
		assertEquals("world", read(worldDir.resolve("level.dat")));
		assertTrue(Files.exists(dotGit.resolve(CheckpointStore.LEGACY_MARKER_NAME)));
		assertFalse(Files.exists(dotGit.resolve(CheckpointStore.MARKER_NAME)));
		assertTrue(Files.isDirectory(dotGit.resolve(CheckpointStore.HOOKS_DIR_NAME)));
		assertTrue(Files.isDirectory(dotGit.resolve(CheckpointStore.LEGACY_HOOKS_DIR_NAME)));
		assertEquals(List.of(
				new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true),
				new Timeline("t1", "Timeline 1", false)),
				new CheckpointStore(worldDir).listTimelines());
	}

	@Test
	void restoreAfterConsumedSideTimelineReusesItsIdAndName() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		RestoreResult firstRestore = store.restoreCheckpoint("A");
		assertEquals(Optional.of("Timeline 1"), firstRestore.savedTimelineName());
		assertEquals(hashB, git("rev-parse", "refs/checkpoint/timelines/t1").strip());

		RestoreResult switched = store.switchTimeline("Timeline 1");
		assertEquals(Optional.of("Timeline 2"), switched.savedTimelineName());
		assertEquals(hashB, git("rev-parse", "refs/heads/main").strip());
		assertEquals(hashA, git("rev-parse", "refs/checkpoint/timelines/t2").strip());
		assertNotEqualsZero(gitExit("rev-parse", "--verify", "refs/checkpoint/timelines/t1"));

		// Characterization: auto ids and names pick the lowest free value, so a consumed
		// side timeline's id and name ("t1"/"Timeline 1") come back on the next restore.
		RestoreResult secondRestore = store.restoreCheckpoint("A");

		assertEquals(Optional.of("Timeline 1"), secondRestore.savedTimelineName());
		assertEquals(hashA, git("rev-parse", "refs/heads/main").strip());
		assertEquals(hashB, git("rev-parse", "refs/checkpoint/timelines/t1").strip());
		assertEquals(hashA, git("rev-parse", "refs/checkpoint/timelines/t2").strip());
		assertEquals(List.of(
				new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true),
				new Timeline("t1", "Timeline 1", false),
				new Timeline("t2", "Timeline 2", false)),
				new CheckpointStore(worldDir).listTimelines());
	}

	@Test
	void switchTimelineSwapsMainAndPreservesPreviousMainWithoutNewCommits() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		write(worldDir.resolve("level.dat"), "unsaved");
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "third");
		String hashC = store.saveCheckpoint("C").orElseThrow();

		RestoreResult switched = store.switchTimeline("Timeline 1");

		assertFalse(switched.alreadyAtTarget());
		assertEquals("B", switched.target().message());
		assertEquals(hashB, switched.target().hash());
		assertEquals(Optional.of("Timeline 2"), switched.savedTimelineName());
		assertEquals("second", read(worldDir.resolve("level.dat")));
		assertEquals(hashB, git("rev-parse", "refs/heads/main").strip());
		assertEquals(hashC, git("rev-parse", "refs/checkpoint/timelines/t2").strip());
		assertEquals(List.of("B", "A"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(List.of("Main", "Timeline 2"),
				store.listTimelines().stream().map(Timeline::name).toList());
		assertEquals("2", git("rev-list", "--count", "refs/heads/main").strip());
		assertEquals("2", git("rev-list", "--count", "refs/checkpoint/timelines/t2").strip());

		RestoreResult back = store.switchTimeline("Timeline 2");
		assertEquals("C", back.target().message());
		assertEquals(hashC, git("rev-parse", "refs/heads/main").strip());
		assertEquals("third", read(worldDir.resolve("level.dat")));
		assertEquals(2, store.listTimelines().size());
		assertEquals("Main", store.listTimelines().get(0).name());
		assertEquals(hashA, git("rev-parse", "refs/heads/main~1").strip());
	}

	@Test
	void switchTimelineRefusesWhileSessionLockIsHeldAndUnknownOrMainNames() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");

		IllegalArgumentException mainError = assertThrows(IllegalArgumentException.class,
				() -> store.switchTimeline("Main"));
		assertTrue(mainError.getMessage().contains("already on the Main timeline"), mainError.getMessage());
		IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
				() -> store.switchTimeline("Nope"));
		assertTrue(unknown.getMessage().contains("Could not find timeline"), unknown.getMessage());

		try (FileChannel channel = FileChannel.open(worldDir.resolve("session.lock"), StandardOpenOption.WRITE);
				FileLock lock = channel.lock()) {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> store.switchTimeline("Timeline 1"));
			assertTrue(error.getMessage().contains("open somewhere else"));
		}
		assertEquals("world", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("A"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void renameTimelineChangesNamePersistsAndValidates() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("C").orElseThrow();
		store.restoreCheckpoint("A");

		Timeline renamed = store.renameTimeline("t1", "  Casa antiga  ");
		assertEquals(new Timeline("t1", "Casa antiga", false), renamed);
		assertEquals(List.of("Main", "Casa antiga", "Timeline 2"), sideAndMainNames(new CheckpointStore(worldDir)));
		assertEquals(hashB, git("rev-parse", "refs/checkpoint/timelines/t1").strip());
		assertEquals(hashA, git("rev-parse", "refs/heads/main").strip());
		assertEquals("world", read(worldDir.resolve("level.dat")));

		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Casa antiga", "   ")).getMessage().contains("cannot be empty"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Casa antiga", "one\ntwo")).getMessage().contains("single line"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Casa antiga", "x".repeat(CheckpointStore.MAX_NAME_LENGTH + 1)))
				.getMessage().contains("at most"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Casa antiga", "main")).getMessage().contains("reserved"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Casa antiga", "t2")).getMessage().contains("look like a timeline id"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Casa antiga", "T1")).getMessage().contains("look like a timeline id"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Casa antiga", "timeline 2")).getMessage().contains("already a timeline named"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Main", "Casa")).getMessage().contains("Main timeline cannot be renamed"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("missing", "Casa")).getMessage().contains("Could not find timeline"));
		assertEquals(List.of("Main", "Casa antiga", "Timeline 2"), sideAndMainNames(store));
		Timeline renamedByOldName = store.renameTimeline("Casa antiga", "Casa");
		assertEquals(new Timeline("t1", "Casa", false), renamedByOldName);
		assertEquals(List.of("Main", "Casa", "Timeline 2"), sideAndMainNames(store));
	}

	@Test
	void unicodeTimelineNamesResolveByTheSameLowercaseKey() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("C").orElseThrow();
		store.restoreCheckpoint("A");

		store.renameTimeline("t1", "I");
		store.renameTimeline("t2", "ı");
		assertEquals(List.of("B", "A"), store.listCheckpoints("I").stream().map(Checkpoint::message).toList());
		assertEquals(List.of("C", "A"), store.listCheckpoints("ı").stream().map(Checkpoint::message).toList());

		assertEquals(new Timeline("t2", "Casa", false), store.renameTimeline("ı", "Casa"));
		assertEquals(List.of("Main", "I", "Casa"), sideAndMainNames(store));

		assertEquals(new Timeline("t2", "İ", false), store.renameTimeline("Casa", "İ"));
		assertEquals(List.of("B", "A"), store.listCheckpoints("i").stream().map(Checkpoint::message).toList());
		assertEquals(List.of("C", "A"), store.listCheckpoints("İ").stream().map(Checkpoint::message).toList());
		IllegalArgumentException duplicate = assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("İ", "i"));
		assertEquals(CheckpointStore.duplicateTimelineNameMessage("I"), duplicate.getMessage());

		assertEquals(new Timeline("t1", "σ", false), store.renameTimeline("I", "σ"));
		assertEquals(new Timeline("t2", "ς", false), store.renameTimeline("İ", "ς"));
		assertEquals(List.of("B", "A"), store.listCheckpoints("σ").stream().map(Checkpoint::message).toList());
		assertEquals(List.of("C", "A"), store.listCheckpoints("ς").stream().map(Checkpoint::message).toList());
		assertEquals(List.of("Main", "σ", "ς"), sideAndMainNames(new CheckpointStore(worldDir)));
	}

	@Test
	void mainNameResolutionUsesTheLowercaseKey() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");

		for (String reserved : List.of("main", "MAIN", "maın", "maİn", "MAıN")) {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> store.renameTimeline("t1", reserved));
			assertTrue(error.getMessage().contains("reserved"), reserved + ": " + error.getMessage());
		}
		assertEquals(new Timeline("t1", "ı", false), store.renameTimeline("t1", "ı"));
		assertEquals(List.of("B", "A"), store.listCheckpoints("ı").stream().map(Checkpoint::message).toList());
		assertEquals(List.of("A"), store.listCheckpoints("MAIN").stream().map(Checkpoint::message).toList());
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.listCheckpoints("maın")).getMessage().contains("Could not find timeline"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("maın", "Casa")).getMessage().contains("Could not find timeline"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.switchTimeline("maın")).getMessage().contains("Could not find timeline"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Main", "Casa")).getMessage().contains("Main timeline cannot be renamed"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.switchTimeline("MAIN")).getMessage().contains("already on the Main timeline"));
		RestoreResult switched = store.switchTimeline("ı");
		assertEquals("B", switched.target().message());
	}

	@Test
	void autoTimelineNameSkipsOnlyNamesWithTheSameLowercaseKey() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		assertEquals(new Timeline("t1", "TıMELINE 1", false), store.renameTimeline("t1", "TıMELINE 1"));

		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("C").orElseThrow();
		RestoreResult secondFork = store.restoreCheckpoint("A");
		assertEquals(Optional.of("Timeline 1"), secondFork.savedTimelineName());
		assertEquals(new Timeline("t2", "TIMELINE 1", false), store.renameTimeline("t2", "TIMELINE 1"));

		write(worldDir.resolve("level.dat"), "fourth");
		store.saveCheckpoint("D").orElseThrow();
		RestoreResult thirdFork = store.restoreCheckpoint("A");
		assertEquals(Optional.of("Timeline 2"), thirdFork.savedTimelineName());
		assertEquals(List.of("Main", "TıMELINE 1", "TIMELINE 1", "Timeline 2"), sideAndMainNames(store));
	}

	@Test
	void deleteCheckpointTruncatesChosenAndNewerWithoutTouchingWorldFiles() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("C").orElseThrow();

		int removed = store.deleteCheckpoint("B");

		assertEquals(2, removed);
		assertEquals(List.of("A"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(hashA, git("rev-parse", "refs/heads/main").strip());
		assertEquals("third", read(worldDir.resolve("level.dat")));
		IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
				() -> store.deleteCheckpoint("C"));
		assertTrue(missing.getMessage().contains("Could not find checkpoint"), missing.getMessage());

		assertEquals(1, store.deleteCheckpoint("A"));
		assertTrue(store.listCheckpoints().isEmpty());
		assertEquals("third", read(worldDir.resolve("level.dat")));
		assertNotEqualsZero(gitExit("rev-parse", "--verify", "refs/heads/main"));
	}

	@Test
	void deleteFirstCommitEmptiesMainAndKeepsSideTimeline() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("C").orElseThrow();

		assertEquals(2, store.deleteCheckpoint("A"));
		assertTrue(store.listCheckpoints().isEmpty());
		assertEquals("third", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("Main", "Timeline 1"), sideAndMainNames(store));

		RestoreResult switched = store.switchTimeline("Timeline 1");
		assertEquals("B", switched.target().message());
		assertTrue(switched.savedTimelineName().isEmpty());
		assertEquals(hashB, git("rev-parse", "refs/heads/main").strip());
		assertEquals("second", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("B", "A"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(hashA, git("rev-parse", "refs/heads/main~1").strip());
	}

	@Test
	void saveAfterDeletingAllCommitsStartsNewRoot() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		store.deleteCheckpoint("A");

		write(worldDir.resolve("level.dat"), "fresh");
		String hash = store.saveCheckpoint("Fresh").orElseThrow();

		assertEquals(hash, git("rev-parse", "refs/heads/main").strip());
		assertEquals("1", git("rev-list", "--count", "refs/heads/main").strip());
		assertEquals(List.of("Fresh"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals("fresh", read(worldDir.resolve("level.dat")));
	}

	@Test
	void timelineMetadataCorruptionAndSymlinkAreRejectedFailClosed() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		Path metaFile = worldDir.resolve(".git").resolve("checkpoint-meta").resolve("timelines");
		String original = Files.readString(metaFile, StandardCharsets.UTF_8);

		for (String invalid : List.of(
				"garbage\n",
				"",
				"t2\tGhost\n",
				"x1\tName\n",
				"t1\tA\nt1\tB\n",
				"t1\tA\nt2\ta\n",
				"t1\tMain\n",
				"t1\tmaın\n",
				"t1\tTimeline 1")) {
			Files.writeString(metaFile, invalid, StandardCharsets.UTF_8);
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class, store::listTimelines,
					"metadata should fail: " + invalid.replace("\n", "\\n"));
			assertTrue(error.getMessage().contains("timeline metadata"), error.getMessage());
			IllegalArgumentException saveError = assertThrows(IllegalArgumentException.class,
					() -> store.saveCheckpoint("Blocked"));
			assertTrue(saveError.getMessage().contains("timeline metadata"), saveError.getMessage());
			assertEquals(hashA, git("rev-parse", "refs/heads/main").strip());
			assertEquals("world", read(worldDir.resolve("level.dat")));
			assertEquals("second", git("show", "refs/checkpoint/timelines/t1:level.dat").strip());
		}

		Files.writeString(metaFile, original, StandardCharsets.UTF_8);
		Path outside = root.resolve("outside-meta");
		Files.writeString(outside, original, StandardCharsets.UTF_8);
		Files.delete(metaFile);
		Files.createSymbolicLink(metaFile, outside);
		IllegalArgumentException symlink = assertThrows(IllegalArgumentException.class, store::listTimelines);
		assertTrue(symlink.getMessage().contains("symlink"), symlink.getMessage());
		assertEquals(original, Files.readString(outside, StandardCharsets.UTF_8));

		Files.delete(metaFile);
		Path metaDir = metaFile.getParent();
		Files.delete(metaDir);
		Path outsideDir = Files.createDirectories(root.resolve("outside-meta-dir"));
		Files.createSymbolicLink(metaDir, outsideDir);
		IllegalArgumentException dirSymlink = assertThrows(IllegalArgumentException.class, store::listTimelines);
		assertTrue(dirSymlink.getMessage().contains("symlink"), dirSymlink.getMessage());
		assertTrue(Files.list(outsideDir).findAny().isEmpty());
	}

	@Test
	void deleteAndRenameDoNotNeedSessionLockAndDoNotTouchWorldFiles() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();
		write(worldDir.resolve("level.dat"), "unsaved");
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("C").orElseThrow();
		store.restoreCheckpoint("A");

		try (FileChannel channel = FileChannel.open(worldDir.resolve("session.lock"), StandardOpenOption.WRITE);
				FileLock lock = channel.lock()) {
			assertEquals(new Timeline("t1", "Casa", false),
					store.renameTimeline("Timeline 1", "Casa"));
			assertEquals(1, store.deleteCheckpoint("A"));
		}
		assertTrue(store.listCheckpoints().isEmpty());
		assertEquals("world", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("Main", "Casa", "Timeline 2"), sideAndMainNames(store));
	}

	@Test
	void switchTimelineRollsBackMainFilesAndPreservedSideWhenReadTreeFails() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "third");
		String hashC = store.saveCheckpoint("C").orElseThrow();

		String output = runSwitchWithFakeGit("read-tree", 1, "Timeline 1");

		assertTrue(output.contains(
				"ERR GitException: Could not switch timeline to \"Timeline 1\"; the world was returned to the previous checkpoint (unsaved changes were discarded)."),
				output);
		CheckpointStore after = new CheckpointStore(worldDir);
		assertEquals(hashC, git("rev-parse", "refs/heads/main").strip());
		assertEquals("third", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("C", "A"), after.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(List.of("Main", "Timeline 1"), sideAndMainNames(after));
		assertEquals(hashB, git("rev-parse", "refs/checkpoint/timelines/t1").strip());
		assertTrue(gitExit("rev-parse", "--verify", "refs/checkpoint/timelines/t2") != 0);
	}

	@Test
	void switchTimelineWithEmptyMainDoesNotClaimRollbackOnFailure() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		assertEquals(1, store.deleteCheckpoint("A"));
		assertTrue(store.listCheckpoints().isEmpty());

		String output = runSwitchWithFakeGit("read-tree", 1, "Timeline 1");

		assertTrue(output.contains(
				"ERR GitException: Could not switch timeline to \"Timeline 1\"; the Main timeline was empty and the world files may be partially updated. Check the world folder before opening the game."),
				output);
		CheckpointStore after = new CheckpointStore(worldDir);
		assertTrue(after.listCheckpoints().isEmpty());
		assertEquals(List.of("Main", "Timeline 1"), sideAndMainNames(after));
		assertEquals(hashB, git("rev-parse", "refs/checkpoint/timelines/t1").strip());
	}

	@Test
	void switchTimelineKeepsRefsAndMetadataConsistentWhenRemovingChosenRefFails() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "third");
		String hashC = store.saveCheckpoint("C").orElseThrow();

		String output = runSwitchWithFakeGit("delete-timeline-ref", 0, "Timeline 1");

		assertTrue(output.contains(
				"ERR GitException: Timeline switched, but the previous timeline entry could not be removed:"),
				output);
		CheckpointStore after = new CheckpointStore(worldDir);
		assertEquals(hashB, git("rev-parse", "refs/heads/main").strip());
		assertEquals("second", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("Main", "Timeline 1", "Timeline 2"), sideAndMainNames(after));
		assertEquals(hashB, git("rev-parse", "refs/checkpoint/timelines/t1").strip());
		assertEquals(hashC, git("rev-parse", "refs/checkpoint/timelines/t2").strip());
		assertEquals("t1\tTimeline 1\nt2\tTimeline 2\n",
				Files.readString(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("timelines")));
	}

	@Test
	void timelineOperationsOnUnversionedWorldFailWithoutCreatingRepo() {
		CheckpointStore store = new CheckpointStore(worldDir);

		IllegalArgumentException switchError = assertThrows(IllegalArgumentException.class,
				() -> store.switchTimeline("Timeline 1"));
		assertTrue(switchError.getMessage().contains("no checkpoints"), switchError.getMessage());
		IllegalArgumentException renameError = assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Timeline 1", "Casa"));
		assertTrue(renameError.getMessage().contains("no checkpoints"), renameError.getMessage());
		IllegalArgumentException deleteError = assertThrows(IllegalArgumentException.class,
				() -> store.deleteCheckpoint("A"));
		assertTrue(deleteError.getMessage().contains("no checkpoints"), deleteError.getMessage());
		assertFalse(Files.exists(worldDir.resolve(".git")));
		assertEquals(List.of(new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true)), store.listTimelines());
	}

	private String runSwitchWithFakeGit(String mode, int failTimes, String query) throws Exception {
		org.junit.jupiter.api.Assumptions.assumeFalse(
				System.getProperty("os.name", "").toLowerCase().contains("win"), "fake git shell is POSIX only");
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.isExecutable(Path.of("/bin/bash")),
				"/bin/bash needed for fake git");
		String realGit = realGitExecutable();
		org.junit.jupiter.api.Assumptions.assumeFalse(realGit.isEmpty(), "git not found");
		Path fakeDir = Files.createDirectories(root.resolve("fake-bin-" + mode + "-" + System.nanoTime()));
		Path fakeGit = fakeDir.resolve("git");
		Path countFile = root.resolve("fake-count-" + mode + "-" + System.nanoTime());
		String script = "#!/bin/bash\n"
				+ "args=(\"$@\")\n"
				+ "i=0\n"
				+ "while [ \"$i\" -lt \"${#args[@]}\" ]; do\n"
				+ "  if [ \"${args[$i]}\" = \"-c\" ]; then i=$((i+2)); else break; fi\n"
				+ "done\n"
				+ "cmd=\"${args[$i]:-}\"\n"
				+ "case \"${FAKE_MODE:-}\" in\n"
				+ "  read-tree)\n"
				+ "    if [ \"$cmd\" = \"read-tree\" ] && [ -n \"${FAKE_COUNT_FILE:-}\" ]; then\n"
				+ "      n=0; if [ -f \"$FAKE_COUNT_FILE\" ]; then n=$(cat \"$FAKE_COUNT_FILE\"); fi\n"
				+ "      n=$((n+1)); echo \"$n\" > \"$FAKE_COUNT_FILE\"\n"
				+ "      if [ \"$n\" -le \"${FAKE_FAIL_TIMES:-0}\" ]; then echo \"fake read-tree failure $n\" >&2; exit 1; fi\n"
				+ "    fi ;;\n"
				+ "  delete-timeline-ref)\n"
				+ "    if [ \"$cmd\" = \"update-ref\" ]; then\n"
				+ "      saw_delete=0\n"
				+ "      for a in \"${args[@]}\"; do\n"
				+ "        if [ \"$a\" = \"-d\" ]; then saw_delete=1; fi\n"
				+ "        if [ \"$saw_delete\" = \"1\" ]; then\n"
				+ "          case \"$a\" in refs/checkpoint/timelines/*)\n"
				+ "            echo \"fake timeline ref delete failure\" >&2; exit 1;; esac\n"
				+ "        fi\n"
				+ "      done\n"
				+ "    fi ;;\n"
				+ "esac\n"
				+ "exec \"" + realGit + "\" \"${args[@]}\"\n";
		Files.writeString(fakeGit, script, StandardCharsets.UTF_8);
		Files.setPosixFilePermissions(fakeGit,
				java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
		String javaBinary = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Path outputFile = root.resolve("runner-output-" + mode + "-" + System.nanoTime() + ".txt");
		ProcessBuilder builder = new ProcessBuilder(javaBinary, "-cp", System.getProperty("java.class.path"),
				SwitchRunner.class.getName(), worldDir.toString(), query);
		builder.redirectErrorStream(true);
		builder.redirectOutput(outputFile.toFile());
		String oldPath = builder.environment().getOrDefault("PATH", "");
		builder.environment().put("PATH", fakeDir + java.io.File.pathSeparator + oldPath);
		builder.environment().put("FAKE_MODE", mode);
		builder.environment().put("FAKE_COUNT_FILE", countFile.toString());
		builder.environment().put("FAKE_FAIL_TIMES", Integer.toString(failTimes));
		Process child = builder.start();
		try {
			boolean finished = child.waitFor(60, java.util.concurrent.TimeUnit.SECONDS);
			String output = Files.exists(outputFile) ? Files.readString(outputFile, StandardCharsets.UTF_8) : "";
			assertTrue(finished, "switch runner timed out; output=" + output);
			assertEquals(0, child.exitValue(), "runner failed: " + output);
			return output;
		} finally {
			if (child.isAlive()) {
				child.destroyForcibly();
				child.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
			}
		}
	}

	private static String realGitExecutable() throws Exception {
		Path outputFile = Files.createTempFile("checkpoint-git-lookup-", ".txt");
		try {
			Process process = new ProcessBuilder("/bin/bash", "-c", "command -v git")
					.redirectErrorStream(true)
					.redirectOutput(outputFile.toFile())
					.start();
			try {
				if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
					process.destroyForcibly();
					process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
					return "";
				}
				String output = Files.readString(outputFile, StandardCharsets.UTF_8);
				if (process.exitValue() != 0) {
					return "";
				}
				return output.lines().findFirst().orElse("").strip();
			} finally {
				if (process.isAlive()) {
					process.destroyForcibly();
				}
			}
		} finally {
			Files.deleteIfExists(outputFile);
		}
	}

	public static final class SwitchRunner {
		public static void main(String[] args) {
			try {
				RestoreResult result = new CheckpointStore(Path.of(args[0])).switchTimeline(args[1]);
				System.out.println("OK " + result.target().message());
			} catch (Throwable t) {
				System.out.println("ERR " + t.getClass().getSimpleName() + ": "
						+ String.valueOf(t.getMessage()).replace('\n', ' '));
			}
			System.out.flush();
		}
	}

	private static List<String> sideNames(CheckpointStore store) {
		return store.listTimelines().stream()
				.filter(timeline -> !timeline.current())
				.map(Timeline::name)
				.toList();
	}

	private static List<String> sideAndMainNames(CheckpointStore store) {
		return store.listTimelines().stream().map(Timeline::name).toList();
	}

	private static void assertNotEqualsZero(int value) {
		assertFalse(value == 0, "expected git command to fail");
	}

	private String git(String... args) throws Exception {
		List<String> command = new ArrayList<>();
		command.add("git");
		command.addAll(List.of(args));
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.directory(worldDir.toFile());
		builder.redirectErrorStream(true);
		Process process = builder.start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		int exit = process.waitFor();
		assertEquals(0, exit, "git " + String.join(" ", args) + " failed: " + output);
		return output;
	}

	private int gitExit(String... args) throws Exception {
		List<String> command = new ArrayList<>();
		command.add("git");
		command.addAll(List.of(args));
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.directory(worldDir.toFile());
		builder.redirectErrorStream(true);
		Process process = builder.start();
		process.getInputStream().readAllBytes();
		return process.waitFor();
	}

	private static void write(Path path, String content) throws IOException {
		Files.createDirectories(path.getParent());
		Files.writeString(path, content, StandardCharsets.UTF_8);
	}

	private static String read(Path path) throws IOException {
		return Files.readString(path, StandardCharsets.UTF_8);
	}
}
