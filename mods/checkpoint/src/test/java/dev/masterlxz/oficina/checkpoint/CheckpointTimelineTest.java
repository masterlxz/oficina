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

		Timeline renamed = store.renameTimeline("Timeline 1", "  Casa antiga  ");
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
				() -> store.renameTimeline("Casa antiga", "timeline 2")).getMessage().contains("already a timeline named"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("Main", "Casa")).getMessage().contains("Main timeline cannot be renamed"));
		assertTrue(assertThrows(IllegalArgumentException.class,
				() -> store.renameTimeline("missing", "Casa")).getMessage().contains("Could not find timeline"));
		assertEquals(List.of("Main", "Casa antiga", "Timeline 2"), sideAndMainNames(store));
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

		Files.writeString(metaFile, "garbage\n", StandardCharsets.UTF_8);
		IllegalArgumentException corrupt = assertThrows(IllegalArgumentException.class, store::listTimelines);
		assertTrue(corrupt.getMessage().contains("timeline metadata"), corrupt.getMessage());
		assertEquals(hashA, git("rev-parse", "refs/heads/main").strip());
		assertEquals("world", read(worldDir.resolve("level.dat")));

		Files.writeString(metaFile, "", StandardCharsets.UTF_8);
		IllegalArgumentException orphanRef = assertThrows(IllegalArgumentException.class, store::listTimelines);
		assertTrue(orphanRef.getMessage().contains("timeline metadata"), orphanRef.getMessage());

		Files.writeString(metaFile, original, StandardCharsets.UTF_8);
		Path outside = root.resolve("outside-meta");
		Files.writeString(outside, original, StandardCharsets.UTF_8);
		Files.delete(metaFile);
		Files.createSymbolicLink(metaFile, outside);
		IllegalArgumentException symlink = assertThrows(IllegalArgumentException.class, store::listTimelines);
		assertTrue(symlink.getMessage().contains("symlink")
				|| symlink.getMessage().contains("timeline metadata"), symlink.getMessage());
		assertEquals(original, Files.readString(outside, StandardCharsets.UTF_8));
	}

	@Test
	void timelineOperationsOnUnversionedWorldFailWithoutCreatingRepo() {
		CheckpointStore store = new CheckpointStore(worldDir);

		assertThrows(IllegalArgumentException.class, () -> store.switchTimeline("Timeline 1"));
		assertThrows(IllegalArgumentException.class, () -> store.renameTimeline("Timeline 1", "Casa"));
		assertThrows(IllegalArgumentException.class, () -> store.deleteCheckpoint("A"));
		assertFalse(Files.exists(worldDir.resolve(".git")));
		assertEquals(List.of(new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true)), store.listTimelines());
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
