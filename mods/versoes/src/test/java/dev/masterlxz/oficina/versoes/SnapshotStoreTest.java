package dev.masterlxz.oficina.versoes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnapshotStoreTest {
	@TempDir
	Path worldDir;

	@Test
	void firstSnapshotCreatesRepoAndDoesNotTrackSessionLock() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);

		Optional<String> hash = store.saveSnapshot("Antes da casa");

		assertTrue(hash.isPresent());
		assertEquals(40, hash.get().length());
		assertTrue(Files.isDirectory(worldDir.resolve(".git")));
		List<String> tracked = lines(git("ls-files"));
		assertTrue(tracked.contains("level.dat"));
		assertTrue(tracked.contains("region/r.0.0.mca"));
		assertFalse(tracked.contains("session.lock"));

		List<Snapshot> snapshots = store.listSnapshots();
		assertEquals(1, snapshots.size());
		assertEquals(hash.get(), snapshots.get(0).hash());
		assertEquals("Antes da casa", snapshots.get(0).message());
		assertFalse(snapshots.get(0).date().isBlank());
	}

	@Test
	void savingWithoutChangesReturnsEmptyAndOnlySessionLockChangesAreIgnored() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		assertTrue(store.saveSnapshot("Base").isPresent());

		write(worldDir.resolve("session.lock"), "outro lock");
		assertTrue(store.saveSnapshot("Sem mudança").isEmpty());
		assertEquals(1, store.listSnapshots().size());

		write(worldDir.resolve("level.dat"), "mundo mudado");
		assertTrue(store.saveSnapshot("Depois").isPresent());
	}

	@Test
	void listShowsNewestFirstAndTrimsTheName() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		assertTrue(store.saveSnapshot("  Primeira  ").isPresent());
		write(worldDir.resolve("level.dat"), "mundo mudado");
		assertTrue(store.saveSnapshot("Segunda").isPresent());

		List<Snapshot> snapshots = store.listSnapshots();
		assertEquals(List.of("Segunda", "Primeira"),
				snapshots.stream().map(Snapshot::message).toList());
	}

	@Test
	void unversionedWorldListsNothingAndDoesNotCreateRepo() {
		List<Snapshot> snapshots = new SnapshotStore(worldDir).listSnapshots();

		assertTrue(snapshots.isEmpty());
		assertFalse(Files.exists(worldDir.resolve(".git")));
	}

	@Test
	void invalidNamesAreRejectedBeforeCreatingRepo() {
		List<String> invalidNames = List.of("", "   ", "uma\nlinha", "x".repeat(SnapshotStore.MAX_NAME_LENGTH + 1));
		for (String name : invalidNames) {
			SnapshotStore store = new SnapshotStore(worldDir);
			assertThrows(IllegalArgumentException.class, () -> store.saveSnapshot(name), "nome deveria falhar: " + name);
			assertFalse(Files.exists(worldDir.resolve(".git")), "não deveria criar .git para nome inválido: " + name);
		}
	}

	private void writeWorldFiles() throws IOException {
		write(worldDir.resolve("level.dat"), "mundo");
		write(worldDir.resolve("region").resolve("r.0.0.mca"), "regiao");
		write(worldDir.resolve("session.lock"), "lock");
	}

	private static void write(Path path, String content) throws IOException {
		Files.createDirectories(path.getParent());
		Files.writeString(path, content, StandardCharsets.UTF_8);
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
		assertEquals(0, exit, "git " + String.join(" ", args) + " falhou: " + output);
		return output;
	}

	private static List<String> lines(String output) {
		return output.lines().toList();
	}
}
