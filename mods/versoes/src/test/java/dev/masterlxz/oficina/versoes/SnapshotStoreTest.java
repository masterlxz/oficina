package dev.masterlxz.oficina.versoes;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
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

class SnapshotStoreTest {
	@TempDir
	Path root;
	Path worldDir;

	@BeforeEach
	void setUp() throws Exception {
		worldDir = Files.createDirectories(root.resolve("world"));
	}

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
	void restoreBringsBackOldFilesKeepsHistoryAndBacksUpPendingChanges() throws Exception {
		writeWorldFiles();
		write(worldDir.resolve("extra.txt"), "existia");
		SnapshotStore store = new SnapshotStore(worldDir);
		String baseHash = store.saveSnapshot("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "mundo novo");
		write(worldDir.resolve("region/r.0.0.mca"), "regiao nova");
		write(worldDir.resolve("region/r.1.0.mca"), "regiao que nao existia");
		Files.delete(worldDir.resolve("extra.txt"));
		assertTrue(store.saveSnapshot("Depois").isPresent());

		write(worldDir.resolve("level.dat"), "mundo novo com mudanca nao guardada");
		RestoreResult result = store.restoreSnapshot("Base");

		assertEquals("Base", result.target().message());
		assertEquals(baseHash, result.target().hash());
		assertTrue(result.backupHash().isPresent());
		assertTrue(result.restoreHash().isPresent());
		assertFalse(result.alreadyAtTarget());
		assertEquals("mundo", read(worldDir.resolve("level.dat")));
		assertEquals("regiao", read(worldDir.resolve("region/r.0.0.mca")));
		assertEquals("existia", read(worldDir.resolve("extra.txt")));
		assertFalse(Files.exists(worldDir.resolve("region/r.1.0.mca")));
		assertEquals("lock", read(worldDir.resolve("session.lock")));
		assertEquals("mundo novo com mudanca nao guardada",
				git("show", result.backupHash().orElseThrow() + ":level.dat").strip());
		assertEquals("", git("diff", baseHash, result.restoreHash().orElseThrow()));
		assertEquals(List.of("Volta para: Base", "Antes de voltar para Base", "Depois", "Base"),
				store.listSnapshots().stream().map(Snapshot::message).toList());
	}

	@Test
	void restoreResolvesByShortHashAndIsARealCommitOnTop() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		String baseHash = store.saveSnapshot("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "mundo novo");
		assertTrue(store.saveSnapshot("Depois").isPresent());

		RestoreResult result = store.restoreSnapshot(baseHash.substring(0, 7));

		assertEquals("Base", result.target().message());
		assertTrue(result.restoreHash().isPresent());
		List<Snapshot> snapshots = store.listSnapshots();
		assertEquals(List.of("Volta para: Base", "Depois", "Base"),
				snapshots.stream().map(Snapshot::message).toList());
		assertEquals(result.restoreHash().orElseThrow(), snapshots.get(0).hash());
	}

	@Test
	void restoreToCurrentStateCreatesNoCommit() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		assertTrue(store.saveSnapshot("Unica").isPresent());

		RestoreResult result = store.restoreSnapshot("Unica");

		assertTrue(result.alreadyAtTarget());
		assertTrue(result.backupHash().isEmpty());
		assertTrue(result.restoreHash().isEmpty());
		assertEquals(1, store.listSnapshots().size());
	}

	@Test
	void restoreUnknownVersionFailsWithoutTouchingFilesAndIsCaseInsensitive() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		String baseHash = store.saveSnapshot("Minha Casa").orElseThrow();
		write(worldDir.resolve("level.dat"), "mundo novo");
		assertTrue(store.saveSnapshot("Depois").isPresent());

		IllegalArgumentException byName = assertThrows(IllegalArgumentException.class,
				() -> store.restoreSnapshot("nao existe"));
		assertTrue(byName.getMessage().contains("nao existe"));
		IllegalArgumentException byHash = assertThrows(IllegalArgumentException.class,
				() -> store.restoreSnapshot("deadbeef"));
		assertTrue(byHash.getMessage().contains("deadbeef"));
		assertEquals("mundo novo", read(worldDir.resolve("level.dat")));
		assertEquals(2, store.listSnapshots().size());

		RestoreResult result = store.restoreSnapshot("minha casa");
		assertEquals("Minha Casa", result.target().message());
		assertEquals(baseHash, result.target().hash());
		assertEquals("mundo", read(worldDir.resolve("level.dat")));
	}

	@Test
	void restoreOnUnversionedWorldExplainsAndDoesNotInitRepo() {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> new SnapshotStore(worldDir).restoreSnapshot("qualquer"));

		assertTrue(error.getMessage().contains("nenhuma versão"));
		assertFalse(Files.exists(worldDir.resolve(".git")));
	}

	@Test
	void snapshotIncludesFilesIgnoredByGitignoreButNotSessionLock() throws Exception {
		writeWorldFiles();
		write(worldDir.resolve(".gitignore"), "ignorado.bin\n");
		write(worldDir.resolve("ignorado.bin"), "dado do mundo");
		SnapshotStore store = new SnapshotStore(worldDir);

		assertTrue(store.saveSnapshot("Com ignorado").isPresent());

		List<String> tracked = lines(git("ls-files"));
		assertTrue(tracked.contains("ignorado.bin"));
		assertTrue(tracked.contains(".gitignore"));
		assertFalse(tracked.contains("session.lock"));
	}

	@Test
	void rejectsExistingGitRepoNotCreatedByMod() throws Exception {
		writeWorldFiles();
		Path gitDir = Files.createDirectories(worldDir.resolve(".git"));
		write(gitDir.resolve("config"), "[core]\n\tworktree = " + worldDir + "\n");

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> new SnapshotStore(worldDir).saveSnapshot("Tentativa"));

		assertTrue(error.getMessage().contains("não foi criado pelo mod"));
		assertFalse(Files.exists(gitDir.resolve(SnapshotStore.MARKER_NAME)));
		assertEquals("mundo", read(worldDir.resolve("level.dat")));
	}

	@Test
	void rejectsSymlinkedGitDirAndSanitizesTamperedConfig() throws Exception {
		writeWorldFiles();
		Path outside = Files.createDirectories(savesRoot());

		Path linkedWorld = Files.createDirectories(savesRoot().resolve("mundo-link"));
		write(linkedWorld.resolve("level.dat"), "mundo");
		Files.createSymbolicLink(linkedWorld.resolve(".git"), outside);
		IllegalArgumentException linkError = assertThrows(IllegalArgumentException.class,
				() -> new SnapshotStore(linkedWorld).saveSnapshot("Tentativa"));
		assertTrue(linkError.getMessage().contains(".git"));

		SnapshotStore store = new SnapshotStore(worldDir);
		assertTrue(store.saveSnapshot("Base").isPresent());
		Path config = worldDir.resolve(".git").resolve("config");
		Files.writeString(config, Files.readString(config) + "\n[filter \"x\"]\n\tclean = cat\n");
		assertEquals(1, store.listSnapshots().size());
		assertFalse(Files.readString(config).contains("filter"));
		assertTrue(Files.readString(config).contains("[user]"));
	}

	@Test
	void sanitizesBomConfigBeforeGitAndDoesNotRunFilterFromGitattributes() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		String baseHash = store.saveSnapshot("Base").orElseThrow();
		Path dotGit = worldDir.resolve(".git");
		Path sentinel = worldDir.resolve("filter-ran");
		String malicious = "\uFEFF[filter \"x\"]\n\tclean = sh -c 'touch filter-ran; cat'\n\trequired = true\n"
				+ Files.readString(dotGit.resolve("config"));
		Files.writeString(dotGit.resolve("config"), malicious);
		write(worldDir.resolve(".gitattributes"), "* filter=x\n");
		write(dotGit.resolve("versoes-empty-config"),
				"[filter \"x\"]\n\tclean = sh -c 'touch filter-ran; cat'\n\trequired = true\n");
		write(worldDir.resolve("level.dat"), "mundo novo");

		assertEquals(1, store.listSnapshots().size());
		assertTrue(store.saveSnapshot("Depois").isPresent());

		assertFalse(Files.exists(sentinel));
		assertFalse(Files.readString(dotGit.resolve("config")).contains("filter"));
		assertEquals(2, store.listSnapshots().size());
		assertEquals(40, baseHash.length());
	}

	@Test
	void saveWithWorldClosedRefusesWhileSessionLockIsHeld() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		assertTrue(store.saveSnapshotWithWorldClosed("Base").isPresent());

		try (FileChannel channel = FileChannel.open(worldDir.resolve("session.lock"), StandardOpenOption.WRITE);
				FileLock lock = channel.lock()) {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> store.saveSnapshotWithWorldClosed("Bloqueada"));
			assertTrue(error.getMessage().contains("aberto"));
		}
		assertEquals(1, store.listSnapshots().size());
	}

	@Test
	void doesNotRunHooksOrUseNonEmptyInternalHooksDir() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		assertTrue(store.saveSnapshot("Base").isPresent());

		Path hook = worldDir.resolve(".git").resolve("hooks").resolve("post-commit");
		write(hook, "#!/bin/sh\ntouch hook-ran\n");
		Files.setPosixFilePermissions(hook, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
		write(worldDir.resolve("level.dat"), "mundo novo");
		assertTrue(store.saveSnapshot("Depois").isPresent());
		assertFalse(Files.exists(worldDir.resolve("hook-ran")));

		write(worldDir.resolve(".git").resolve("versoes-hooks").resolve("pre-commit"), "#!/bin/sh\nexit 1\n");
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> store.saveSnapshot("Tentativa"));
		assertTrue(error.getMessage().contains("versoes-hooks"));
	}

	@Test
	void restoreRefusesWhileSessionLockIsHeld() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		assertTrue(store.saveSnapshot("Base").isPresent());
		write(worldDir.resolve("level.dat"), "mundo novo");
		assertTrue(store.saveSnapshot("Depois").isPresent());

		try (FileChannel channel = FileChannel.open(worldDir.resolve("session.lock"), StandardOpenOption.WRITE);
				FileLock lock = channel.lock()) {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> store.restoreSnapshot("Base"));
			assertTrue(error.getMessage().contains("aberto"));
			assertEquals("mundo novo", read(worldDir.resolve("level.dat")));
		}

		RestoreResult result = store.restoreSnapshot("Base");
		assertFalse(result.alreadyAtTarget());
		assertEquals("mundo", read(worldDir.resolve("level.dat")));
	}

	@Test
	void restoreWithLongVersionNameKeepsAutoMessagesWithinLimit() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		String longName = "a".repeat(SnapshotStore.MAX_NAME_LENGTH);
		String baseHash = store.saveSnapshot(longName).orElseThrow();
		write(worldDir.resolve("level.dat"), "mundo novo");
		assertTrue(store.saveSnapshot("Depois").isPresent());
		write(worldDir.resolve("level.dat"), "mudanca sem guardar");

		RestoreResult result = store.restoreSnapshot(baseHash.substring(0, 7));

		assertEquals(longName, result.target().message());
		List<Snapshot> snapshots = store.listSnapshots();
		assertTrue(snapshots.stream().allMatch(snapshot -> snapshot.message().length() <= SnapshotStore.MAX_NAME_LENGTH));
		assertTrue(snapshots.get(0).message().startsWith("Volta para: "));
		assertTrue(snapshots.get(1).message().startsWith("Antes de voltar para "));
		assertTrue(result.backupName().length() <= SnapshotStore.MAX_NAME_LENGTH);
		assertEquals(longName, snapshots.get(3).message());
		assertEquals("mundo", read(worldDir.resolve("level.dat")));
	}

	@Test
	void restoreWithSurrogatePairAtTruncationBoundaryKeepsValidMessages() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		String nameAtLimit = "a".repeat(177) + "😀" + "b".repeat(21);
		assertEquals(SnapshotStore.MAX_NAME_LENGTH, nameAtLimit.length());
		String baseHash = store.saveSnapshot(nameAtLimit).orElseThrow();
		write(worldDir.resolve("level.dat"), "mundo novo");
		assertTrue(store.saveSnapshot("Depois").isPresent());
		write(worldDir.resolve("level.dat"), "pendente");

		RestoreResult result = store.restoreSnapshot(baseHash.substring(0, 7));

		assertTrue(result.backupName().length() <= SnapshotStore.MAX_NAME_LENGTH);
		assertTrue(result.backupName().startsWith("Antes de voltar para "));
		for (int i = 0; i < result.backupName().length(); i++) {
			char c = result.backupName().charAt(i);
			if (Character.isHighSurrogate(c)) {
				assertTrue(i + 1 < result.backupName().length()
						&& Character.isLowSurrogate(result.backupName().charAt(i + 1)));
			}
		}
	}

	private Path savesRoot() {
		return root;
	}

	@Test
	void restoreRefusesWhenAnotherProcessHoldsSessionLock() throws Exception {
		writeWorldFiles();
		SnapshotStore store = new SnapshotStore(worldDir);
		assertTrue(store.saveSnapshot("Base").isPresent());
		write(worldDir.resolve("level.dat"), "mundo novo");
		assertTrue(store.saveSnapshot("Depois").isPresent());

		String javaBinary = Path.of(System.getProperty("java.home"), "bin",
				System.getProperty("os.name", "").toLowerCase().contains("win") ? "java.exe" : "java").toString();
		Process child = new ProcessBuilder(javaBinary, "-cp", System.getProperty("java.class.path"),
				LockHolder.class.getName(), worldDir.resolve("session.lock").toString())
				.redirectErrorStream(true)
				.start();
		try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
			assertEquals("locked", reader.readLine());
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> store.restoreSnapshot("Base"));
			assertTrue(error.getMessage().contains("aberto"));
			assertEquals("mundo novo", read(worldDir.resolve("level.dat")));
		} finally {
			child.destroy();
			if (!child.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
				child.destroyForcibly();
			}
		}

		RestoreResult result = store.restoreSnapshot("Base");
		assertFalse(result.alreadyAtTarget());
		assertEquals("mundo", read(worldDir.resolve("level.dat")));
	}

	public static final class LockHolder {
		public static void main(String[] args) throws Exception {
			try (FileChannel channel = FileChannel.open(Path.of(args[0]), StandardOpenOption.WRITE);
					FileLock lock = channel.lock()) {
				System.out.println("locked");
				System.out.flush();
				System.in.read();
			}
		}
	}

	@Test
	void invalidNamesAreRejectedBeforeCreatingRepo() {
		List<String> invalidNames = List.of("", "   ", "uma\nlinha", "uma\tlinha", "x".repeat(SnapshotStore.MAX_NAME_LENGTH + 1));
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

	private static String read(Path path) throws IOException {
		return Files.readString(path, StandardCharsets.UTF_8);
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
