package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckpointServerTest {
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

	@Test
	void nonDedicatedServerNeverReadsOrAppliesPending() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());
		PendingRestore.write(pendingFile, baseHash);

		assertEquals(Optional.empty(), CheckpointServer.readPending(false, pendingFile));
		assertEquals(Optional.empty(), CheckpointServer.applyPending(false, worldDir, pendingFile));

		assertTrue(Files.exists(pendingFile));
		assertEquals("new world", read(worldDir.resolve("level.dat")));
		assertEquals("Later", store.listCheckpoints().get(0).message());
	}

	@Test
	void dedicatedServerReadsAndAppliesPending() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());
		PendingRestore.write(pendingFile, baseHash);

		Optional<PendingRestore> pending = CheckpointServer.readPending(true, pendingFile);
		assertTrue(pending.isPresent());
		assertEquals(baseHash, pending.get().hash());

		Optional<RestoreResult> result = CheckpointServer.applyPending(true, worldDir, pendingFile);
		assertTrue(result.isPresent());
		assertEquals("Base", result.get().target().message());
		assertFalse(result.get().alreadyAtTarget());
		assertEquals(Optional.of("Timeline 1"), result.get().savedTimelineName());
		assertFalse(Files.exists(pendingFile));
		assertEquals("world", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("Base"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(List.of("Main", "Timeline 1"),
				store.listTimelines().stream().map(Timeline::name).toList());
	}

	@Test
	void nonDedicatedReadIgnoresCorruptPendingButDedicatedReadRejectsIt() throws Exception {
		Files.createDirectories(pendingFile.getParent());
		Files.writeString(pendingFile, "corrupt");

		assertEquals(Optional.empty(), CheckpointServer.readPending(false, pendingFile));
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> CheckpointServer.readPending(true, pendingFile));
		assertEquals("Invalid pending restore file.", error.getMessage());
	}

	private static void write(Path path, String content) throws IOException {
		Files.createDirectories(path.getParent());
		Files.writeString(path, content, StandardCharsets.UTF_8);
	}

	private static String read(Path path) throws IOException {
		return Files.readString(path, StandardCharsets.UTF_8);
	}
}
