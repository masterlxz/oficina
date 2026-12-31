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
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class PendingRestoreApplierTest {
	@TempDir
	Path root;
	Path worldDir;
	Path pendingFile;

	@BeforeEach
	void setUp() throws Exception {
		worldDir = Files.createDirectories(root.resolve("world"));
		pendingFile = PendingRestore.path(root.resolve("server"));
		write(worldDir.resolve("level.dat"), "world");
		write(worldDir.resolve("session.lock"), "lock");
	}

	private CheckpointStore storeWithSideTimeline() throws IOException {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		store.saveCheckpoint("Later").orElseThrow();
		store.restoreCheckpoint("Base");
		return store;
	}

	@Test
	void missingPendingDoesNothing() throws Exception {
		write(worldDir.resolve("level.dat"), "changed");
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());

		Optional<PendingRestoreApplier.Applied> result = PendingRestoreApplier.apply(worldDir, pendingFile);

		assertTrue(result.isEmpty());
		assertEquals("changed", read(worldDir.resolve("level.dat")));
		assertEquals(1, store.listCheckpoints().size());
	}

	@Test
	void appliesRestoreDeletesPendingAndPreservesOldMainAsSideTimeline() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());
		write(worldDir.resolve("level.dat"), "unsaved change");
		PendingRestore.write(pendingFile, baseHash);

		Optional<PendingRestoreApplier.Applied> applied = PendingRestoreApplier.apply(worldDir, pendingFile);

		assertTrue(applied.isPresent());
		assertEquals(PendingRestore.restore(baseHash), applied.get().pending());
		RestoreResult result = applied.get().result();
		assertEquals("Base", result.target().message());
		assertEquals(baseHash, result.target().hash());
		assertFalse(result.alreadyAtTarget());
		assertEquals(Optional.of("Timeline 1"), result.savedTimelineName());
		assertEquals("world", read(worldDir.resolve("level.dat")));
		assertFalse(Files.exists(pendingFile));
		List<Checkpoint> checkpoints = store.listCheckpoints();
		assertEquals(List.of("Base"),
				checkpoints.stream().map(Checkpoint::message).toList());
		assertEquals(List.of("Main", "Timeline 1"),
				store.listTimelines().stream().map(Timeline::name).toList());
	}

	@Test
	void appliesSwitchConsumesSideTimelineAndPreservesOldMain() throws Exception {
		CheckpointStore store = storeWithSideTimeline();
		write(worldDir.resolve("level.dat"), "unsaved change");
		PendingRestore.write(pendingFile, PendingRestore.switchTimeline("t1"));

		Optional<PendingRestoreApplier.Applied> applied = PendingRestoreApplier.apply(worldDir, pendingFile);

		assertTrue(applied.isPresent());
		assertEquals(PendingRestore.switchTimeline("t1"), applied.get().pending());
		RestoreResult result = applied.get().result();
		assertEquals("Later", result.target().message());
		assertFalse(result.alreadyAtTarget());
		assertEquals(Optional.of("Timeline 2"), result.savedTimelineName());
		assertEquals("later", read(worldDir.resolve("level.dat")));
		assertFalse(Files.exists(pendingFile));
		assertEquals(List.of("Later", "Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		List<Timeline> timelines = store.listTimelines();
		assertEquals(List.of("Main", "Timeline 2"), timelines.stream().map(Timeline::name).toList());
		assertEquals(Timeline.MAIN_ID, timelines.get(0).id());
		assertEquals("t2", timelines.get(1).id());
	}

	@Test
	void alreadyAtTargetStillDeletesPending() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		PendingRestore.write(pendingFile, baseHash);

		Optional<PendingRestoreApplier.Applied> applied = PendingRestoreApplier.apply(worldDir, pendingFile);

		assertTrue(applied.isPresent());
		assertTrue(applied.get().result().alreadyAtTarget());
		assertTrue(applied.get().result().savedTimelineName().isEmpty());
		assertFalse(Files.exists(pendingFile));
		assertEquals("world", read(worldDir.resolve("level.dat")));
	}

	@Test
	void applyRefusesWhileSessionLockIsHeldAndKeepsPending() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());
		PendingRestore.write(pendingFile, baseHash);

		try (FileChannel channel = FileChannel.open(worldDir.resolve("session.lock"), StandardOpenOption.WRITE);
				FileLock lock = channel.lock()) {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> PendingRestoreApplier.apply(worldDir, pendingFile));
			assertTrue(error.getMessage().contains("open somewhere else"));
		}

		assertTrue(Files.exists(pendingFile));
		assertEquals("new world", read(worldDir.resolve("level.dat")));
		assertEquals("Later", store.listCheckpoints().get(0).message());
	}

	@Test
	void switchApplyRefusesWhileSessionLockIsHeldAndKeepsPending() throws Exception {
		CheckpointStore store = storeWithSideTimeline();
		write(worldDir.resolve("level.dat"), "unsaved change");
		PendingRestore.write(pendingFile, PendingRestore.switchTimeline("t1"));

		try (FileChannel channel = FileChannel.open(worldDir.resolve("session.lock"), StandardOpenOption.WRITE);
				FileLock lock = channel.lock()) {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> PendingRestoreApplier.apply(worldDir, pendingFile));
			assertTrue(error.getMessage().contains("open somewhere else"));
		}

		assertTrue(Files.exists(pendingFile));
		assertEquals("unsaved change", read(worldDir.resolve("level.dat")));
		List<Timeline> timelines = store.listTimelines();
		assertEquals(List.of("Main", "Timeline 1"), timelines.stream().map(Timeline::name).toList());
		assertEquals("Base", store.listCheckpoints().get(0).message());
	}

	@Test
	void restoreAppliedButPendingCleanupFailureReportsItAndKeepsPending() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "chmod test is POSIX only");
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		PendingRestore.write(pendingFile, baseHash);
		Path directory = pendingFile.getParent();
		var original = Files.getPosixFilePermissions(directory);
		try {
			Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("r-xr-xr-x"));
			assumeFalse(Files.isWritable(directory), "root ignores directory permissions");
			IOException error = assertThrows(IOException.class,
					() -> PendingRestoreApplier.apply(worldDir, pendingFile));
			assertTrue(error.getMessage().contains("Restore applied, but could not delete pending restore file"));
			assertEquals("world", read(worldDir.resolve("level.dat")));
			assertTrue(Files.exists(pendingFile));
		} finally {
			Files.setPosixFilePermissions(directory, original);
		}
	}

	@Test
	void switchAppliedButPendingCleanupFailureReportsItAndKeepsPending() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "chmod test is POSIX only");
		storeWithSideTimeline();
		write(worldDir.resolve("level.dat"), "unsaved change");
		PendingRestore.write(pendingFile, PendingRestore.switchTimeline("t1"));
		Path directory = pendingFile.getParent();
		var original = Files.getPosixFilePermissions(directory);
		try {
			Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("r-xr-xr-x"));
			assumeFalse(Files.isWritable(directory), "root ignores directory permissions");
			IOException error = assertThrows(IOException.class,
					() -> PendingRestoreApplier.apply(worldDir, pendingFile));
			assertTrue(error.getMessage().contains("Switch applied, but could not delete pending restore file"));
			assertEquals("later", read(worldDir.resolve("level.dat")));
			assertTrue(Files.exists(pendingFile));
		} finally {
			Files.setPosixFilePermissions(directory, original);
		}
	}

	@Test
	void switchPendingToUnknownTimelineFailsKeepsPendingAndWorld() throws Exception {
		CheckpointStore store = storeWithSideTimeline();
		write(worldDir.resolve("level.dat"), "unsaved change");
		PendingRestore.write(pendingFile, PendingRestore.switchTimeline("t9"));

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> PendingRestoreApplier.apply(worldDir, pendingFile));

		assertTrue(error.getMessage().contains("t9"));
		assertTrue(Files.exists(pendingFile));
		assertEquals("unsaved change", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("Main", "Timeline 1"), store.listTimelines().stream().map(Timeline::name).toList());
		assertEquals("Base", store.listCheckpoints().get(0).message());
	}

	@Test
	void unknownHashMatchingCheckpointNameIsRejected() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		String hexName = "b".repeat(40);
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint(hexName).isPresent());
		PendingRestore.write(pendingFile, hexName);

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> PendingRestoreApplier.apply(worldDir, pendingFile));

		assertTrue(error.getMessage().contains(hexName));
		assertTrue(Files.exists(pendingFile));
		assertEquals("new world", read(worldDir.resolve("level.dat")));
	}

	@Test
	void unknownTargetFailsAndKeepsPendingAndWorld() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		write(worldDir.resolve("level.dat"), "changed");
		String unknownHash = "deadbeefdeadbeefdeadbeefdeadbeefdeadbeef";
		PendingRestore.write(pendingFile, unknownHash);

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> PendingRestoreApplier.apply(worldDir, pendingFile));

		assertTrue(error.getMessage().contains(unknownHash));
		assertTrue(Files.exists(pendingFile));
		assertEquals("changed", read(worldDir.resolve("level.dat")));
	}

	@Test
	void corruptPendingFailsAndKeepsFile() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		write(worldDir.resolve("level.dat"), "changed");
		Files.createDirectories(pendingFile.getParent());
		Files.writeString(pendingFile, "corrupt");

		assertThrows(IllegalArgumentException.class, () -> PendingRestoreApplier.apply(worldDir, pendingFile));

		assertTrue(Files.exists(pendingFile));
		assertEquals("changed", read(worldDir.resolve("level.dat")));
	}

	private static void write(Path path, String content) throws IOException {
		Files.createDirectories(path.getParent());
		Files.writeString(path, content, StandardCharsets.UTF_8);
	}

	private static String read(Path path) throws IOException {
		return Files.readString(path, StandardCharsets.UTF_8);
	}
}
