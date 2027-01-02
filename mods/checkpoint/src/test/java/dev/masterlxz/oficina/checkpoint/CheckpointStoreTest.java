package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CheckpointStoreTest {
	private static final String EXPECTED_CANONICAL_CONFIG_SHA1 = String.join("\n",
			"[core]",
			"\trepositoryformatversion = 0",
			"\tfilemode = false",
			"\tbare = false",
			"\tlogallrefupdates = true",
			"\tautocrlf = false",
			"[user]",
			"\tname = oficina-checkpoint",
			"\temail = checkpoint@localhost",
			"[commit]",
			"\tgpgsign = false",
			"[maintenance]",
			"\tauto = false",
			"[gc]",
			"\tautoDetach = false",
			"");
	private static final String EXPECTED_CANONICAL_CONFIG_SHA256 = String.join("\n",
			"[extensions]",
			"\tobjectformat = sha256",
			"[core]",
			"\trepositoryformatversion = 1",
			"\tfilemode = false",
			"\tbare = false",
			"\tlogallrefupdates = true",
			"\tautocrlf = false",
			"[user]",
			"\tname = oficina-checkpoint",
			"\temail = checkpoint@localhost",
			"[commit]",
			"\tgpgsign = false",
			"[maintenance]",
			"\tauto = false",
			"[gc]",
			"\tautoDetach = false",
			"");
	private static final String META_NOT_NORMAL_MESSAGE =
			"The checkpoint timeline metadata folder is not a normal directory; the checkpoint mod does not touch it.";
	private static final String SCREENSHOTS_NOT_NORMAL_MESSAGE =
			"The checkpoint screenshots folder is not a normal directory; the checkpoint mod does not touch it.";
	private static final String NAMES_NOT_NORMAL_MESSAGE =
			"The checkpoint name metadata folder is not a normal directory; the checkpoint mod does not touch it.";
	private static final String HOOKS_NOT_EMPTY_MESSAGE =
			"The world's .git/checkpoint-hooks is not an empty directory of the checkpoint mod;"
					+ " the checkpoint mod does not touch it.";

	@TempDir
	Path root;
	Path worldDir;

	@BeforeEach
	void setUp() throws Exception {
		worldDir = Files.createDirectories(root.resolve("world"));
	}

	@Test
	void rejectsFormattingCharactersInCheckpointAndTimelineNames() {
		assertEquals("ok", CheckpointStore.validateName(" ok "));
		assertEquals("Casa antiga", CheckpointStore.validateTimelineName("  Casa antiga  "));
		for (String bad : List.of("bad§name", "bad\u202Ename", "bad\u2066name")) {
			assertTrue(assertThrows(IllegalArgumentException.class, () -> CheckpointStore.validateName(bad))
					.getMessage().contains("formatting characters"), bad);
			assertTrue(assertThrows(IllegalArgumentException.class, () -> CheckpointStore.validateTimelineName(bad))
					.getMessage().contains("formatting characters"), bad);
		}
	}

	@Test
	void firstCheckpointCreatesRepoAndDoesNotTrackSessionLock() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);

		Optional<String> hash = store.saveCheckpoint("Before the house");

		assertTrue(hash.isPresent());
		assertEquals(40, hash.get().length());
		assertTrue(Files.isDirectory(worldDir.resolve(".git")));
		List<String> tracked = lines(git("ls-tree", "-r", "--name-only", "HEAD"));
		assertTrue(tracked.contains("level.dat"));
		assertTrue(tracked.contains("region/r.0.0.mca"));
		assertFalse(tracked.contains("session.lock"));

		List<Checkpoint> checkpoints = store.listCheckpoints();
		assertEquals(1, checkpoints.size());
		assertEquals(hash.get(), checkpoints.get(0).hash());
		assertEquals("Before the house", checkpoints.get(0).message());
		assertFalse(checkpoints.get(0).date().isBlank());
		assertTrue(Files.exists(worldDir.resolve(".git").resolve(CheckpointStore.MARKER_NAME)));
		assertEquals(CheckpointStore.MARKER_CONTENT,
				Files.readString(worldDir.resolve(".git").resolve(CheckpointStore.MARKER_NAME)));
		assertTrue(Files.readString(worldDir.resolve(".git").resolve("config"))
				.contains(CheckpointStore.IDENTITY_NAME));
	}

	@Test
	void savingWithoutChangesReturnsEmptyAndOnlySessionLockChangesAreIgnored() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());

		write(worldDir.resolve("session.lock"), "another lock");
		assertTrue(store.saveCheckpoint("No change").isEmpty());
		assertEquals(1, store.listCheckpoints().size());

		write(worldDir.resolve("level.dat"), "changed world");
		assertTrue(store.saveCheckpoint("Later").isPresent());
	}

	@Test
	void listShowsNewestFirstAndTrimsTheName() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("  First  ").isPresent());
		write(worldDir.resolve("level.dat"), "changed world");
		assertTrue(store.saveCheckpoint("Second").isPresent());

		List<Checkpoint> checkpoints = store.listCheckpoints();
		assertEquals(List.of("Second", "First"),
				checkpoints.stream().map(Checkpoint::message).toList());
	}

	@Test
	void unversionedWorldListsNothingAndDoesNotCreateRepo() {
		List<Checkpoint> checkpoints = new CheckpointStore(worldDir).listCheckpoints();

		assertTrue(checkpoints.isEmpty());
		assertFalse(Files.exists(worldDir.resolve(".git")));
	}

	@Test
	void restoreBringsBackOldFilesPreservesOldMainAsSideTimelineAndCreatesNoCommits() throws Exception {
		writeWorldFiles();
		write(worldDir.resolve("extra.txt"), "was there");
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		write(worldDir.resolve("region/r.0.0.mca"), "new region");
		write(worldDir.resolve("region/r.1.0.mca"), "region that did not exist");
		Files.delete(worldDir.resolve("extra.txt"));
		String laterHash = store.saveCheckpoint("Later").orElseThrow();

		write(worldDir.resolve("level.dat"), "new world with unsaved change");
		write(worldDir.resolve("region/r.2.0.mca"), "untracked file after save");
		RestoreResult result = store.restoreCheckpoint("Base");

		assertEquals("Base", result.target().message());
		assertEquals(baseHash, result.target().hash());
		assertFalse(result.alreadyAtTarget());
		assertEquals(Optional.of("Timeline 1"), result.savedTimelineName());
		assertEquals("world", read(worldDir.resolve("level.dat")));
		assertEquals("region", read(worldDir.resolve("region/r.0.0.mca")));
		assertEquals("was there", read(worldDir.resolve("extra.txt")));
		assertFalse(Files.exists(worldDir.resolve("region/r.1.0.mca")));
		assertFalse(Files.exists(worldDir.resolve("region/r.2.0.mca")));
		assertEquals("lock", read(worldDir.resolve("session.lock")));
		assertEquals(List.of("Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(baseHash, git("rev-parse", "HEAD").strip());
		assertEquals("1", git("rev-list", "--count", "HEAD").strip());
		assertEquals(laterHash, git("rev-parse", "refs/checkpoint/timelines/t1").strip());
		assertEquals(List.of("Later", "Base"), lines(git("log", "--format=%s", "refs/checkpoint/timelines/t1")));
	}

	@Test
	void restoreResolvesByShortHashAndSwitchesMainWithoutNewCommit() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());

		RestoreResult result = store.restoreCheckpoint(baseHash.substring(0, 7));

		assertEquals("Base", result.target().message());
		assertEquals(baseHash, result.target().hash());
		assertFalse(result.alreadyAtTarget());
		assertEquals(Optional.of("Timeline 1"), result.savedTimelineName());
		List<Checkpoint> checkpoints = store.listCheckpoints();
		assertEquals(List.of("Base"), checkpoints.stream().map(Checkpoint::message).toList());
		assertEquals(baseHash, checkpoints.get(0).hash());
	}

	@Test
	void restoreToCurrentStateCreatesNoCommitAndDiscardsUnsavedChanges() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String only = store.saveCheckpoint("Only").orElseThrow();
		write(worldDir.resolve("level.dat"), "unsaved change");
		write(worldDir.resolve("data/new.dat"), "untracked file after save");

		RestoreResult result = store.restoreCheckpoint("Only");

		assertTrue(result.alreadyAtTarget());
		assertTrue(result.savedTimelineName().isEmpty());
		assertEquals(1, store.listCheckpoints().size());
		assertEquals("world", read(worldDir.resolve("level.dat")));
		assertFalse(Files.exists(worldDir.resolve("data/new.dat")));
		assertEquals("lock", read(worldDir.resolve("session.lock")));
		assertEquals(only, git("rev-parse", "HEAD").strip());
		assertEquals(List.of(new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true)), store.listTimelines());
	}

	@Test
	void restoreUnknownCheckpointFailsWithoutTouchingFilesAndIsCaseInsensitive() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("My House").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());

		IllegalArgumentException byName = assertThrows(IllegalArgumentException.class,
				() -> store.restoreCheckpoint("does not exist"));
		assertTrue(byName.getMessage().contains("does not exist"));
		IllegalArgumentException byHash = assertThrows(IllegalArgumentException.class,
				() -> store.restoreCheckpoint("deadbeef"));
		assertTrue(byHash.getMessage().contains("deadbeef"));
		assertEquals("new world", read(worldDir.resolve("level.dat")));
		assertEquals(2, store.listCheckpoints().size());

		RestoreResult result = store.restoreCheckpoint("my house");
		assertEquals("My House", result.target().message());
		assertEquals(baseHash, result.target().hash());
		assertEquals("world", read(worldDir.resolve("level.dat")));
	}

	@Test
	void restoreOnUnversionedWorldExplainsAndDoesNotInitRepo() {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> new CheckpointStore(worldDir).restoreCheckpoint("anything"));

		assertTrue(error.getMessage().contains("no checkpoints"));
		assertFalse(Files.exists(worldDir.resolve(".git")));
	}

	@Test
	void checkpointIncludesFilesIgnoredByGitignoreButNotSessionLock() throws Exception {
		writeWorldFiles();
		write(worldDir.resolve(".gitignore"), "ignored.bin\n");
		write(worldDir.resolve("ignored.bin"), "world data");
		CheckpointStore store = new CheckpointStore(worldDir);

		assertTrue(store.saveCheckpoint("With ignored").isPresent());

		List<String> tracked = lines(git("ls-tree", "-r", "--name-only", "HEAD"));
		assertTrue(tracked.contains("ignored.bin"));
		assertTrue(tracked.contains(".gitignore"));
		assertFalse(tracked.contains("session.lock"));
	}

	@Test
	void rejectsExistingGitRepoNotCreatedByMod() throws Exception {
		writeWorldFiles();
		Path gitDir = Files.createDirectories(worldDir.resolve(".git"));
		write(gitDir.resolve("config"), "[core]\n\tworktree = " + worldDir + "\n");

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> new CheckpointStore(worldDir).saveCheckpoint("Attempt"));

		assertTrue(error.getMessage().contains("was not created by the checkpoint mod"));
		assertFalse(Files.exists(gitDir.resolve(CheckpointStore.MARKER_NAME)));
		assertEquals("world", read(worldDir.resolve("level.dat")));
	}

	@Test
	void rejectsSymlinkedGitDirAndSanitizesTamperedConfig() throws Exception {
		writeWorldFiles();
		Path outside = Files.createDirectories(savesRoot());

		Path linkedWorld = Files.createDirectories(savesRoot().resolve("world-link"));
		write(linkedWorld.resolve("level.dat"), "world");
		Files.createSymbolicLink(linkedWorld.resolve(".git"), outside);
		IllegalArgumentException linkError = assertThrows(IllegalArgumentException.class,
				() -> new CheckpointStore(linkedWorld).saveCheckpoint("Attempt"));
		assertTrue(linkError.getMessage().contains(".git"));

		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path config = worldDir.resolve(".git").resolve("config");
		Files.writeString(config, Files.readString(config) + "\n[filter \"x\"]\n\tclean = cat\n");
		assertEquals(1, store.listCheckpoints().size());
		assertFalse(Files.readString(config).contains("filter"));
		assertTrue(Files.readString(config).contains("[user]"));
		assertTrue(Files.readString(config).contains(CheckpointStore.IDENTITY_NAME));
	}

	@Test
	void sanitizesBomConfigBeforeGitAndDoesNotRunFilterFromGitattributes() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		Path dotGit = worldDir.resolve(".git");
		Path sentinel = worldDir.resolve("filter-ran");
		String malicious = "\uFEFF[filter \"x\"]\n\tclean = sh -c 'touch filter-ran; cat'\n\trequired = true\n"
				+ Files.readString(dotGit.resolve("config"));
		Files.writeString(dotGit.resolve("config"), malicious);
		write(worldDir.resolve(".gitattributes"), "* filter=x\n");
		// Regression bait: if the code ever points GIT_CONFIG_GLOBAL into the world (as the old mod
		// did), these hostile configs would run the filter.
		String trapConfig = "[filter \"x\"]\n\tclean = sh -c 'touch filter-ran; cat'\n\trequired = true\n";
		write(dotGit.resolve("checkpoint-empty-config"), trapConfig);
		write(dotGit.resolve("versoes-empty-config"), trapConfig);
		write(worldDir.resolve("level.dat"), "new world");

		assertEquals(1, store.listCheckpoints().size());
		assertTrue(store.saveCheckpoint("Later").isPresent());

		assertFalse(Files.exists(sentinel));
		assertFalse(Files.readString(dotGit.resolve("config")).contains("filter"));
		assertEquals(2, store.listCheckpoints().size());
		assertEquals(40, baseHash.length());
	}

	@Test
	void saveWithWorldClosedRefusesWhileSessionLockIsHeld() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpointWithWorldClosed("Base").isPresent());

		try (FileChannel channel = FileChannel.open(worldDir.resolve("session.lock"), StandardOpenOption.WRITE);
				FileLock lock = channel.lock()) {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> store.saveCheckpointWithWorldClosed("Blocked"));
			assertTrue(error.getMessage().contains("open somewhere else"));
		}
		assertEquals(1, store.listCheckpoints().size());
	}

	@Test
	void doesNotRunHooksOrUseNonEmptyInternalHooksDir() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());

		Path hook = worldDir.resolve(".git").resolve("hooks").resolve("post-commit");
		write(hook, "#!/bin/sh\ntouch hook-ran\n");
		Files.setPosixFilePermissions(hook, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());
		assertFalse(Files.exists(worldDir.resolve("hook-ran")));

		write(worldDir.resolve(".git").resolve("checkpoint-hooks").resolve("pre-commit"), "#!/bin/sh\nexit 1\n");
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> store.saveCheckpoint("Attempt"));
		assertEquals(HOOKS_NOT_EMPTY_MESSAGE, error.getMessage());
	}

	@Test
	void saveCheckpointReusesConcurrentlyCreatedHooksDirectory() throws Exception {
		writeWorldFiles();
		Path hooks = worldDir.resolve(".git").resolve(CheckpointStore.HOOKS_DIR_NAME);
		Path meta = worldDir.resolve(".git").resolve("checkpoint-meta");
		List<Path> attempts = new ArrayList<>();
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			attempts.add(dir);
			Files.createDirectory(dir);
			throw new FileAlreadyExistsException(dir.toString());
		};
		String hash;
		try {
			hash = new CheckpointStore(worldDir).saveCheckpoint("Base").orElseThrow();
		} finally {
			CheckpointStore.createDirectory = original;
		}

		assertEquals(40, hash.length());
		assertEquals(List.of(hooks, meta), attempts);
		assertTrue(Files.isDirectory(hooks));
		try (var entries = Files.list(hooks)) {
			assertFalse(entries.findAny().isPresent());
		}
	}

	@Test
	void concurrentSymlinkHooksDirectoryIsRejected() throws Exception {
		writeWorldFiles();
		// outside precisa ficar vazio: se tiver arquivo, a recusa vem de directoryIsEmpty, não do tipo symlink.
		Path outside = Files.createDirectories(root.resolve("outside-hooks"));
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			Files.createSymbolicLink(dir, outside);
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> new CheckpointStore(worldDir).saveCheckpoint("Base"));
			assertEquals(HOOKS_NOT_EMPTY_MESSAGE, error.getMessage());
		} finally {
			CheckpointStore.createDirectory = original;
		}
		try (var entries = Files.list(outside)) {
			assertFalse(entries.findAny().isPresent());
		}
	}

	@Test
	void concurrentNonEmptyHooksDirectoryIsRejected() throws Exception {
		writeWorldFiles();
		Path hooks = worldDir.resolve(".git").resolve(CheckpointStore.HOOKS_DIR_NAME);
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			Files.createDirectory(dir);
			Files.writeString(dir.resolve("pre-commit"), "#!/bin/sh\nexit 1\n", StandardCharsets.UTF_8);
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> new CheckpointStore(worldDir).saveCheckpoint("Base"));
			assertEquals(HOOKS_NOT_EMPTY_MESSAGE, error.getMessage());
		} finally {
			CheckpointStore.createDirectory = original;
		}
		assertTrue(Files.isRegularFile(hooks.resolve("pre-commit")));
	}

	@Test
	void legacyVersoesMarkerAndLegacyHooksDirStillOpenAndSave() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path dotGit = worldDir.resolve(".git");
		Files.delete(dotGit.resolve(CheckpointStore.MARKER_NAME));
		Files.delete(dotGit.resolve(CheckpointStore.HOOKS_DIR_NAME));
		write(dotGit.resolve(CheckpointStore.LEGACY_MARKER_NAME), CheckpointStore.LEGACY_MARKER_CONTENT);
		Files.createDirectory(dotGit.resolve(CheckpointStore.LEGACY_HOOKS_DIR_NAME));
		write(worldDir.resolve("level.dat"), "new world");

		List<Checkpoint> checkpoints = store.listCheckpoints();
		assertEquals(List.of("Base"), checkpoints.stream().map(Checkpoint::message).toList());
		assertFalse(Files.exists(dotGit.resolve(CheckpointStore.HOOKS_DIR_NAME)));
		assertTrue(store.saveCheckpoint("Later").isPresent());
		assertTrue(Files.isDirectory(dotGit.resolve(CheckpointStore.HOOKS_DIR_NAME)));
		assertTrue(Files.exists(dotGit.resolve(CheckpointStore.LEGACY_MARKER_NAME)));
		assertEquals(List.of("Later", "Base"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void rejectsLegacyMarkerWithWrongContent() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path dotGit = worldDir.resolve(".git");
		Files.delete(dotGit.resolve(CheckpointStore.MARKER_NAME));
		write(dotGit.resolve(CheckpointStore.LEGACY_MARKER_NAME), "wrong marker\n");

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class, store::listCheckpoints);
		assertTrue(error.getMessage().contains("was not created by the checkpoint mod"));
	}

	@Test
	void rejectsNonEmptyLegacyHooksDir() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path dotGit = worldDir.resolve(".git");
		Files.delete(dotGit.resolve(CheckpointStore.MARKER_NAME));
		write(dotGit.resolve(CheckpointStore.LEGACY_MARKER_NAME), CheckpointStore.LEGACY_MARKER_CONTENT);
		write(dotGit.resolve(CheckpointStore.LEGACY_HOOKS_DIR_NAME).resolve("pre-commit"), "#!/bin/sh\nexit 1\n");

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class, store::listCheckpoints);
		assertTrue(error.getMessage().contains("versoes-hooks"));
	}

	@Test
	void restoreByFullHashWinsOverACheckpointNamedWithThatHash() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint(baseHash).isPresent());
		write(worldDir.resolve("level.dat"), "unsaved change");

		RestoreResult result = store.restoreCheckpoint(baseHash);

		assertEquals("Base", result.target().message());
		assertEquals(baseHash, result.target().hash());
		assertEquals("world", read(worldDir.resolve("level.dat")));
	}

	@Test
	void resolveCheckpointFindsByNameAndPrefixWithoutChangingWorld() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());

		assertEquals("Base", store.resolveCheckpoint("base").message());
		assertEquals(baseHash, store.resolveCheckpoint(baseHash.substring(0, 7)).hash());
		assertThrows(IllegalArgumentException.class, () -> store.resolveCheckpoint("missing"));
		assertEquals("new world", read(worldDir.resolve("level.dat")));
		assertEquals(2, store.listCheckpoints().size());
	}

	@Test
	void restoreByExactHashDoesNotFallBackToNameOrPrefix() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		String hexName = "a".repeat(40);
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint(hexName).isPresent());

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> store.restoreCheckpointByHash(hexName));
		assertTrue(error.getMessage().contains(hexName));
		String prefix = baseHash.substring(0, 7);
		IllegalArgumentException prefixError = assertThrows(IllegalArgumentException.class,
				() -> store.restoreCheckpointByHash(prefix));
		assertTrue(prefixError.getMessage().contains(prefix));
		assertEquals("new world", read(worldDir.resolve("level.dat")));

		RestoreResult result = store.restoreCheckpointByHash(baseHash);
		assertEquals("Base", result.target().message());
		assertEquals(baseHash, result.target().hash());
		assertEquals("world", read(worldDir.resolve("level.dat")));
	}

	@Test
	void restoreByShortHexNameKeepsNamePrecedenceOverHashPrefix() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		String shortName = baseHash.substring(0, 7);
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint(shortName).isPresent());

		RestoreResult result = store.restoreCheckpoint(shortName);

		assertEquals(shortName, result.target().message());
	}

	@Test
	void restoreRefusesWhileSessionLockIsHeld() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());

		try (FileChannel channel = FileChannel.open(worldDir.resolve("session.lock"), StandardOpenOption.WRITE);
				FileLock lock = channel.lock()) {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> store.restoreCheckpoint("Base"));
			assertTrue(error.getMessage().contains("open somewhere else"));
			assertEquals("new world", read(worldDir.resolve("level.dat")));
		}

		RestoreResult result = store.restoreCheckpoint("Base");
		assertFalse(result.alreadyAtTarget());
		assertEquals("world", read(worldDir.resolve("level.dat")));
	}

	private Path savesRoot() {
		return root;
	}

	@Test
	void restoreRefusesWhenAnotherProcessHoldsSessionLock() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());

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
					() -> store.restoreCheckpoint("Base"));
			assertTrue(error.getMessage().contains("open somewhere else"));
			assertEquals("new world", read(worldDir.resolve("level.dat")));
		} finally {
			child.destroy();
			if (!child.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
				child.destroyForcibly();
			}
		}

		RestoreResult result = store.restoreCheckpoint("Base");
		assertFalse(result.alreadyAtTarget());
		assertEquals("world", read(worldDir.resolve("level.dat")));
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
	void restoreRollbackRestoresRefsAndSideTimelinesWhenFirstReadTreeFails() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		write(worldDir.resolve("level.dat"), "new world");
		String laterHash = store.saveCheckpoint("Later").orElseThrow();
		write(worldDir.resolve("level.dat"), "unsaved change");

		String output = runRestoreWithFakeGit("read-tree", 1);

		assertTrue(output.contains("ERR GitException: Could not apply checkpoint \"Base\"; the world was returned to the previous checkpoint (unsaved changes were discarded)."), output);
		assertTrue(output.endsWith("\nCOUNT=2"), output);
		assertEquals("new world", read(worldDir.resolve("level.dat")));
		CheckpointStore after = new CheckpointStore(worldDir);
		assertEquals(laterHash, git("rev-parse", "refs/heads/main").strip());
		assertEquals(List.of("Later", "Base"),
				after.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(List.of(new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true)), after.listTimelines());
		assertTrue(gitExit("rev-parse", "--verify", "refs/checkpoint/timelines/t1") != 0);
	}

	@Test
	void restoreRollbackRestoresPreviousCheckpointWhenCleanFailsAfterReadTree() throws Exception {
		writeWorldFiles();
		write(worldDir.resolve("extra.txt"), "base only");
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		write(worldDir.resolve("level.dat"), "new world");
		Files.delete(worldDir.resolve("extra.txt"));
		write(worldDir.resolve("region/r.1.0.mca"), "later region");
		String laterHash = store.saveCheckpoint("Later").orElseThrow();
		write(worldDir.resolve("level.dat"), "unsaved change");
		write(worldDir.resolve("data/new.dat"), "untracked file");

		String output = runRestoreWithFakeGit("clean", 1);

		assertTrue(output.contains(
				"ERR GitException: Could not apply checkpoint \"Base\"; the world was returned to the previous checkpoint (unsaved changes were discarded)."),
				output);
		assertTrue(output.endsWith("\nCOUNT=2"), output);
		assertEquals("new world", read(worldDir.resolve("level.dat")));
		assertFalse(Files.exists(worldDir.resolve("extra.txt")));
		assertEquals("later region", read(worldDir.resolve("region/r.1.0.mca")));
		assertFalse(Files.exists(worldDir.resolve("data/new.dat")));
		assertEquals(laterHash, git("rev-parse", "refs/heads/main").strip());
		CheckpointStore after = new CheckpointStore(worldDir);
		assertEquals(List.of("Later", "Base"),
				after.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(List.of(new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true)), after.listTimelines());
	}

	@Test
	void restoreReportsRollbackFailureWhenSecondReadTreeAlsoFails() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		write(worldDir.resolve("level.dat"), "new world");
		assertTrue(store.saveCheckpoint("Later").isPresent());
		write(worldDir.resolve("level.dat"), "unsaved change");

		String output = runRestoreWithFakeGit("read-tree", 2);

		assertTrue(output.contains(
				"ERR GitException: Going back failed and the previous state could not be restored. "
						+ "Check the world folder before opening the game; the previous timeline was saved as \"Timeline 1\"."),
				output);
		// The fake exits before running the real read-tree, so this test proves the error report
		// and that rollback was attempted (COUNT=2), not that a failed rollback preserves files.
		assertTrue(output.endsWith("\nCOUNT=2"), output);
		CheckpointStore after = new CheckpointStore(worldDir);
		assertEquals(List.of("Timeline 1"),
				after.listTimelines().stream().filter(timeline -> !timeline.current()).map(Timeline::name).toList());
	}

	private String runDeleteWithFailingRevList(String target) throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "fake git shell is POSIX only");
		assumeTrue(Files.isExecutable(Path.of("/bin/bash")), "/bin/bash needed for fake git");
		String realGit = realGitExecutable();
		assumeFalse(realGit.isEmpty(), "git not found");
		assumeTrue(Files.isExecutable(Path.of(realGit)), "git is not executable: " + realGit);
		Path fakeDir = Files.createDirectories(root.resolve("fake-delete-bin-" + System.nanoTime()));
		Path fakeGit = fakeDir.resolve("git");
		Path countFile = root.resolve("fake-delete-count-" + System.nanoTime());
		String script = "#!/bin/bash\n"
				+ "args=(\"$@\")\n"
				+ "i=0\n"
				+ "while [ \"$i\" -lt \"${#args[@]}\" ]; do\n"
				+ "  if [ \"${args[$i]}\" = \"-c\" ]; then i=$((i+2)); else break; fi\n"
				+ "done\n"
				+ "cmd=\"${args[$i]:-}\"\n"
				+ "if [ \"$cmd\" = \"rev-list\" ]; then\n"
				+ "  n=0; if [ -f \"$FAKE_COUNT_FILE\" ]; then n=$(cat \"$FAKE_COUNT_FILE\"); fi\n"
				+ "  n=$((n+1)); echo \"$n\" > \"$FAKE_COUNT_FILE\"\n"
				+ "  echo \"fake rev-list failure $n\" >&2; exit 1\n"
				+ "fi\n"
				+ "exec \"" + realGit + "\" \"${args[@]}\"\n";
		Files.writeString(fakeGit, script, StandardCharsets.UTF_8);
		Files.setPosixFilePermissions(fakeGit, PosixFilePermissions.fromString("rwxr-xr-x"));
		String javaBinary = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Path outputFile = root.resolve("delete-output-" + System.nanoTime() + ".txt");
		ProcessBuilder builder = new ProcessBuilder(javaBinary, "-cp", System.getProperty("java.class.path"),
				DeleteRunner.class.getName(), worldDir.toString(), target);
		builder.redirectErrorStream(true);
		builder.redirectOutput(outputFile.toFile());
		String oldPath = builder.environment().getOrDefault("PATH", "");
		builder.environment().put("PATH", fakeDir + java.io.File.pathSeparator + oldPath);
		builder.environment().put("FAKE_COUNT_FILE", countFile.toString());
		Process child = builder.start();
		try {
			boolean finished = child.waitFor(60, java.util.concurrent.TimeUnit.SECONDS);
			String output = Files.exists(outputFile) ? Files.readString(outputFile, StandardCharsets.UTF_8) : "";
			assertTrue(finished, "delete runner timed out; output=" + output);
			assertEquals(0, child.exitValue(), "runner failed: " + output);
			String count = Files.exists(countFile) ? Files.readString(countFile, StandardCharsets.UTF_8).strip() : "0";
			return output.strip() + "\nREVLIST=" + count;
		} finally {
			if (child.isAlive()) {
				child.destroyForcibly();
				child.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
			}
		}
	}

	private String runRestoreWithFakeGit(String mode, int failTimes) throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "fake git shell is POSIX only");
		assumeTrue(Files.isExecutable(Path.of("/bin/bash")), "/bin/bash needed for fake git");
		String realGit = realGitExecutable();
		assumeFalse(realGit.isEmpty(), "git not found");
		assumeTrue(Files.isExecutable(Path.of(realGit)), "git is not executable: " + realGit);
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
				+ "  read-tree|clean)\n"
				+ "    if [ \"$cmd\" = \"${FAKE_MODE}\" ] && [ -n \"${FAKE_COUNT_FILE:-}\" ]; then\n"
				+ "      n=0; if [ -f \"$FAKE_COUNT_FILE\" ]; then n=$(cat \"$FAKE_COUNT_FILE\"); fi\n"
				+ "      n=$((n+1)); echo \"$n\" > \"$FAKE_COUNT_FILE\"\n"
				+ "      if [ \"$n\" -le \"${FAKE_FAIL_TIMES:-0}\" ]; then echo \"fake $cmd failure $n\" >&2; exit 1; fi\n"
				+ "    fi ;;\n"
				+ "esac\n"
				+ "exec \"" + realGit + "\" \"${args[@]}\"\n";
		Files.writeString(fakeGit, script, StandardCharsets.UTF_8);
		Files.setPosixFilePermissions(fakeGit, PosixFilePermissions.fromString("rwxr-xr-x"));
		String javaBinary = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Path outputFile = root.resolve("runner-output-" + mode + "-" + System.nanoTime() + ".txt");
		ProcessBuilder builder = new ProcessBuilder(javaBinary, "-cp", System.getProperty("java.class.path"),
				RestoreRunner.class.getName(), worldDir.toString(), "Base");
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
			assertTrue(finished, "restore runner timed out; output=" + output);
			int exit = child.exitValue();
			assertEquals(0, exit, "runner failed: " + output);
			String count = Files.exists(countFile) ? Files.readString(countFile, StandardCharsets.UTF_8).strip() : "0";
			return output + "\nCOUNT=" + count;
		} finally {
			if (child.isAlive()) {
				child.destroyForcibly();
				child.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
			}
		}
	}

	private List<List<String>> readGitLog(Path logFile) throws IOException {
		List<List<String>> commands = new ArrayList<>();
		if (!Files.exists(logFile)) {
			return commands;
		}
		for (String line : Files.readAllLines(logFile, StandardCharsets.UTF_8)) {
			if (line.isEmpty()) {
				continue;
			}
			List<String> args = new ArrayList<>(Arrays.asList(line.split("\t")));
			int i = 0;
			while (i + 1 < args.size() && args.get(i).equals("-c")) {
				i += 2;
			}
			commands.add(new ArrayList<>(args.subList(i, args.size())));
		}
		return commands;
	}

	private static List<List<String>> commandsNamed(List<List<String>> commands, String name) {
		return commands.stream().filter(args -> !args.isEmpty() && args.get(0).equals(name)).toList();
	}

	private String runWithLoggingGit(String mode, Path logFile, boolean failGc, String... modeArgs) throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "fake git shell is POSIX only");
		assumeTrue(Files.isExecutable(Path.of("/bin/bash")), "/bin/bash needed for fake git");
		String realGit = realGitExecutable();
		assumeFalse(realGit.isEmpty(), "git not found");
		assumeTrue(Files.isExecutable(Path.of(realGit)), "git is not executable: " + realGit);
		Path fakeDir = Files.createDirectories(root.resolve("fake-log-bin-" + System.nanoTime()));
		Path fakeGit = fakeDir.resolve("git");
		String script = "#!/bin/bash\n"
				+ "{\n"
				+ "  for a in \"$@\"; do printf '%s\\t' \"$a\"; done\n"
				+ "  printf '\\n'\n"
				+ "} >> \"$FAKE_GIT_LOG\"\n"
				+ "args=(\"$@\")\n"
				+ "i=0\n"
				+ "while [ \"$i\" -lt \"${#args[@]}\" ]; do\n"
				+ "  if [ \"${args[$i]}\" = \"-c\" ]; then i=$((i+2)); else break; fi\n"
				+ "done\n"
				+ "cmd=\"${args[$i]:-}\"\n"
				+ "if [ \"$cmd\" = \"gc\" ] && [ \"${FAKE_GIT_GC_FAIL:-0}\" = \"1\" ]; then\n"
				+ "  echo \"fake gc failure\" >&2\n"
				+ "  exit 1\n"
				+ "fi\n"
				+ "exec \"" + realGit + "\" \"$@\"\n";
		Files.writeString(fakeGit, script, StandardCharsets.UTF_8);
		Files.setPosixFilePermissions(fakeGit, PosixFilePermissions.fromString("rwxr-xr-x"));
		String javaBinary = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Path outputFile = root.resolve("gc-runner-output-" + System.nanoTime() + ".txt");
		List<String> command = new ArrayList<>();
		command.add(javaBinary);
		command.add("-cp");
		command.add(System.getProperty("java.class.path"));
		command.add(GcRunner.class.getName());
		command.add(mode);
		command.add(worldDir.toString());
		command.addAll(Arrays.asList(modeArgs));
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.redirectErrorStream(true);
		builder.redirectOutput(outputFile.toFile());
		String oldPath = builder.environment().getOrDefault("PATH", "");
		builder.environment().put("PATH", fakeDir + java.io.File.pathSeparator + oldPath);
		builder.environment().put("FAKE_GIT_LOG", logFile.toString());
		builder.environment().put("FAKE_GIT_GC_FAIL", failGc ? "1" : "0");
		Process child = builder.start();
		try {
			boolean finished = child.waitFor(60, java.util.concurrent.TimeUnit.SECONDS);
			String output = Files.exists(outputFile) ? Files.readString(outputFile, StandardCharsets.UTF_8) : "";
			assertTrue(finished, "gc runner timed out; output=" + output);
			assertEquals(0, child.exitValue(), "runner failed: " + output);
			return output;
		} finally {
			if (child.isAlive()) {
				child.destroyForcibly();
				child.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
			}
		}
	}

	private static void killChildPid(Path... childPidFiles) {
		for (Path childPidFile : childPidFiles) {
			try {
				if (Files.exists(childPidFile)) {
					long pid = Long.parseLong(Files.readString(childPidFile).strip());
					ProcessHandle.of(pid).ifPresent(ProcessHandle::destroyForcibly);
				}
			} catch (IOException | RuntimeException ignored) {
			}
		}
	}

	private String runWithHangingGit(String runnerMode, String hangOn, String lockMode, Path lockTarget,
			Path childPidFile, Path grandchildPidFile) throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "fake git shell is POSIX only");
		assumeTrue(Files.isExecutable(Path.of("/bin/bash")), "/bin/bash needed for fake git");
		String realGit = realGitExecutable();
		assumeFalse(realGit.isEmpty(), "git not found");
		assumeTrue(Files.isExecutable(Path.of(realGit)), "git is not executable: " + realGit);
		Path fakeDir = Files.createDirectories(root.resolve("fake-hang-bin-" + System.nanoTime()));
		Path fakeGit = fakeDir.resolve("git");
		String script = "#!/bin/bash\n"
				+ "{\n"
				+ "  for a in \"$@\"; do printf '%s\\t' \"$a\"; done\n"
				+ "  printf '\\n'\n"
				+ "} >> \"$FAKE_GIT_LOG\"\n"
				+ "args=(\"$@\")\n"
				+ "i=0\n"
				+ "while [ \"$i\" -lt \"${#args[@]}\" ]; do\n"
				+ "  if [ \"${args[$i]}\" = \"-c\" ]; then i=$((i+2)); else break; fi\n"
				+ "done\n"
				+ "cmd=\"${args[$i]:-}\"\n"
				+ "if [ \"$cmd\" = \"$FAKE_GIT_HANG_ON\" ]; then\n"
				+ "  mkdir -p .git\n"
				+ "  lock=\"${GIT_INDEX_FILE:-.git/index}.lock\"\n"
				+ "  mkdir -p \"$(dirname \"$lock\")\"\n"
				+ "  if [ \"$FAKE_GIT_LOCK_MODE\" = \"new\" ]; then\n"
				+ "    printf 'own lock\\n' > \"$lock\"\n"
				+ "  elif [ \"$FAKE_GIT_LOCK_MODE\" = \"symlink\" ]; then\n"
				+ "    ln -sf \"$FAKE_GIT_LOCK_TARGET\" \"$lock\"\n"
				+ "  fi\n"
				+ "  bash -c 'sleep 300 >/dev/null 2>&1 & echo $! > \"$FAKE_GIT_GRANDCHILD_PID\"; wait $!' >/dev/null 2>&1 &\n"
				+ "  echo $! > \"$FAKE_GIT_CHILD_PID\"\n"
				+ "  wait\n"
				+ "fi\n"
				+ "exec \"" + realGit + "\" \"$@\"\n";
		Files.writeString(fakeGit, script, StandardCharsets.UTF_8);
		Files.setPosixFilePermissions(fakeGit, PosixFilePermissions.fromString("rwxr-xr-x"));
		String javaBinary = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Path outputFile = root.resolve("timeout-runner-output-" + System.nanoTime() + ".txt");
		List<String> command = List.of(javaBinary, "-cp", System.getProperty("java.class.path"),
				TimeoutRunner.class.getName(), worldDir.toString(), runnerMode);
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.redirectErrorStream(true);
		builder.redirectOutput(outputFile.toFile());
		String oldPath = builder.environment().getOrDefault("PATH", "");
		builder.environment().put("PATH", fakeDir + java.io.File.pathSeparator + oldPath);
		builder.environment().put("FAKE_GIT_LOG", root.resolve("git-log-timeout.txt").toString());
		builder.environment().put("FAKE_GIT_HANG_ON", hangOn);
		builder.environment().put("FAKE_GIT_LOCK_MODE", lockMode);
		builder.environment().put("FAKE_GIT_LOCK_TARGET", lockTarget == null ? "" : lockTarget.toString());
		builder.environment().put("FAKE_GIT_CHILD_PID", childPidFile.toString());
		builder.environment().put("FAKE_GIT_GRANDCHILD_PID", grandchildPidFile.toString());
		builder.environment().put("REAL_GIT", realGit);
		Process child = builder.start();
		try {
			boolean finished = child.waitFor(30, java.util.concurrent.TimeUnit.SECONDS);
			String output = Files.exists(outputFile) ? Files.readString(outputFile, StandardCharsets.UTF_8) : "";
			assertTrue(finished, "timeout runner did not finish; output=" + output);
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

	public static final class GcRunner {
		public static void main(String[] args) {
			try {
				CheckpointStore store = new CheckpointStore(Path.of(args[1]));
				switch (args[0]) {
					case "save" -> System.out.println("HASH=" + store.saveCheckpoint("Base").orElse(""));
					case "save-twice" -> {
						System.out.println("FIRST=" + store.saveCheckpoint("Base").orElse(""));
						System.out.println("SECOND=" + store.saveCheckpoint("Again").orElse(""));
					}
					case "delete" -> System.out.println("REMOVED=" + store.deleteCheckpoint(args[2]));
					default -> throw new IllegalArgumentException("unknown mode: " + args[0]);
				}
				System.out.flush();
			} catch (Throwable t) {
				System.out.println("ERR " + t.getClass().getSimpleName() + ": "
						+ String.valueOf(t.getMessage()).replace('\n', ' '));
				System.out.flush();
				System.exit(1);
			}
		}
	}

	public static final class TimeoutRunner {
		public static void main(String[] args) {
			try {
				CheckpointStore store = new CheckpointStore(Path.of(args[0]), 2);
				switch (args[1]) {
					case "save" -> System.out.println("OK " + store.saveCheckpoint("Base").orElse(""));
					case "list" -> System.out.println("OK " + store.listCheckpoints().size());
					default -> throw new IllegalArgumentException("unknown mode: " + args[1]);
				}
				System.out.flush();
			} catch (Throwable t) {
				System.out.println("ERR " + t.getClass().getSimpleName() + ": "
						+ String.valueOf(t.getMessage()).replace('\n', ' '));
				System.out.flush();
				System.exit(1);
			}
		}
	}

	public static final class RestoreRunner {
		public static void main(String[] args) {
			try {
				RestoreResult result = new CheckpointStore(Path.of(args[0])).restoreCheckpoint(args[1]);
				System.out.println("OK " + result.target().message());
			} catch (Throwable t) {
				System.out.println("ERR " + t.getClass().getSimpleName() + ": "
						+ String.valueOf(t.getMessage()).replace('\n', ' '));
			}
			System.out.flush();
		}
	}

	public static final class DeleteRunner {
		public static void main(String[] args) {
			try {
				int removed = new CheckpointStore(Path.of(args[0])).deleteCheckpoint(args[1]);
				System.out.println("OK " + removed);
				System.out.flush();
			} catch (Throwable t) {
				System.out.println("ERR " + t.getClass().getSimpleName() + ": "
						+ String.valueOf(t.getMessage()).replace('\n', ' '));
				System.out.flush();
				System.exit(1);
			}
		}
	}

	public static final class Sha256InitRunner {
		public static void main(String[] args) {
			try {
				CheckpointStore store = new CheckpointStore(Path.of(args[0]));
				String hash = store.saveCheckpoint("Base").orElseThrow();
				List<Checkpoint> checkpoints = store.listCheckpoints();
				System.out.println("HASH=" + hash);
				System.out.println("COUNT=" + checkpoints.size());
				System.out.println("MESSAGE=" + checkpoints.get(0).message());
				System.out.flush();
			} catch (Throwable t) {
				System.out.println("ERR " + t.getClass().getSimpleName() + ": "
						+ String.valueOf(t.getMessage()).replace('\n', ' '));
				System.out.flush();
				System.exit(1);
			}
		}
	}

	public static final class InheritedEnvRunner {
		public static void main(String[] args) {
			try {
				System.out.println("CHILD_GIT_DIR=" + System.getenv("GIT_DIR"));
				System.out.println("CHILD_GIT_SENTINEL=" + System.getenv("FAKE_GIT_SENTINEL"));
				CheckpointStore store = new CheckpointStore(Path.of(args[0]));
				String hash = store.saveCheckpoint("Base").orElseThrow();
				System.out.println("HASH=" + hash);
				List<Checkpoint> checkpoints = store.listCheckpoints();
				System.out.println("COUNT=" + checkpoints.size());
				System.out.println("MESSAGE=" + checkpoints.get(0).message());
				System.out.flush();
			} catch (Throwable t) {
				System.out.println("ERR " + t.getClass().getSimpleName() + ": "
						+ String.valueOf(t.getMessage()).replace('\n', ' '));
				System.out.flush();
				System.exit(1);
			}
		}
	}

	@Test
	void saveCheckpointRunsAutoGcInForegroundAfterCommit() throws Exception {
		writeWorldFiles();
		Path logFile = root.resolve("git-log-save.txt");

		String output = runWithLoggingGit("save", logFile, false);

		assertTrue(output.lines().anyMatch(line -> line.matches("HASH=[0-9a-f]{40}")), output);
		String config = Files.readString(worldDir.resolve(".git").resolve("config"), StandardCharsets.UTF_8);
		assertTrue(config.contains("[maintenance]\n\tauto = false"), config);
		assertTrue(config.contains("[gc]\n\tautoDetach = false"), config);
		assertEquals("false", git("config", "--get", "maintenance.auto").strip());
		assertEquals("false", git("config", "--get", "gc.autoDetach").strip());
		List<List<String>> commands = readGitLog(logFile);
		List<List<String>> gc = commandsNamed(commands, "gc");
		assertEquals(1, gc.size());
		assertEquals(List.of("gc", "--auto", "--quiet"), gc.get(0));
		assertEquals("gc", commands.get(commands.size() - 1).get(0));
	}

	@Test
	void saveCheckpointWithoutChangesDoesNotRunGc() throws Exception {
		writeWorldFiles();
		Path logFile = root.resolve("git-log-save-nochange.txt");

		String output = runWithLoggingGit("save-twice", logFile, false);

		assertTrue(output.lines().anyMatch(line -> line.matches("FIRST=[0-9a-f]{40}")), output);
		assertTrue(output.lines().anyMatch(line -> line.equals("SECOND=")), output);
		assertEquals(1, commandsNamed(readGitLog(logFile), "gc").size());
		assertEquals(1, new CheckpointStore(worldDir).listCheckpoints().size());
	}

	@Test
	void deleteCheckpointRunsAutoGcAfterRefUpdateAndCleanup() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		String later = store.saveCheckpoint("Later").orElseThrow();
		store.saveScreenshot(later, pngBytes("later"));
		Path logFile = root.resolve("git-log-delete.txt");

		String output = runWithLoggingGit("delete", logFile, false, "Later");

		assertTrue(output.lines().anyMatch(line -> line.equals("REMOVED=1")), output);
		assertEquals(List.of("Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertFalse(Files.exists(screenshotFile(later)));
		List<List<String>> commands = readGitLog(logFile);
		List<List<String>> gc = commandsNamed(commands, "gc");
		assertEquals(1, gc.size());
		assertEquals(List.of("gc", "--auto", "--quiet"), gc.get(0));
		assertEquals("gc", commands.get(commands.size() - 1).get(0));
		assertTrue(commands.stream().anyMatch(args -> !args.isEmpty() && args.get(0).equals("update-ref")));
		assertTrue(commands.stream().anyMatch(args -> !args.isEmpty() && args.get(0).equals("rev-list")));
	}

	@Test
	void autoGcFailureDoesNotFailSave() throws Exception {
		writeWorldFiles();
		Path logFile = root.resolve("git-log-save-gc-fail.txt");

		String output = runWithLoggingGit("save", logFile, true);

		assertTrue(output.lines().anyMatch(line -> line.matches("HASH=[0-9a-f]{40}")), output);
		assertEquals(1, commandsNamed(readGitLog(logFile), "gc").size());
		assertEquals(1, new CheckpointStore(worldDir).listCheckpoints().size());
	}

	@Test
	void autoGcFailureDoesNotFailDelete() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		store.saveCheckpoint("Later").orElseThrow();
		Path logFile = root.resolve("git-log-delete-gc-fail.txt");

		String output = runWithLoggingGit("delete", logFile, true, "Later");

		assertTrue(output.lines().anyMatch(line -> line.equals("REMOVED=1")), output);
		assertEquals(1, commandsNamed(readGitLog(logFile), "gc").size());
		assertEquals(List.of("Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void timeoutKillsGitTreeAndRemovesIndexLockCreatedByTheTimedOutCommand() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path lock = privateIndexLock();
		Path childPid = root.resolve("timeout-child-new.pid");
		Path grandchildPid = root.resolve("timeout-grandchild-new.pid");
		try {
			String output = runWithHangingGit("save", "add", "new", null, childPid, grandchildPid);
			assertTrue(output.contains("ERR GitException: Git took too long to respond and was interrupted. "
					+ "Close the game; if a .git/checkpoint-meta/index.lock file is left in the world folder, delete it and try again."), output);
			assertFalse(Files.exists(lock, java.nio.file.LinkOption.NOFOLLOW_LINKS),
					"own index.lock should be removed after timeout");
			assertTrue(Files.exists(childPid) && Files.exists(grandchildPid), "fake git did not record its child pids");
			for (Path pidFile : List.of(childPid, grandchildPid)) {
				long pid = Long.parseLong(Files.readString(pidFile).strip());
				assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false),
						"git descendant process should be dead after timeout: " + pid);
			}
		} finally {
			killChildPid(childPid, grandchildPid);
		}
	}

	@Test
	void timeoutKeepsPreexistingIndexLock() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path lock = privateIndexLock();
		Files.createDirectories(lock.getParent());
		Files.writeString(lock, "preexisting lock\n", StandardCharsets.UTF_8);
		Path childPid = root.resolve("timeout-child-keep.pid");
		Path grandchildPid = root.resolve("timeout-grandchild-keep.pid");
		try {
			String output = runWithHangingGit("save", "add", "keep", null, childPid, grandchildPid);
			assertTrue(output.contains("ERR GitException: Git took too long to respond and was interrupted. "
					+ "Close the game; if a .git/checkpoint-meta/index.lock file is left in the world folder, delete it and try again."), output);
			assertEquals("preexisting lock\n", Files.readString(lock, StandardCharsets.UTF_8));
		} finally {
			killChildPid(childPid, grandchildPid);
		}
	}

	@Test
	void timeoutDoesNotDeleteSymlinkIndexLock() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path target = root.resolve("lock-target.txt");
		Files.writeString(target, "do not delete\n", StandardCharsets.UTF_8);
		Path lock = privateIndexLock();
		Path childPid = root.resolve("timeout-child-symlink.pid");
		Path grandchildPid = root.resolve("timeout-grandchild-symlink.pid");
		try {
			String output = runWithHangingGit("save", "add", "symlink", target, childPid, grandchildPid);
			assertTrue(output.contains("ERR GitException: Git took too long to respond and was interrupted. "
					+ "Close the game; if a .git/checkpoint-meta/index.lock file is left in the world folder, delete it and try again."), output);
			assertTrue(Files.isSymbolicLink(lock), "symlink index.lock should be left untouched");
			assertEquals("do not delete\n", Files.readString(target, StandardCharsets.UTF_8));
		} finally {
			killChildPid(childPid, grandchildPid);
			Files.deleteIfExists(lock);
		}
	}

	@Test
	void timeoutOnReadOnlyCommandKeepsIndexLock() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path lock = privateIndexLock();
		Path childPid = root.resolve("timeout-child-list.pid");
		Path grandchildPid = root.resolve("timeout-grandchild-list.pid");
		try {
			String output = runWithHangingGit("list", "log", "new", null, childPid, grandchildPid);
			assertTrue(output.contains("ERR GitException: Git took too long to respond and was interrupted. "
					+ "Close the game; if a .git/checkpoint-meta/index.lock file is left in the world folder, delete it and try again."), output);
			assertTrue(Files.isRegularFile(lock), "read-only command must not remove checkpoint-meta/index.lock");
			assertEquals("own lock\n", Files.readString(lock, StandardCharsets.UTF_8));
		} finally {
			killChildPid(childPid, grandchildPid);
		}
	}

	@Test
	void timeoutLeavesExternalGitIndexLockUntouched() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path externalLock = worldDir.resolve(".git").resolve("index.lock");
		Files.writeString(externalLock, "external lock\n", StandardCharsets.UTF_8);
		Path privateLock = privateIndexLock();
		Path childPid = root.resolve("timeout-child-external.pid");
		Path grandchildPid = root.resolve("timeout-grandchild-external.pid");
		try {
			String output = runWithHangingGit("save", "add", "new", null, childPid, grandchildPid);
			assertTrue(output.contains("ERR GitException: Git took too long to respond and was interrupted. "
					+ "Close the game; if a .git/checkpoint-meta/index.lock file is left in the world folder, delete it and try again."), output);
			assertFalse(Files.exists(privateLock, java.nio.file.LinkOption.NOFOLLOW_LINKS),
					"private index lock should be removed after timeout");
			assertEquals("external lock\n", Files.readString(externalLock, StandardCharsets.UTF_8));
		} finally {
			killChildPid(childPid, grandchildPid);
		}
	}

	@Test
	void saveAndRestoreUsePrivateIndexAndLeaveExternalGitFilesUntouched() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();
		Path privateIndex = privateIndexFile();
		Path legacyIndex = worldDir.resolve(".git").resolve("index");
		assertTrue(Files.isRegularFile(privateIndex), "mod should use its own index file");
		assertFalse(Files.exists(legacyIndex, java.nio.file.LinkOption.NOFOLLOW_LINKS),
				"new world should not create .git/index");
		write(worldDir.resolve("level.dat"), "later");
		store.saveCheckpoint("Later").orElseThrow();
		assertTrue(store.saveCheckpoint("No change").isEmpty());
		RestoreResult restored = store.restoreCheckpoint(base);
		assertEquals(base, restored.target().hash());
		assertEquals("world", read(worldDir.resolve("level.dat")));

		Files.writeString(legacyIndex, "external legacy index\n", StandardCharsets.UTF_8);
		Path externalLock = worldDir.resolve(".git").resolve("index.lock");
		Files.writeString(externalLock, "external lock\n", StandardCharsets.UTF_8);
		write(worldDir.resolve("level.dat"), "after restore");
		String third = store.saveCheckpoint("After restore").orElseThrow();
		assertEquals(40, third.length());
		RestoreResult back = store.restoreCheckpoint(base);
		assertEquals(base, back.target().hash());
		assertEquals("world", read(worldDir.resolve("level.dat")));
		assertEquals("external legacy index\n", read(legacyIndex));
		assertEquals("external lock\n", read(externalLock));
	}

	@Test
	void legacyWorldWithoutPrivateIndexRestoresAndSaves() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		String later = store.saveCheckpoint("Later").orElseThrow();
		Path metaDir = worldDir.resolve(".git").resolve("checkpoint-meta");
		Files.deleteIfExists(metaDir.resolve("index"));
		Files.delete(metaDir);
		Path legacyIndex = worldDir.resolve(".git").resolve("index");
		git("read-tree", later);
		byte[] legacyBytes = Files.readAllBytes(legacyIndex);
		assertFalse(Files.exists(privateIndexFile()));
		assertFalse(Files.exists(metaDir));

		RestoreResult sameHead = store.restoreCheckpoint(later);
		assertEquals(later, sameHead.target().hash());
		assertEquals("later", read(worldDir.resolve("level.dat")));
		assertTrue(Files.isRegularFile(privateIndexFile()));
		assertArrayEquals(legacyBytes, Files.readAllBytes(legacyIndex));

		RestoreResult older = store.restoreCheckpoint(base);
		assertEquals(base, older.target().hash());
		assertEquals("world", read(worldDir.resolve("level.dat")));
		assertArrayEquals(legacyBytes, Files.readAllBytes(legacyIndex));

		write(worldDir.resolve("level.dat"), "legacy save");
		assertTrue(store.saveCheckpoint("After legacy").isPresent());
		assertEquals("legacy save", read(worldDir.resolve("level.dat")));
		assertArrayEquals(legacyBytes, Files.readAllBytes(legacyIndex));
	}

	@Test
	void legacyWorldWithoutPrivateIndexSavesDirectly() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();
		Path metaDir = worldDir.resolve(".git").resolve("checkpoint-meta");
		Files.deleteIfExists(metaDir.resolve("index"));
		Files.delete(metaDir);
		Path legacyIndex = worldDir.resolve(".git").resolve("index");
		git("read-tree", base);
		byte[] legacyBytes = Files.readAllBytes(legacyIndex);
		assertFalse(Files.exists(privateIndexFile()));
		assertFalse(Files.exists(metaDir));

		write(worldDir.resolve("level.dat"), "saved from legacy");
		String hash = store.saveCheckpoint("From legacy").orElseThrow();

		assertEquals(40, hash.length());
		assertEquals("saved from legacy", git("show", "HEAD:level.dat").strip());
		assertEquals("From legacy", store.listCheckpoints().get(0).message());
		assertTrue(Files.isRegularFile(privateIndexFile()));
		assertArrayEquals(legacyBytes, Files.readAllBytes(legacyIndex));
	}

	@Test
	void inheritedGitEnvironmentIsSanitizedBeforeRunningGit() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "fake git shell is POSIX only");
		assumeTrue(Files.isExecutable(Path.of("/bin/bash")), "/bin/bash needed for fake git");
		String realGit = realGitExecutable();
		assumeFalse(realGit.isEmpty(), "git not found");
		assumeTrue(Files.isExecutable(Path.of(realGit)), "git is not executable: " + realGit);
		writeWorldFiles();
		Path fakeDir = Files.createDirectories(root.resolve("fake-env-bin-" + System.nanoTime()));
		Path fakeGit = fakeDir.resolve("git");
		Path envLog = root.resolve("fake-git-env-" + System.nanoTime() + ".log");
		String script = "#!/bin/bash\n"
				+ "{\n"
				+ "  args=(\"$@\")\n"
				+ "  i=0\n"
				+ "  while [ \"$i\" -lt \"${#args[@]}\" ]; do\n"
				+ "    if [ \"${args[$i]}\" = \"-c\" ]; then i=$((i+2)); else break; fi\n"
				+ "  done\n"
				+ "  echo \"CMD=${args[$i]:-}\"\n"
				+ "  env | LC_ALL=C sort\n"
				+ "} >> \"$FAKE_GIT_ENV_LOG\"\n"
				+ "exec \"" + realGit + "\" \"$@\"\n";
		Files.writeString(fakeGit, script, StandardCharsets.UTF_8);
		Files.setPosixFilePermissions(fakeGit, PosixFilePermissions.fromString("rwxr-xr-x"));
		String javaBinary = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Path outputFile = root.resolve("inherited-env-output-" + System.nanoTime() + ".txt");
		ProcessBuilder builder = new ProcessBuilder(javaBinary, "-cp", System.getProperty("java.class.path"),
				InheritedEnvRunner.class.getName(), worldDir.toString());
		builder.redirectErrorStream(true);
		builder.redirectOutput(outputFile.toFile());
		for (String name : new ArrayList<>(builder.environment().keySet())) {
			if (name.startsWith("GIT_")) {
				builder.environment().remove(name);
			}
		}
		List<String> inherited = List.of(
				"GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY",
				"GIT_ALTERNATE_OBJECT_DIRECTORIES", "GIT_COMMON_DIR", "GIT_NAMESPACE",
				"GIT_CEILING_DIRECTORIES", "GIT_CONFIG", "GIT_CONFIG_GLOBAL", "GIT_CONFIG_SYSTEM",
				"GIT_CONFIG_COUNT", "GIT_CONFIG_PARAMETERS", "GIT_CONFIG_NOSYSTEM", "GIT_TEMPLATE_DIR",
				"GIT_EXTERNAL_DIFF", "GIT_ATTR_SOURCE", "GIT_PAGER", "GIT_EDITOR",
				"GIT_CONFIG_KEY_0", "GIT_CONFIG_VALUE_0", "GIT_CONFIG_KEY_1", "GIT_CONFIG_VALUE_1");
		// The fixture list mirrors GIT_ENV_TO_CLEAR; a new name in production must enter here.
		java.lang.reflect.Field clearField = CheckpointStore.class.getDeclaredField("GIT_ENV_TO_CLEAR");
		clearField.setAccessible(true);
		@SuppressWarnings("unchecked")
		List<String> productionClearList = (List<String>) clearField.get(null);
		List<String> missingFromFixture = productionClearList.stream()
				.filter(name -> !inherited.contains(name)).toList();
		assertTrue(missingFromFixture.isEmpty(), "fixture missing GIT_ENV_TO_CLEAR names: " + missingFromFixture);
		String decoy = "decoy-inherited-";
		for (String name : inherited) {
			builder.environment().put(name, decoy + name);
		}
		String outsideListName = "GIT_SSH_COMMAND";
		String outsideListValue = "keep-outside-list";
		builder.environment().put(outsideListName, outsideListValue);
		String oldPath = builder.environment().getOrDefault("PATH", "");
		builder.environment().put("PATH", fakeDir + java.io.File.pathSeparator + oldPath);
		builder.environment().put("FAKE_GIT_ENV_LOG", envLog.toString());
		builder.environment().put("FAKE_GIT_SENTINEL", "keep-me");
		Process child = builder.start();
		try {
			boolean finished = child.waitFor(60, java.util.concurrent.TimeUnit.SECONDS);
			String output = Files.exists(outputFile) ? Files.readString(outputFile, StandardCharsets.UTF_8) : "";
			assertTrue(finished, "env runner timed out; output=" + output);
			assertEquals(0, child.exitValue(), "env runner failed: " + output);
			assertEquals("CHILD_GIT_DIR=" + decoy + "GIT_DIR", lineStartingWith(output, "CHILD_GIT_DIR="), output);
			assertEquals("CHILD_GIT_SENTINEL=keep-me", lineStartingWith(output, "CHILD_GIT_SENTINEL="), output);
			String hash = lineStartingWith(output, "HASH=").substring("HASH=".length()).strip();
			assertEquals(40, hash.length(), output);
			assertEquals("COUNT=1", lineStartingWith(output, "COUNT="), output);
			assertEquals("MESSAGE=Base", lineStartingWith(output, "MESSAGE="), output);
			assertTrue(Files.isRegularFile(envLog), "fake git log missing; output=" + output);

			List<String> commands = new ArrayList<>();
			List<List<String>> environments = new ArrayList<>();
			List<String> current = null;
			for (String line : Files.readAllLines(envLog, StandardCharsets.UTF_8)) {
				if (line.startsWith("CMD=")) {
					commands.add(line.substring("CMD=".length()));
					current = new ArrayList<>();
					environments.add(current);
				} else if (current != null) {
					current.add(line);
				}
			}
			assertTrue(commands.contains("init"), "init should run: " + commands);
			assertTrue(commands.contains("add"), "add should run: " + commands);
			assertTrue(commands.contains("diff"), "diff should run: " + commands);
			assertTrue(commands.contains("commit"), "commit should run: " + commands);
			assertTrue(commands.contains("rev-parse"), "rev-parse should run: " + commands);
			assertTrue(commands.contains("gc"), "gc should run: " + commands);
			Set<String> allowedGitVariables = Set.of(
					"GIT_INDEX_FILE", "GIT_CONFIG_GLOBAL", "GIT_CONFIG_NOSYSTEM", "GIT_ATTR_NOSYSTEM",
					"GIT_TERMINAL_PROMPT", "GIT_OPTIONAL_LOCKS", outsideListName);
			String privateIndex = privateIndexFile().toString();
			List<String> failures = new ArrayList<>();
			for (int i = 0; i < commands.size(); i++) {
				String command = commands.get(i);
				List<String> env = environments.get(i);
				Map<String, String> values = new HashMap<>();
				for (String line : env) {
					int eq = line.indexOf('=');
					if (eq > 0) {
						values.put(line.substring(0, eq), line.substring(eq + 1));
					}
				}
				if (!"keep-me".equals(values.get("FAKE_GIT_SENTINEL"))) {
					failures.add(command + ": sentinel missing from logged environment");
				}
				if (!outsideListValue.equals(values.get(outsideListName))) {
					failures.add(command + ": " + outsideListName + "=" + values.get(outsideListName)
							+ " expected " + outsideListValue);
				}
				for (String line : env) {
					if (line.contains(decoy)) {
						failures.add(command + ": inherited value leaked: " + line);
					}
					if (line.startsWith("GIT_")) {
						String name = line.substring(0, line.indexOf('='));
						if (!allowedGitVariables.contains(name)) {
							failures.add(command + ": unexpected variable " + name);
						}
					}
				}
				if (!"1".equals(values.get("GIT_CONFIG_NOSYSTEM"))) {
					failures.add(command + ": GIT_CONFIG_NOSYSTEM=" + values.get("GIT_CONFIG_NOSYSTEM"));
				}
				if (!"1".equals(values.get("GIT_ATTR_NOSYSTEM"))) {
					failures.add(command + ": GIT_ATTR_NOSYSTEM=" + values.get("GIT_ATTR_NOSYSTEM"));
				}
				if (!"0".equals(values.get("GIT_TERMINAL_PROMPT"))) {
					failures.add(command + ": GIT_TERMINAL_PROMPT=" + values.get("GIT_TERMINAL_PROMPT"));
				}
				if (!"0".equals(values.get("GIT_OPTIONAL_LOCKS"))) {
					failures.add(command + ": GIT_OPTIONAL_LOCKS=" + values.get("GIT_OPTIONAL_LOCKS"));
				}
				String globalConfig = values.get("GIT_CONFIG_GLOBAL");
				if (globalConfig == null || globalConfig.isBlank()) {
					failures.add(command + ": GIT_CONFIG_GLOBAL=" + globalConfig);
				} else {
					Path globalConfigName = Path.of(globalConfig).getFileName();
					String name = globalConfigName == null ? "" : globalConfigName.toString();
					if (!name.startsWith("checkpoint-empty-") || !name.endsWith(".cfg")) {
						failures.add(command + ": unexpected GIT_CONFIG_GLOBAL=" + globalConfig);
					}
				}
				if ("init".equals(command)) {
					if (values.containsKey("GIT_INDEX_FILE")) {
						failures.add("init: GIT_INDEX_FILE should not be set before .git exists: "
								+ values.get("GIT_INDEX_FILE"));
					}
				} else if (!privateIndex.equals(values.get("GIT_INDEX_FILE"))) {
					failures.add(command + ": GIT_INDEX_FILE=" + values.get("GIT_INDEX_FILE")
							+ " expected " + privateIndex);
				}
			}
			assertTrue(failures.isEmpty(), failures.toString());
		} finally {
			if (child.isAlive()) {
				child.destroyForcibly();
				child.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
			}
		}
	}

	@Test
	void defaultHashEnvCreatesAndUsesSha256Repo() throws Exception {
		writeWorldFiles();
		String javaBinary = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Path outputFile = root.resolve("sha256-output-" + System.nanoTime() + ".txt");
		ProcessBuilder builder = new ProcessBuilder(javaBinary, "-cp", System.getProperty("java.class.path"),
				Sha256InitRunner.class.getName(), worldDir.toString());
		builder.redirectErrorStream(true);
		builder.redirectOutput(outputFile.toFile());
		builder.environment().put("GIT_DEFAULT_HASH", "sha256");
		Process child = builder.start();
		try {
			boolean finished = child.waitFor(60, java.util.concurrent.TimeUnit.SECONDS);
			String output = Files.exists(outputFile) ? Files.readString(outputFile, StandardCharsets.UTF_8) : "";
			assertTrue(finished, "sha256 runner timed out; output=" + output);
			assertEquals(0, child.exitValue(), "sha256 runner failed: " + output);
			String hash = lineStartingWith(output, "HASH=").substring("HASH=".length()).strip();
			assertEquals(64, hash.length(), output);
			assertEquals("COUNT=1", lineStartingWith(output, "COUNT="), output);
			assertEquals("MESSAGE=Base", lineStartingWith(output, "MESSAGE="), output);
			assertEquals(EXPECTED_CANONICAL_CONFIG_SHA256,
					read(worldDir.resolve(".git").resolve("config")));
			assertEquals("sha256", gitAt(worldDir, "rev-parse", "--show-object-format").strip());
			assertEquals(List.of("Base"), new CheckpointStore(worldDir).listCheckpoints().stream()
					.map(Checkpoint::message).toList());
		} finally {
			if (child.isAlive()) {
				child.destroyForcibly();
				child.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
			}
		}
	}

	@Test
	void sha256WorldSupportsSaveListRestoreEditAndDelete() throws Exception {
		Path sha256World = createSha256World("sha256-world");
		CheckpointStore store = new CheckpointStore(sha256World);
		String base = store.saveCheckpoint("Base").orElseThrow();
		assertEquals(64, base.length());
		assertEquals(base, gitAt(sha256World, "rev-parse", "HEAD").strip());
		assertEquals("sha256", gitAt(sha256World, "rev-parse", "--show-object-format").strip());
		assertEquals(EXPECTED_CANONICAL_CONFIG_SHA256,
				read(sha256World.resolve(".git").resolve("config")));

		write(sha256World.resolve("level.dat"), "later");
		String later = store.saveCheckpoint("Later").orElseThrow();
		assertEquals(64, later.length());
		assertEquals(List.of("Later", "Base"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());

		RestoreResult restored = store.restoreCheckpoint(base);
		assertEquals(base, restored.target().hash());
		assertEquals("world", read(sha256World.resolve("level.dat")));
		assertEquals(List.of("Main", "Timeline 1"),
				store.listTimelines().stream().map(Timeline::name).toList());
		assertTrue(store.listCheckpoints("Timeline 1").stream().anyMatch(checkpoint ->
				checkpoint.hash().equals(later) && checkpoint.hash().length() == 64));

		byte[] photo = pngBytes("sha256");
		store.editCheckpointName(later, "Portal");
		store.editCheckpointScreenshot(later, photo);
		assertTrue(store.listCheckpoints("Timeline 1").stream().anyMatch(checkpoint ->
				checkpoint.hash().equals(later) && checkpoint.message().equals("Portal")));
		assertArrayEquals(photo, store.readScreenshot(later).orElseThrow());
		assertEquals(later + "\tPortal\n",
				read(sha256World.resolve(".git").resolve("checkpoint-meta").resolve("names")));

		write(sha256World.resolve("level.dat"), "third");
		String third = store.saveCheckpoint("Third").orElseThrow();
		assertEquals(64, third.length());
		assertEquals(1, store.deleteCheckpoint("Third"));
		assertEquals(List.of("Base"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals("third", read(sha256World.resolve("level.dat")));
	}

	@Test
	void tamperedSha256ConfigKeepsSha256ObjectFormatAndSanitizes() throws Exception {
		Path sha256World = createSha256World("sha256-tampered");
		CheckpointStore store = new CheckpointStore(sha256World);
		String base = store.saveCheckpoint("Base").orElseThrow();
		assertEquals(64, base.length());
		Path dotGit = sha256World.resolve(".git");
		Path sentinel = sha256World.resolve("filter-ran");
		String malicious = "\uFEFF" + read(dotGit.resolve("config"))
				+ "\n[filter \"x\"]\n\tclean = sh -c 'touch filter-ran; cat'\n\trequired = true\n";
		Files.writeString(dotGit.resolve("config"), malicious, StandardCharsets.UTF_8);
		write(sha256World.resolve(".gitattributes"), "* filter=x\n");
		write(sha256World.resolve("level.dat"), "changed");

		assertEquals(1, store.listCheckpoints().size());
		assertFalse(Files.exists(sentinel));
		String clean = read(dotGit.resolve("config"));
		assertEquals(EXPECTED_CANONICAL_CONFIG_SHA256, clean);
		assertFalse(clean.contains("filter"), clean);
		String next = store.saveCheckpoint("Later").orElseThrow();
		assertEquals(64, next.length());
		assertEquals("sha256", gitAt(sha256World, "rev-parse", "--show-object-format").strip());
	}

	@Test
	void sha256WorldWithMissingExtensionsConfigKeepsSha256FromRepository() throws Exception {
		Path sha256World = createSha256World("sha256-missing-extensions");
		CheckpointStore store = new CheckpointStore(sha256World);
		String base = store.saveCheckpoint("Base").orElseThrow();
		assertEquals(64, base.length());
		Path config = sha256World.resolve(".git").resolve("config");
		Files.writeString(config, "[core]\n\trepositoryformatversion = 1\n", StandardCharsets.UTF_8);

		assertEquals(List.of("Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(EXPECTED_CANONICAL_CONFIG_SHA256, read(config));
		write(sha256World.resolve("level.dat"), "second");
		String later = store.saveCheckpoint("Later").orElseThrow();
		assertEquals(64, later.length());
		assertEquals("sha256", gitAt(sha256World, "rev-parse", "--show-object-format").strip());
	}

	@Test
	void sha1WorldWithConfigClaimingSha256KeepsSha1FromRepository() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();
		assertEquals(40, base.length());
		Path config = worldDir.resolve(".git").resolve("config");
		Files.writeString(config, "[extensions]\n\tobjectformat = sha256\n" + read(config),
				StandardCharsets.UTF_8);

		assertEquals(List.of("Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(EXPECTED_CANONICAL_CONFIG_SHA1, read(config));
		write(worldDir.resolve("level.dat"), "second");
		String later = store.saveCheckpoint("Later").orElseThrow();
		assertEquals(40, later.length());
		assertEquals("sha1", gitAt(worldDir, "rev-parse", "--show-object-format").strip());
	}

	@Test
	void configObjectFormatParserFollowsGitSyntax() {
		String[][] cases = {
				{"canonical", "[extensions]\n\tobjectformat = sha256\n[core]\n\trepositoryformatversion = 1",
						"sha256"},
				{"bom", "\uFEFF[extensions]\n\tobjectformat = sha256\n[core]\n\trepositoryformatversion = 1",
						"sha256"},
				{"double-bom", "\uFEFF\uFEFF[extensions]\n\tobjectformat = sha256", null},
				{"quoted", "[extensions]\n\tobjectformat = \"sha256\"", "sha256"},
				{"hash-comment", "[extensions]\n\tobjectformat = sha256 # comentario", "sha256"},
				{"semicolon-comment", "[extensions]\n\tobjectformat = sha256 ; comentario", "sha256"},
				{"section-comment", "[extensions] # comentario\n\tobjectformat = sha256", "sha256"},
				{"section-key-same-line", "[extensions] objectformat = sha256", "sha256"},
				{"section-key-no-space", "[extensions]objectformat = sha256", "sha256"},
				{"continuation", "[extensions]\n\tobjectformat = sha\\\n256", "sha256"},
				{"trailing-continuation-eof", "[extensions]\n\tobjectformat = sha256\\", "sha256"},
				{"cr-only-lines", "[extensions]\robjectformat = sha256\r", "sha256"},
				{"escaped-quote-in-previous-subsection",
						"[user \"a\\\"b\"]\n[extensions]\n\tobjectformat = sha256", "sha256"},
				{"duplicate-last-sha256",
						"[extensions]\n\tobjectformat = sha1\n[extensions]\n\tobjectformat = sha256",
						"sha256"},
				{"duplicate-last-sha1",
						"[extensions]\n\tobjectformat = sha256\n[extensions]\n\tobjectformat = sha1",
						"sha1"},
				{"sha1", "[extensions]\n\tobjectformat = sha1", "sha1"},
				{"subsection", "[extensions \"sub\"]\n\tobjectformat = sha256", null},
				{"other-section", "[user]\n\tobjectformat = sha256", null},
				{"commented-section", "# [extensions]\nobjectformat = sha256", null},
				{"multiline-quoted-value",
						"[user]\n\tname = \"x\n[extensions]\nobjectformat = sha256\n\"", null},
				{"uppercase-value", "[extensions]\n\tobjectformat = SHA256", "SHA256"},
				{"escaped-backslash-in-value", "[extensions]\n\tobjectformat = sha\\256", null},
				{"escaped-backslash-in-quoted-value", "[extensions]\n\tobjectformat = \"sha\\256\"", null},
				{"cr-continuation-without-lf", "[extensions]\n\tobjectformat = sha256\\\r", null},
				{"cr-continuation-in-quotes", "[extensions]\n\tobjectformat = \"sha\\\r256\"", null},
				{"bad-escape-other-section",
						"[user]\n\tname = \"bad\\q\"\n[extensions]\n\tobjectformat = sha256", null},
				{"bad-escape-before",
						"[extensions]\n\tobjectformat = \"bad\\q\"\n[extensions]\n\tobjectformat = sha256",
						null},
				{"empty-key", "[extensions]\n= sha256\nobjectformat = sha256", null},
				{"backslash-newline-header",
						"[user \"a\\\nb\"]\n[extensions]\n\tobjectformat = sha256", null},
				{"cr-in-comment",
						"[extensions]\nobjectformat = sha1 # c\r[extensions]\robjectformat = sha256\r",
						"sha1"},
				{"cr-in-semicolon-comment",
						"[extensions];c\r[extensions]\robjectformat = sha256\r", null},
				{"raw-newline-in-quoted-value",
						"[user]\nname = \"x\ny\"\n[extensions]\nobjectformat = sha256", null},
				{"raw-cr-in-quoted-value",
						"[user]\nname = \"x\ry\"\n[extensions]\nobjectformat = sha256", "sha256"},
				{"subsection-unknown-escape",
						"[user \"a\\qb\"]\n[extensions]\nobjectformat = sha256", "sha256"},
				{"subsection-raw-cr",
						"[user \"a\rb\"]\n[extensions]\nobjectformat = sha256", "sha256"},
				{"subsection-backslash-cr",
						"[user \"a\\\rb\"]\n[extensions]\nobjectformat = sha256", "sha256"},
				{"invalid-key-digit",
						"[extensions]\n1key = x\nobjectformat = sha256", null},
				{"invalid-key-dash",
						"[extensions]\n- = x\nobjectformat = sha256", null},
				{"cr-inside-value",
						"[extensions]\nobjectformat = sha256\r6\n", "sha256\r6"},
				{"cr-before-comment",
						"[extensions]\nobjectformat = sha256\r# c\n", "sha256"},
				{"cr-before-semicolon",
						"[extensions]\nobjectformat = sha256\r; c\n", "sha256"},
				{"cr-before-space",
						"[extensions]\nobjectformat = sha256\r \n", "sha256"},
				{"quoted-cr-before-comment",
						"[extensions]\nobjectformat = \"sha256\"\r# c\n", "sha256"},
				{"cr-only-comment",
						"[extensions]\robjectformat = sha256\r# c\r", "sha256"},
				{"escape-backslash-outside",
						"[user]\nname = a\\\\b\n[extensions]\nobjectformat = sha256", "sha256"},
				{"escape-backspace-outside",
						"[user]\nname = a\\b\n[extensions]\nobjectformat = sha256", "sha256"},
				{"escape-newline-outside",
						"[user]\nname = a\\n\n[extensions]\nobjectformat = sha256", "sha256"},
				{"escape-quote-outside",
						"[extensions]\nobjectformat = sha1\\\"x\n[extensions]\nobjectformat = sha256",
						"sha256"},
				{"extra-bracket-after-header",
						"[user]]\n[extensions]\nobjectformat = sha256", null},
				{"double-bom-line",
						"\uFEFF\uFEFF\n[extensions]\nobjectformat = sha256", null},
				{"invalid-key-character",
						"[extensions]\nobject:format = x\nobjectformat = sha256", null},
				{"two-subsections",
						"[user \"a\" \"b\"]\n[extensions]\nobjectformat = sha256", null},
				{"trailing-space-header", "[extensions ]\n\tobjectformat = sha256", null},
				{"tab-header", "[extensions\t]\n\tobjectformat = sha256", null},
				{"newline-header", "[extensions\n]\n\tobjectformat = sha256", null},
				{"crlf", "[extensions]\r\n\tobjectformat = sha256\r\n", "sha256"},
				{"case-insensitive-name", "[Extensions]\n\tObjectFormat = sha256", "sha256"},
				{"spaces-around-equals", "[extensions]\n\tobjectformat   =   sha256   ", "sha256"},
		};
		List<String> failures = new ArrayList<>();
		for (String[] c : cases) {
			String actual = CheckpointStore.declaredObjectFormat(c[1]);
			if (!java.util.Objects.equals(c[2], actual)) {
				failures.add(c[0] + ": expected " + c[2] + " got " + actual);
			}
		}
		assertTrue(failures.isEmpty(), failures.toString());
	}

	@Test
	void repositoryObjectFormatEvidenceUsesEachSourceDeterministically() throws Exception {
		Path dotGit = evidenceSkeleton("evidence-main-sha1");
		write(dotGit.resolve("refs").resolve("heads").resolve("main"), "a".repeat(40) + "\n");
		assertEquals(Boolean.FALSE, CheckpointStore.objectFormatFromRepository(dotGit));
		write(dotGit.resolve("refs").resolve("heads").resolve("main"), "a".repeat(64) + "\n");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));

		dotGit = evidenceSkeleton("evidence-packed");
		write(dotGit.resolve("packed-refs"),
				"# pack-refs with: peeled fully-peeled sorted\n" + "b".repeat(64) + " refs/heads/main\n");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		dotGit = evidenceSkeleton("evidence-packed-sha1");
		write(dotGit.resolve("packed-refs"),
				"^" + "9".repeat(64) + "\n" + "b".repeat(40) + " refs/heads/main\n");
		assertEquals(Boolean.FALSE, CheckpointStore.objectFormatFromRepository(dotGit));

		dotGit = evidenceSkeleton("evidence-timeline");
		Path timelines = dotGit.resolve("refs").resolve("checkpoint").resolve("timelines");
		write(timelines.resolve("not-a-timeline"), "c".repeat(40) + "\n");
		assertNull(CheckpointStore.objectFormatFromRepository(dotGit));
		write(timelines.resolve("t1"), "c".repeat(64) + "\n");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		write(timelines.resolve("t2"), "f".repeat(40) + "\n");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		write(timelines.resolve("t1"), "c".repeat(40) + "\n");
		write(timelines.resolve("t2"), "f".repeat(64) + "\n");
		assertEquals(Boolean.FALSE, CheckpointStore.objectFormatFromRepository(dotGit));

		dotGit = evidenceSkeleton("evidence-loose-object");
		write(dotGit.resolve("objects").resolve("ab").resolve("c".repeat(62)), "");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		write(dotGit.resolve("objects").resolve("00").resolve("f".repeat(38)), "");
		assertEquals(Boolean.FALSE, CheckpointStore.objectFormatFromRepository(dotGit));

		dotGit = evidenceSkeleton("evidence-pack");
		write(dotGit.resolve("objects").resolve("pack").resolve("pack-" + "d".repeat(64) + ".pack"), "");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		write(dotGit.resolve("objects").resolve("pack").resolve("pack-" + "d".repeat(64) + ".idx"), "");
		write(dotGit.resolve("objects").resolve("pack").resolve("pack-" + "d".repeat(64) + ".rev"), "");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		dotGit = evidenceSkeleton("evidence-pack-temp");
		write(dotGit.resolve("objects").resolve("pack").resolve("pack-" + "d".repeat(40) + ".tmp"), "");
		assertNull(CheckpointStore.objectFormatFromRepository(dotGit));
		dotGit = evidenceSkeleton("evidence-pack-sha1");
		write(dotGit.resolve("objects").resolve("pack").resolve("pack-" + "d".repeat(40) + ".idx"), "");
		assertEquals(Boolean.FALSE, CheckpointStore.objectFormatFromRepository(dotGit));
		dotGit = evidenceSkeleton("evidence-pack-rev");
		write(dotGit.resolve("objects").resolve("pack").resolve("pack-" + "d".repeat(64) + ".rev"), "");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		dotGit = evidenceSkeleton("evidence-pack-conflict");
		write(dotGit.resolve("objects").resolve("pack").resolve("pack-" + "a".repeat(40) + ".pack"), "");
		write(dotGit.resolve("objects").resolve("pack").resolve("pack-" + "b".repeat(64) + ".idx"), "");
		assertEquals(Boolean.FALSE, CheckpointStore.objectFormatFromRepository(dotGit));
		dotGit = evidenceSkeleton("evidence-pack-beats-loose");
		write(dotGit.resolve("objects").resolve("pack").resolve("pack-" + "a".repeat(40) + ".pack"), "");
		write(dotGit.resolve("objects").resolve("ab").resolve("c".repeat(62)), "");
		assertEquals(Boolean.FALSE, CheckpointStore.objectFormatFromRepository(dotGit));

		dotGit = evidenceSkeleton("evidence-mixed-main-wins");
		write(dotGit.resolve("refs").resolve("heads").resolve("main"), "e".repeat(64) + "\n");
		write(dotGit.resolve("packed-refs"), "b".repeat(40) + " refs/heads/other\n");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		write(dotGit.resolve("refs").resolve("heads").resolve("main"), "e".repeat(40) + "\n");
		write(dotGit.resolve("objects").resolve("ab").resolve("c".repeat(62)), "");
		assertEquals(Boolean.FALSE, CheckpointStore.objectFormatFromRepository(dotGit));

		dotGit = evidenceSkeleton("evidence-bounds");
		write(dotGit.resolve("refs").resolve("heads").resolve("main"),
				"e".repeat(64) + " ".repeat(300));
		write(dotGit.resolve("packed-refs"), "b".repeat(64) + " ".repeat(70_000));
		assertNull(CheckpointStore.objectFormatFromRepository(dotGit));
		write(dotGit.resolve("refs").resolve("heads").resolve("main"), "e".repeat(40) + "\n");
		assertEquals(Boolean.FALSE, CheckpointStore.objectFormatFromRepository(dotGit));

		dotGit = evidenceSkeleton("evidence-scan-cap");
		Path capTimelines = dotGit.resolve("refs").resolve("checkpoint").resolve("timelines");
		write(capTimelines.resolve("t1"), "e".repeat(64) + "\n");
		for (int i = 2; i <= 4096; i++) {
			Files.createFile(capTimelines.resolve("t" + i));
		}
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		Files.createFile(capTimelines.resolve("t4097"));
		assertNull(CheckpointStore.objectFormatFromRepository(dotGit));
		write(dotGit.resolve("objects").resolve("ab").resolve("c".repeat(62)), "");
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));

		dotGit = evidenceSkeleton("evidence-loose-cap");
		Path looseDir = Files.createDirectories(dotGit.resolve("objects").resolve("ab"));
		for (int i = 0; i < 4096; i++) {
			Files.createFile(looseDir.resolve(String.format("%062x", i)));
		}
		assertEquals(Boolean.TRUE, CheckpointStore.objectFormatFromRepository(dotGit));
		Files.createFile(looseDir.resolve(String.format("%062x", 4096)));
		assertNull(CheckpointStore.objectFormatFromRepository(dotGit));

		dotGit = evidenceSkeleton("evidence-objects-root-cap");
		Path objectsRoot = dotGit.resolve("objects");
		for (int i = 0; i < 520; i++) {
			Files.createFile(objectsRoot.resolve("junk" + i));
		}
		assertNull(CheckpointStore.objectFormatFromRepository(dotGit));
	}

	@Test
	void sha256WorldWithPackedRefsKeepsFormatWhenConfigMissingExtensions() throws Exception {
		Path sha256World = createSha256World("sha256-packed-refs");
		CheckpointStore store = new CheckpointStore(sha256World);
		String base = store.saveCheckpoint("Base").orElseThrow();
		assertEquals(64, base.length());
		gitAt(sha256World, "pack-refs", "--all");
		assertFalse(Files.exists(sha256World.resolve(".git").resolve("refs").resolve("heads").resolve("main")));
		Path config = sha256World.resolve(".git").resolve("config");
		Files.writeString(config, "[core]\n\trepositoryformatversion = 1\n", StandardCharsets.UTF_8);

		assertEquals(List.of("Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(EXPECTED_CANONICAL_CONFIG_SHA256, read(config));
		write(sha256World.resolve("level.dat"), "second");
		assertEquals(64, store.saveCheckpoint("Later").orElseThrow().length());
	}

	@Test
	void sha256WorldWithMainRefRemovedKeepsFormatFromObjects() throws Exception {
		Path sha256World = createSha256World("sha256-no-main");
		CheckpointStore store = new CheckpointStore(sha256World);
		assertEquals(64, store.saveCheckpoint("Base").orElseThrow().length());
		Files.delete(sha256World.resolve(".git").resolve("refs").resolve("heads").resolve("main"));
		Path config = sha256World.resolve(".git").resolve("config");
		Files.writeString(config, "[core]\n\trepositoryformatversion = 1\n", StandardCharsets.UTF_8);

		assertTrue(store.listCheckpoints().isEmpty());
		assertEquals(EXPECTED_CANONICAL_CONFIG_SHA256, read(config));
	}

	@Test
	void oversizedConfigAndExcludeAreRewrittenCanonical() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.saveCheckpoint("Base").isPresent());
		Path config = worldDir.resolve(".git").resolve("config");
		Files.writeString(config, "x".repeat(70_000), StandardCharsets.UTF_8);

		assertEquals(List.of("Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(EXPECTED_CANONICAL_CONFIG_SHA1, read(config));

		Path exclude = worldDir.resolve(".git").resolve("info").resolve("exclude");
		Files.writeString(exclude, "x".repeat(70_000), StandardCharsets.UTF_8);
		write(worldDir.resolve("level.dat"), "second");
		assertTrue(store.saveCheckpoint("Later").isPresent());
		assertEquals("session.lock\n", read(exclude));

		Files.writeString(exclude, "*.tmp\n", StandardCharsets.UTF_8);
		write(worldDir.resolve("level.dat"), "third");
		assertTrue(store.saveCheckpoint("Third").isPresent());
		assertEquals("*.tmp\nsession.lock\n", read(exclude));
	}

	@Test
	void oversizedConfigInEmptySha256RepoFallsBackToSha1() throws Exception {
		Path sha256World = createSha256World("sha256-oversized-config");
		Path config = sha256World.resolve(".git").resolve("config");
		Files.writeString(config, "[extensions]\n\tobjectformat = sha256\n[core]\n"
				+ "\trepositoryformatversion = 1\n#" + "x".repeat(70_000) + "\n",
				StandardCharsets.UTF_8);
		CheckpointStore store = new CheckpointStore(sha256World);

		assertTrue(store.listCheckpoints().isEmpty());
		assertEquals(EXPECTED_CANONICAL_CONFIG_SHA1, read(config));
	}

	private Path evidenceSkeleton(String name) throws IOException {
		Path dotGit = Files.createDirectories(root.resolve(name).resolve(".git"));
		Files.createDirectories(dotGit.resolve("objects").resolve("info"));
		Files.createDirectories(dotGit.resolve("objects").resolve("pack"));
		Files.createDirectories(dotGit.resolve("refs").resolve("heads"));
		Files.createDirectories(dotGit.resolve("refs").resolve("checkpoint").resolve("timelines"));
		return dotGit;
	}

	@Test
	void sha1RepoKeepsSha1CanonicalConfigWithoutExtensions() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();
		assertEquals(40, base.length());
		String config = read(worldDir.resolve(".git").resolve("config"));
		assertEquals(EXPECTED_CANONICAL_CONFIG_SHA1, config);
		assertEquals("sha1", gitAt(worldDir, "rev-parse", "--show-object-format").strip());
	}

	@Test
	void indexFilePreparationOnlyCoversIndexCommands() {
		// Tabela espelha os comandos passados a run/runAllowFailure em CheckpointStore.
		List<String> prepared = List.of("add", "commit", "read-tree", "diff", "clean");
		List<String> notPrepared = List.of("log", "rev-parse", "gc", "update-ref", "init", "rev-list",
				"for-each-ref");
		List<String> wrong = new ArrayList<>();
		for (String command : prepared) {
			if (!CheckpointStore.commandUsesIndexFile(command)) {
				wrong.add("should use index: " + command);
			}
		}
		for (String command : notPrepared) {
			if (CheckpointStore.commandUsesIndexFile(command)) {
				wrong.add("should not use index: " + command);
			}
		}
		if (CheckpointStore.commandUsesIndexFile()) {
			wrong.add("empty args should not use index");
		}
		assertTrue(wrong.isEmpty(), wrong.toString());
	}

	@Test
	void privateIndexMetadataRejectsNonNormalFiles() throws Exception {
		List<String> failures = new ArrayList<>();

		Path indexDirWorld = root.resolve("case-index-dir").resolve("world");
		writeWorldFiles(indexDirWorld);
		CheckpointStore indexDirStore = new CheckpointStore(indexDirWorld);
		assertTrue(indexDirStore.saveCheckpoint("Base").isPresent());
		Path indexDirMeta = indexDirWorld.resolve(".git").resolve("checkpoint-meta");
		Files.createDirectories(indexDirMeta);
		Files.deleteIfExists(indexDirMeta.resolve("index"));
		Files.createDirectory(indexDirMeta.resolve("index"));
		expectRejected(indexDirStore, "index directory",
				"The file checkpoint-meta/index in the world's .git is not a normal file; the checkpoint mod does not touch it.",
				failures);

		Path lockDirWorld = root.resolve("case-lock-dir").resolve("world");
		writeWorldFiles(lockDirWorld);
		CheckpointStore lockDirStore = new CheckpointStore(lockDirWorld);
		assertTrue(lockDirStore.saveCheckpoint("Base").isPresent());
		Path lockDirMeta = lockDirWorld.resolve(".git").resolve("checkpoint-meta");
		Files.createDirectories(lockDirMeta);
		Path lockDirIndex = lockDirMeta.resolve("index");
		Files.deleteIfExists(lockDirIndex);
		Files.createDirectory(lockDirMeta.resolve("index.lock"));
		expectRejected(lockDirStore, "index.lock directory",
				"The file checkpoint-meta/index.lock in the world's .git is not a normal file; the checkpoint mod does not touch it.",
				failures);

		Path metaFileWorld = root.resolve("case-meta-file").resolve("world");
		writeWorldFiles(metaFileWorld);
		CheckpointStore metaFileStore = new CheckpointStore(metaFileWorld);
		assertTrue(metaFileStore.saveCheckpoint("Base").isPresent());
		Path metaFile = metaFileWorld.resolve(".git").resolve("checkpoint-meta");
		Files.createDirectories(metaFile);
		Files.deleteIfExists(metaFile.resolve("index"));
		Files.delete(metaFile);
		Files.writeString(metaFile, "not a directory\n", StandardCharsets.UTF_8);
		expectRejected(metaFileStore, "meta file",
				"The checkpoint timeline metadata folder is not a normal directory; the checkpoint mod does not touch it.",
				failures);

		assertTrue(failures.isEmpty(), failures.toString());
	}

	private static void expectRejected(CheckpointStore store, String caseName, String expectedMessage,
			List<String> failures) {
		try {
			store.listCheckpoints();
			failures.add(caseName + ": accepted");
		} catch (IllegalArgumentException e) {
			if (!expectedMessage.equals(e.getMessage())) {
				failures.add(caseName + ": unexpected message: " + e.getMessage());
			}
		}
	}

	@Test
	void indexLockOwnershipOnlyCoversIndexCommands() {
		List<String> owned = List.of("add", "commit", "read-tree");
		List<String> notOwned = List.of("log", "rev-parse", "diff", "clean", "gc", "update-ref", "init", "rev-list",
				"for-each-ref");
		List<String> wrong = new ArrayList<>();
		for (String command : owned) {
			if (!CheckpointStore.commandUsesIndexLock(command)) {
				wrong.add("should own: " + command);
			}
		}
		for (String command : notOwned) {
			if (CheckpointStore.commandUsesIndexLock(command)) {
				wrong.add("should not own: " + command);
			}
		}
		if (CheckpointStore.commandUsesIndexLock()) {
			wrong.add("empty args should not own");
		}
		assertTrue(wrong.isEmpty(), wrong.toString());
	}

	@Test
	void saveScreenshotStoresPngByCommitHashOutsideTheCommit() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] png = pngBytes("pixels");

		store.saveScreenshot(hash, png);

		assertArrayEquals(png, store.readScreenshot(hash).orElseThrow());
		CheckpointStore.ScreenshotBatch batch = store.readScreenshots(List.of(hash, "f".repeat(40)));
		assertEquals(1, batch.screenshots().size());
		assertTrue(batch.errors().isEmpty());
		assertArrayEquals(png, batch.screenshots().get(hash));
		Path saved = screenshotFile(hash);
		assertTrue(Files.isRegularFile(saved));
		assertFalse(lines(git("ls-tree", "-r", "--name-only", "HEAD")).stream().anyMatch(path -> path.contains("screenshot")));
		assertTrue(store.saveCheckpoint("No change").isEmpty());
		assertEquals(1, store.listCheckpoints().size());
	}

	@Test
	void readScreenshotReturnsEmptyWhenMissingOrNotVersionedAndRejectsInvalidHash() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		assertTrue(store.readScreenshot("0".repeat(40)).isEmpty());
		assertFalse(Files.exists(worldDir.resolve(".git")));
		writeWorldFiles();
		String hash = store.saveCheckpoint("Base").orElseThrow();
		assertTrue(store.readScreenshot(hash).isEmpty());
		assertThrows(IllegalArgumentException.class, () -> store.readScreenshot("../escape"));
	}

	@Test
	void readScreenshotsEnforcesReducedLimitAndValidatesIt() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] png = pngBytes("x");
		store.saveScreenshot(hash, png);

		assertThrows(IllegalArgumentException.class, () -> store.readScreenshots(List.of(hash), 0));
		assertThrows(IllegalArgumentException.class,
				() -> store.readScreenshots(List.of(hash), CheckpointStore.MAX_SCREENSHOT_BYTES + 1));
		CheckpointStore.ScreenshotBatch tooSmall = store.readScreenshots(List.of(hash), png.length - 1);
		assertTrue(tooSmall.screenshots().isEmpty());
		assertEquals("The checkpoint screenshot is too big.", tooSmall.errors().get(hash).getMessage());
		CheckpointStore.ScreenshotBatch exact = store.readScreenshots(List.of(hash), png.length);
		assertArrayEquals(png, exact.screenshots().get(hash));
	}

	@Test
	void saveScreenshotRejectsInvalidHashAndInvalidPng() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] png = pngBytes("x");

		for (String bad : List.of("", "../escape", "A".repeat(40), hash.substring(0, 7))) {
			assertThrows(IllegalArgumentException.class, () -> store.saveScreenshot(bad, png), bad);
			assertThrows(IllegalArgumentException.class, () -> store.readScreenshot(bad), bad);
		}
		assertThrows(IllegalArgumentException.class, () -> store.saveScreenshot(hash, null));
		IllegalArgumentException notPng = assertThrows(IllegalArgumentException.class,
				() -> store.saveScreenshot(hash, "not a png".getBytes(StandardCharsets.UTF_8)));
		assertTrue(notPng.getMessage().contains("PNG"));
		byte[] tooBig = new byte[CheckpointStore.MAX_SCREENSHOT_BYTES + 1];
		byte[] pngSignature = pngBytes("");
		System.arraycopy(pngSignature, 0, tooBig, 0, pngSignature.length);
		IllegalArgumentException big = assertThrows(IllegalArgumentException.class,
				() -> store.saveScreenshot(hash, tooBig));
		assertTrue(big.getMessage().contains("too big"));
	}

	@Test
	void pngValidationRequiresHeaderCrcDimensionsAndIend() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();

		byte[] valid = pngBytes("");
		assertPngRejected(store, hash, Arrays.copyOf(valid, 8), "PNG");
		byte[] badIhdr = valid.clone();
		badIhdr[12] = 'X';
		assertPngRejected(store, hash, badIhdr, "PNG");
		byte[] badCrc = valid.clone();
		badCrc[29] ^= 1;
		assertPngRejected(store, hash, badCrc, "PNG");
		assertPngRejected(store, hash, Arrays.copyOf(valid, valid.length - 12), "PNG");
		byte[] badIendLength = valid.clone();
		badIendLength[valid.length - 9] = 1;
		assertPngRejected(store, hash, badIendLength, "PNG");
		byte[] badIendType = valid.clone();
		badIendType[valid.length - 8] = 'X';
		assertPngRejected(store, hash, badIendType, "PNG");
		byte[] badIendCrc = valid.clone();
		badIendCrc[valid.length - 1] ^= 1;
		assertPngRejected(store, hash, badIendCrc, "PNG");
		byte[] badColorType = valid.clone();
		badColorType[25] = 1;
		fixIhdrCrc(badColorType);
		assertPngRejected(store, hash, badColorType, "PNG");
		byte[] badColorDepth = valid.clone();
		badColorDepth[25] = 3;
		badColorDepth[24] = 16;
		fixIhdrCrc(badColorDepth);
		assertPngRejected(store, hash, badColorDepth, "PNG");
		byte[] badDepth = valid.clone();
		badDepth[24] = 4;
		badDepth[25] = 2;
		fixIhdrCrc(badDepth);
		assertPngRejected(store, hash, badDepth, "PNG");
		byte[] badCompression = valid.clone();
		badCompression[26] = 1;
		fixIhdrCrc(badCompression);
		assertPngRejected(store, hash, badCompression, "PNG");
		byte[] badFilter = valid.clone();
		badFilter[27] = 1;
		fixIhdrCrc(badFilter);
		assertPngRejected(store, hash, badFilter, "PNG");
		byte[] badInterlace = valid.clone();
		badInterlace[28] = 2;
		fixIhdrCrc(badInterlace);
		assertPngRejected(store, hash, badInterlace, "PNG");
		assertPngRejected(store, hash, pngBytes(0, 10, new byte[0]), "PNG");
		assertPngRejected(store, hash, pngBytes(10, 0, new byte[0]), "PNG");
		assertPngRejected(store, hash, pngBytes(-1, 10, new byte[0]), "PNG");
		assertPngRejected(store, hash, pngBytes(20000, 20000, new byte[0]), "too big");
		assertPngRejected(store, hash, pngBytes(10000, 10000, new byte[0]), "too big");
		assertPngRejected(store, hash, pngBytes(16385, 1, new byte[0]), "too big");
		assertPngRejected(store, hash, pngBytes(16384, 1025, new byte[0]), "too big");
		assertTrue(store.readScreenshot(hash).isEmpty());
		byte[] grayscale1 = valid.clone();
		grayscale1[24] = 1;
		grayscale1[25] = 0;
		fixIhdrCrc(grayscale1);
		store.saveScreenshot(hash, grayscale1);
		assertArrayEquals(grayscale1, store.readScreenshot(hash).orElseThrow());
		store.saveScreenshot(hash, pngBytes(4096, 4096, new byte[0]));
		assertTrue(store.readScreenshot(hash).isPresent());
		store.saveScreenshot(hash, pngBytes(16384, 1024, new byte[0]));
		assertTrue(store.readScreenshot(hash).isPresent());
	}

	@Test
	void readScreenshotsIsolatesInvalidFilesInTheBatch() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String good = store.saveCheckpoint("Good").orElseThrow();
		store.saveScreenshot(good, pngBytes("good"));
		write(worldDir.resolve("level.dat"), "changed world");
		String bad = store.saveCheckpoint("Bad").orElseThrow();
		write(screenshotFile(bad), "not a png");

		CheckpointStore.ScreenshotBatch batch = store.readScreenshots(List.of(bad, good));

		assertEquals(1, batch.screenshots().size());
		assertEquals(1, batch.errors().size());
		assertTrue(batch.screenshots().containsKey(good));
		assertArrayEquals(pngBytes("good"), batch.screenshots().get(good));
		assertFalse(batch.screenshots().containsKey(bad));
		assertTrue(batch.errors().containsKey(bad));
		assertFalse(batch.errors().containsKey(good));
	}

	@Test
	void saveAndReadScreenshotRejectNonNormalOrInvalidStoredFiles() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		Path target = screenshotFile(hash);
		Files.createDirectories(target);
		IllegalArgumentException dir = assertThrows(IllegalArgumentException.class,
				() -> store.saveScreenshot(hash, pngBytes("x")));
		assertTrue(dir.getMessage().contains("screenshot"));
		IllegalArgumentException readDir = assertThrows(IllegalArgumentException.class,
				() -> store.readScreenshot(hash));
		assertTrue(readDir.getMessage().contains("screenshot"));
		Files.delete(target);
		Files.createDirectories(target.getParent());
		write(target, "not a png");
		IllegalArgumentException stored = assertThrows(IllegalArgumentException.class,
				() -> store.readScreenshot(hash));
		assertTrue(stored.getMessage().contains("PNG"));
		Files.delete(target);
		Path outside = root.resolve("outside.png");
		write(outside, "outside");
		Files.createSymbolicLink(target, outside);
		IllegalArgumentException symlinkRead = assertThrows(IllegalArgumentException.class,
				() -> store.readScreenshot(hash));
		assertTrue(symlinkRead.getMessage().contains("symlink"));
		IllegalArgumentException symlinkSave = assertThrows(IllegalArgumentException.class,
				() -> store.saveScreenshot(hash, pngBytes("x")));
		assertTrue(symlinkSave.getMessage().contains("symlink"));
		Files.delete(target);
		Path temp = target.resolveSibling(hash + ".png.tmp");
		Files.createSymbolicLink(temp, outside);
		IllegalArgumentException symlinkTemp = assertThrows(IllegalArgumentException.class,
				() -> store.saveScreenshot(hash, pngBytes("x")));
		assertTrue(symlinkTemp.getMessage().contains("symlink"));
		Files.delete(temp);
		byte[] tooBig = new byte[CheckpointStore.MAX_SCREENSHOT_BYTES + 1];
		byte[] pngSignature = pngBytes("");
		System.arraycopy(pngSignature, 0, tooBig, 0, pngSignature.length);
		Files.write(target, tooBig);
		IllegalArgumentException big = assertThrows(IllegalArgumentException.class,
				() -> store.readScreenshot(hash));
		assertTrue(big.getMessage().contains("too big"));
	}

	@Test
	void deleteCheckpointRemovesOnlyUnreachableScreenshots() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		write(worldDir.resolve("level.dat"), "third");
		String hashC = store.saveCheckpoint("C").orElseThrow();
		store.saveScreenshot(hashA, pngBytes("A"));
		store.saveScreenshot(hashB, pngBytes("B"));
		store.saveScreenshot(hashC, pngBytes("C"));
		Path dir = screenshotFile(hashA).getParent();
		Path orphan40 = dir.resolve("d".repeat(40) + ".png");
		Path orphan64 = dir.resolve("e".repeat(64) + ".png");
		Path notHash = dir.resolve("notes.png");
		Path notPng = dir.resolve("a".repeat(40) + ".txt");
		Path upper = dir.resolve("A".repeat(40) + ".png");
		Path directoryEntry = Files.createDirectory(dir.resolve("c".repeat(40) + ".png"));
		Files.write(orphan40, pngBytes("orphan"));
		Files.write(orphan64, pngBytes("orphan64"));
		write(notHash, "keep");
		write(notPng, "keep");
		write(upper, "keep");

		assertEquals(2, store.deleteCheckpoint("B"));

		assertTrue(Files.exists(screenshotFile(hashA)));
		assertFalse(Files.exists(screenshotFile(hashB)));
		assertFalse(Files.exists(screenshotFile(hashC)));
		assertFalse(Files.exists(orphan40));
		assertFalse(Files.exists(orphan64));
		assertTrue(Files.exists(notHash));
		assertTrue(Files.exists(notPng));
		assertTrue(Files.exists(upper));
		assertTrue(Files.isDirectory(directoryEntry));
	}

	@Test
	void deleteCheckpointRemovesScreenshotTempFilesEvenForReachableCommits() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.saveScreenshot(hashA, pngBytes("A"));
		store.saveScreenshot(hashB, pngBytes("B"));
		Path dir = screenshotFile(hashA).getParent();
		Path tempA = dir.resolve(hashA + ".png.tmp");
		Path tempB = dir.resolve(hashB + ".png.tmp");
		Path orphanTemp = dir.resolve("d".repeat(40) + ".png.tmp");
		Path notesTemp = dir.resolve("notes.png.tmp");
		Path upperTemp = dir.resolve("A".repeat(40) + ".png.tmp");
		Path directoryTemp = Files.createDirectory(dir.resolve("c".repeat(40) + ".png.tmp"));
		Files.write(tempA, pngBytes("tmpA"));
		Files.write(tempB, pngBytes("tmpB"));
		Files.write(orphanTemp, pngBytes("orphan"));
		write(notesTemp, "keep");
		write(upperTemp, "keep");

		assertEquals(1, store.deleteCheckpoint("B"));

		assertTrue(Files.exists(screenshotFile(hashA)));
		assertFalse(Files.exists(screenshotFile(hashB)));
		assertFalse(Files.exists(tempA));
		assertFalse(Files.exists(tempB));
		assertFalse(Files.exists(orphanTemp));
		assertTrue(Files.exists(notesTemp));
		assertTrue(Files.exists(upperTemp));
		assertTrue(Files.isDirectory(directoryTemp));
	}

	@Test
	void deleteCheckpointKeepsPngAndRemovesTempsWhenRevListFails() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.saveScreenshot(hashA, pngBytes("A"));
		store.saveScreenshot(hashB, pngBytes("B"));
		Path dir = screenshotFile(hashA).getParent();
		Path tempA = dir.resolve(hashA + ".png.tmp");
		Path tempB = dir.resolve(hashB + ".png.tmp");
		Path orphanPng = dir.resolve("d".repeat(40) + ".png");
		Path orphanTemp = dir.resolve("e".repeat(40) + ".png.tmp");
		Files.write(tempA, pngBytes("tmpA"));
		Files.write(tempB, pngBytes("tmpB"));
		Files.write(orphanPng, pngBytes("orphan"));
		Files.write(orphanTemp, pngBytes("orphanTmp"));

		String output = runDeleteWithFailingRevList("B");

		assertTrue(output.lines().anyMatch(line -> line.equals("OK 1")), output);
		assertTrue(output.endsWith("\nREVLIST=1"), output);
		assertTrue(output.contains("Could not list reachable checkpoints"), output);
		assertFalse(output.contains("Could not clean up checkpoint screenshots"), output);
		assertTrue(Files.exists(screenshotFile(hashA)));
		assertTrue(Files.exists(screenshotFile(hashB)));
		assertTrue(Files.exists(orphanPng));
		assertFalse(Files.exists(tempA));
		assertFalse(Files.exists(tempB));
		assertFalse(Files.exists(orphanTemp));
		assertEquals(List.of("A"),
				new CheckpointStore(worldDir).listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void deleteCheckpointSkipsRevListWhenOnlyTempsExist() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		Path dir = worldDir.resolve(".git").resolve("checkpoint-meta").resolve("screenshots");
		Files.createDirectories(dir);
		Path tempA = dir.resolve(hashA + ".png.tmp");
		Path tempB = dir.resolve(hashB + ".png.tmp");
		Files.write(tempA, pngBytes("tmpA"));
		Files.write(tempB, pngBytes("tmpB"));

		String output = runDeleteWithFailingRevList("B");

		assertTrue(output.lines().anyMatch(line -> line.equals("OK 1")), output);
		assertTrue(output.endsWith("\nREVLIST=0"), output);
		assertFalse(output.contains("Could not list reachable checkpoints"), output);
		assertFalse(output.contains("Could not clean up checkpoint screenshots"), output);
		assertFalse(Files.exists(tempA));
		assertFalse(Files.exists(tempB));
		assertEquals(List.of("A"),
				new CheckpointStore(worldDir).listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void deleteCheckpointKeepsScreenshotsReachableFromSideTimelines() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "main");
		String hashC = store.saveCheckpoint("C").orElseThrow();
		store.saveScreenshot(hashA, pngBytes("A"));
		store.saveScreenshot(hashB, pngBytes("B"));
		store.saveScreenshot(hashC, pngBytes("C"));

		assertEquals(1, store.deleteCheckpoint("C"));
		assertFalse(Files.exists(screenshotFile(hashC)));
		assertTrue(Files.exists(screenshotFile(hashA)));
		assertTrue(Files.exists(screenshotFile(hashB)));

		assertEquals(1, store.deleteCheckpoint("A"));
		assertTrue(store.listCheckpoints().isEmpty());
		assertTrue(Files.exists(screenshotFile(hashA)));
		assertTrue(Files.exists(screenshotFile(hashB)));
		assertEquals(2, store.listCheckpoints("Timeline 1").size());
	}

	@Test
	void deleteCheckpointIgnoresNonDirectoryScreenshotsPath() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("B").orElseThrow();
		Path dir = screenshotFile(hashA).getParent();
		Files.createDirectories(dir.getParent());
		write(dir, "not a dir");

		assertEquals(1, store.deleteCheckpoint("B"));
		assertEquals("not a dir", read(dir));
	}

	@Test
	void deleteCheckpointFailsClosedOnSymlinkInScreenshotsFolder() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		Path dir = screenshotFile(hashA).getParent();
		Files.createDirectories(dir);
		Path outside = root.resolve("outside.png");
		write(outside, "outside");
		Path link = dir.resolve(hashB + ".png");
		Files.createSymbolicLink(link, outside);

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> store.deleteCheckpoint("B"));
		assertTrue(error.getMessage().contains("symlink"), error.getMessage());
		assertEquals(hashB, git("rev-parse", "refs/heads/main").strip());
		assertEquals("2", git("rev-list", "--count", "refs/heads/main").strip());
		assertTrue(Files.isSymbolicLink(link));
		assertEquals("outside", read(outside));
	}

	@Test
	void invalidNamesAreRejectedBeforeCreatingRepo() {
		List<String> invalidNames = List.of("", "   ", "one\nline", "one\tline", "x".repeat(CheckpointStore.MAX_NAME_LENGTH + 1));
		for (String name : invalidNames) {
			CheckpointStore store = new CheckpointStore(worldDir);
			assertThrows(IllegalArgumentException.class, () -> store.saveCheckpoint(name), "name should fail: " + name);
			assertFalse(Files.exists(worldDir.resolve(".git")), "should not create .git for invalid name: " + name);
		}
	}

	@Test
	void editCheckpointNameShowsLabelInMainAndSideTimelinesWithoutRewritingHistory() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("Later").orElseThrow();
		store.restoreCheckpoint("Base");

		store.editCheckpointName(hashA, "  Portal do nether  ");

		Checkpoint mainTop = store.listCheckpoints().get(0);
		assertEquals(hashA, mainTop.hash());
		assertEquals("Portal do nether", mainTop.message());
		assertEquals(List.of("Later", "Portal do nether"),
				store.listCheckpoints("Timeline 1").stream().map(Checkpoint::message).toList());
		assertEquals("Base", git("log", "-1", "--format=%s", hashA).strip());
		assertEquals("Later", git("log", "-1", "--format=%s", hashB).strip());
		assertEquals(hashA, git("rev-parse", "refs/heads/main").strip());
		assertEquals(hashB, git("rev-parse", "refs/checkpoint/timelines/t1").strip());
		assertEquals(hashA, store.resolveCheckpoint("Portal do nether").hash());
		assertEquals("Portal do nether", store.resolveCheckpoint(hashA.substring(0, 7)).message());
		assertEquals(hashA + "\tPortal do nether\n", read(namesFile()));
	}

	@Test
	void editCheckpointNameAndScreenshotWorkForSideOnlyCheckpoint() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("Later").orElseThrow();
		store.restoreCheckpoint("Base");
		byte[] png = pngBytes("side");

		store.editCheckpointName(hashB, "Futuro");
		store.editCheckpointScreenshot(hashB, png);

		assertEquals(List.of("Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(List.of("Futuro", "Base"),
				store.listCheckpoints("Timeline 1").stream().map(Checkpoint::message).toList());
		assertEquals(hashB + "\tFuturo\n", read(namesFile()));
		assertArrayEquals(png, store.readScreenshot(hashB).orElseThrow());
		assertEquals("Later", git("log", "-1", "--format=%s", hashB).strip());
	}

	@Test
	void editCheckpointNameValidatesInputAndRejectsUnknownHashesWithoutWriting() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();

		List<String> invalidNames = List.of("", "   ", "one\nline", "one\tline",
				"x".repeat(CheckpointStore.MAX_NAME_LENGTH + 1), "bad\u00a7name", "bad\u202Ename");
		for (String bad : invalidNames) {
			assertThrows(IllegalArgumentException.class, () -> store.editCheckpointName(hash, bad),
					"name should fail: " + bad);
			assertFalse(Files.exists(namesFile()), "invalid name must not write metadata: " + bad);
			assertEquals("Base", store.listCheckpoints().get(0).message());
		}
		for (String bad : List.of("", "../escape", "A".repeat(40), hash.substring(0, 7))) {
			assertThrows(IllegalArgumentException.class, () -> store.editCheckpointName(bad, "Portal"), bad);
			assertFalse(Files.exists(namesFile()), "invalid hash must not write metadata: " + bad);
		}
		IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
				() -> store.editCheckpointName("f".repeat(40), "Ghost"));
		assertEquals("Could not find that checkpoint.", unknown.getMessage());
		assertFalse(Files.exists(namesFile()));
		assertEquals("Base", store.listCheckpoints().get(0).message());

		CheckpointStore unversioned = new CheckpointStore(Files.createDirectories(root.resolve("unversioned")));
		assertThrows(IllegalArgumentException.class,
				() -> unversioned.editCheckpointName("f".repeat(40), "Ghost"));
		assertFalse(Files.exists(root.resolve("unversioned").resolve(".git")));
	}

	@Test
	void editCheckpointNameMetadataCorruptionAndSymlinkAreRejectedFailClosed() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		store.editCheckpointName(hash, "Portal");
		Path file = namesFile();
		String original = Files.readString(file, StandardCharsets.UTF_8);

		for (String invalid : List.of(
				"garbage\n",
				hash + "\tPortal",
				"A".repeat(40) + "\tPortal\n",
				hash.substring(0, 7) + "\tPortal\n",
				hash + "\tA\n" + hash + "\tB\n",
				hash + "\t\n",
				hash + "\tbad\u00a7name\n",
				hash + "\tPortal\textra\n")) {
			Files.writeString(file, invalid, StandardCharsets.UTF_8);
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class, store::listCheckpoints,
					"metadata should fail: " + invalid.replace("\n", "\\n"));
			assertTrue(error.getMessage().contains("checkpoint name metadata"), error.getMessage());
			IllegalArgumentException saveError = assertThrows(IllegalArgumentException.class,
					() -> store.saveCheckpoint("Blocked"));
			assertTrue(saveError.getMessage().contains("checkpoint name metadata"), saveError.getMessage());
			IllegalArgumentException editError = assertThrows(IllegalArgumentException.class,
					() -> store.editCheckpointName(hash, "Ghost"));
			assertTrue(editError.getMessage().contains("checkpoint name metadata"), editError.getMessage());
			IllegalArgumentException photoError = assertThrows(IllegalArgumentException.class,
					() -> store.editCheckpointScreenshot(hash, pngBytes("x")));
			assertTrue(photoError.getMessage().contains("checkpoint name metadata"), photoError.getMessage());
			assertEquals(hash, git("rev-parse", "refs/heads/main").strip());
			assertEquals("world", read(worldDir.resolve("level.dat")));
			assertEquals(invalid, read(file));
		}

		Files.writeString(file, original, StandardCharsets.UTF_8);
		byte[] prefix = (hash + "\t").getBytes(StandardCharsets.UTF_8);
		byte[] badUtf8 = Arrays.copyOf(prefix, prefix.length + 2);
		badUtf8[prefix.length] = (byte) 0xFF;
		badUtf8[prefix.length + 1] = '\n';
		Files.write(file, badUtf8);
		IllegalArgumentException utf8 = assertThrows(IllegalArgumentException.class, store::listCheckpoints);
		assertTrue(utf8.getMessage().contains("checkpoint name metadata"), utf8.getMessage());
		Files.write(file, new byte[1_048_577]);
		IllegalArgumentException tooBig = assertThrows(IllegalArgumentException.class, store::listCheckpoints);
		assertTrue(tooBig.getMessage().contains("checkpoint name metadata file is too big"), tooBig.getMessage());
		Files.writeString(file, original, StandardCharsets.UTF_8);
		Path outside = root.resolve("outside-names");
		Files.writeString(outside, original, StandardCharsets.UTF_8);
		Files.delete(file);
		Files.createSymbolicLink(file, outside);
		IllegalArgumentException symlink = assertThrows(IllegalArgumentException.class, store::listCheckpoints);
		assertTrue(symlink.getMessage().contains("symlink"), symlink.getMessage());
		assertEquals(original, Files.readString(outside, StandardCharsets.UTF_8));
	}

	@Test
	void editRejectsCommitReachableOnlyThroughNonTimelineRef() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();
		String tree = git("rev-parse", "HEAD^{tree}").strip();
		String orphan = git("-c", "user.name=t", "-c", "user.email=t@t", "commit-tree", tree,
				"-p", base, "-m", "Orphan").strip();
		git("update-ref", "refs/tags/orphan", orphan);

		IllegalArgumentException nameError = assertThrows(IllegalArgumentException.class,
				() -> store.editCheckpointName(orphan, "Ghost"));
		assertEquals("Could not find that checkpoint.", nameError.getMessage());
		IllegalArgumentException photoError = assertThrows(IllegalArgumentException.class,
				() -> store.editCheckpointScreenshot(orphan, pngBytes("orphan")));
		assertEquals("Could not find that checkpoint.", photoError.getMessage());
		assertFalse(Files.exists(namesFile()));
		assertFalse(Files.exists(screenshotFile(orphan)));

		store.editCheckpointName(base, "Portal");
		assertEquals("Portal", store.listCheckpoints().get(0).message());
	}

	@Test
	void editCheckpointNameRejectsNameMetadataOverTheByteCapAndPreservesFile() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		Path metaDir = worldDir.resolve(".git").resolve("checkpoint-meta");
		Files.createDirectories(metaDir);
		int count = (1_048_576 - 20) / 43;
		StringBuilder content = new StringBuilder(count * 43);
		for (int i = 1; i <= count; i++) {
			content.append(String.format("%040x", i)).append("\tx\n");
		}
		int originalLength = content.length();
		assertTrue(originalLength < 1_048_576);
		assertTrue(originalLength + (hash + "\tPortal\n").length() > 1_048_576);
		Files.writeString(namesFile(), content.toString(), StandardCharsets.UTF_8);

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> store.editCheckpointName(hash, "Portal"));

		assertTrue(error.getMessage().contains("checkpoint name metadata file is too big"), error.getMessage());
		assertEquals(originalLength, Files.size(namesFile()));
		assertEquals("Base", store.listCheckpoints().get(0).message());
	}

	@Test
	void editCheckpointNameAcceptsNameMetadataAtExactByteCap() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		Path metaDir = worldDir.resolve(".git").resolve("checkpoint-meta");
		Files.createDirectories(metaDir);
		String addedLine = hash + "\tPortal\n";
		// 43 bytes por linha curta (hash 40 + TAB + nome 1 + \n); a última linha leva o
		// resto (1..43) para o arquivo original fechar exatamente no teto depois da linha nova.
		int target = 1_048_576 - addedLine.length();
		int fullLines = target / 43;
		int remainder = target - fullLines * 43;
		if (remainder < 43) {
			fullLines--;
			remainder += 43;
		}
		StringBuilder content = new StringBuilder(target);
		for (int i = 1; i <= fullLines; i++) {
			content.append(String.format("%040x", i)).append("\tx\n");
		}
		content.append(String.format("%040x", fullLines + 1)).append('\t')
				.append("y".repeat(remainder - 42)).append('\n');
		assertEquals(target, content.length());
		Files.writeString(namesFile(), content.toString(), StandardCharsets.UTF_8);

		store.editCheckpointName(hash, "Portal");

		assertEquals(1_048_576, Files.size(namesFile()));
		assertTrue(read(namesFile()).endsWith(addedLine));
		assertEquals("Portal", store.listCheckpoints().get(0).message());
		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointName(hash, "Outro nome comprido"));
		assertEquals(1_048_576, Files.size(namesFile()));
		assertTrue(read(namesFile()).endsWith(addedLine));
	}

	@Test
	void editCheckpointNameIgnoresPreexistingTempFileHardlink() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		Path metaDir = worldDir.resolve(".git").resolve("checkpoint-meta");
		Files.createDirectories(metaDir);
		Path outside = root.resolve("outside-name-temp");
		write(outside, "keep");
		Path plantedTemp = metaDir.resolve("names.tmp");
		Files.createLink(plantedTemp, outside);

		store.editCheckpointName(hash, "Portal");

		assertEquals("keep", read(outside));
		assertEquals(hash + "\tPortal\n", read(namesFile()));
	}

	@Test
	void editCheckpointScreenshotReplacesPngForExistingCheckpointWithoutChangingHistory() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] first = pngBytes("first");
		byte[] second = pngBytes("second");
		store.saveScreenshot(hash, first);
		store.editCheckpointName(hash, "Portal");

		store.editCheckpointScreenshot(hash, second);

		assertArrayEquals(second, store.readScreenshot(hash).orElseThrow());
		assertArrayEquals(second, Files.readAllBytes(screenshotFile(hash)));
		assertEquals("Portal", store.listCheckpoints().get(0).message());
		assertEquals(hash, git("rev-parse", "HEAD").strip());
		assertEquals("1", git("rev-list", "--count", "--all").strip());
	}

	@Test
	void editCheckpointScreenshotRejectsUnknownCheckpointAndInvalidPngWithoutTouchingExistingPhoto() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] original = pngBytes("original");
		store.saveScreenshot(hash, original);

		for (String bad : List.of("", "../escape", "A".repeat(40), hash.substring(0, 7))) {
			assertThrows(IllegalArgumentException.class, () -> store.editCheckpointScreenshot(bad, pngBytes("x")), bad);
		}
		IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
				() -> store.editCheckpointScreenshot("f".repeat(40), pngBytes("x")));
		assertEquals("Could not find that checkpoint.", unknown.getMessage());
		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointScreenshot(hash, null));
		assertThrows(IllegalArgumentException.class,
				() -> store.editCheckpointScreenshot(hash, "not a png".getBytes(StandardCharsets.UTF_8)));
		byte[] tooBig = new byte[CheckpointStore.MAX_SCREENSHOT_BYTES + 1];
		System.arraycopy(pngBytes(""), 0, tooBig, 0, pngBytes("").length);
		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointScreenshot(hash, tooBig));

		assertArrayEquals(original, store.readScreenshot(hash).orElseThrow());
		assertArrayEquals(original, Files.readAllBytes(screenshotFile(hash)));
	}

	@Test
	void invalidEditsPreserveExistingNameMetadataAndPhoto() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] originalPhoto = pngBytes("original");
		store.saveScreenshot(hash, originalPhoto);
		store.editCheckpointName(hash, "Portal");
		String originalNames = read(namesFile());

		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointName(hash, ""));
		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointName(hash, "bad\u00a7name"));
		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointName(hash, "x".repeat(201)));
		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointName("f".repeat(40), "Ghost"));
		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointName("../escape", "Ghost"));
		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointScreenshot(hash, new byte[] {1}));
		assertThrows(IllegalArgumentException.class, () -> store.editCheckpointScreenshot("f".repeat(40), pngBytes("x")));

		assertEquals(originalNames, read(namesFile()));
		assertEquals("Portal", store.listCheckpoints().get(0).message());
		assertArrayEquals(originalPhoto, store.readScreenshot(hash).orElseThrow());
	}

	@Test
	void deleteCheckpointRemovesNameMetadataFileWhenEmpty() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		store.editCheckpointName(hash, "Portal");
		assertTrue(Files.exists(namesFile()));

		assertEquals(1, store.deleteCheckpoint(hash));

		assertFalse(Files.exists(namesFile()));
		assertTrue(store.listCheckpoints().isEmpty());
	}

	@Test
	void deleteCheckpointRemovesOnlyUnreachableCheckpointNames() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hashA = store.saveCheckpoint("A").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		String hashB = store.saveCheckpoint("B").orElseThrow();
		store.restoreCheckpoint("A");
		write(worldDir.resolve("level.dat"), "third");
		String hashC = store.saveCheckpoint("C").orElseThrow();
		store.editCheckpointName(hashA, "Portal A");
		store.editCheckpointName(hashB, "Portal B");
		store.editCheckpointName(hashC, "Portal C");

		assertEquals(1, store.deleteCheckpoint(hashC));

		assertEquals(List.of("Portal A"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(List.of("Portal B", "Portal A"),
				store.listCheckpoints("Timeline 1").stream().map(Checkpoint::message).toList());
		assertFalse(read(namesFile()).contains(hashC));
		assertTrue(read(namesFile()).contains(hashA + "\tPortal A\n"));
		assertTrue(read(namesFile()).contains(hashB + "\tPortal B\n"));
	}

	@Test
	void saveCheckpointReusesConcurrentlyCreatedMetaDirectory() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();
		deleteCheckpointMeta(worldDir);
		write(worldDir.resolve("level.dat"), "later");
		List<Path> attempts = new ArrayList<>();
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			attempts.add(dir);
			Files.createDirectory(dir);
			throw new FileAlreadyExistsException(dir.toString());
		};
		String later;
		try {
			later = store.saveCheckpoint("Later").orElseThrow();
		} finally {
			CheckpointStore.createDirectory = original;
		}

		assertEquals(40, later.length());
		assertFalse(later.equals(base));
		assertEquals(List.of(worldDir.resolve(".git").resolve("checkpoint-meta")), attempts);
		assertEquals(List.of("Later", "Base"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void saveCheckpointRetriesWhenConcurrentlyCreatedMetaDirectoryDisappearsBeforeRevalidation() throws Exception {
		writeWorldFiles();
		Path meta = worldDir.resolve(".git").resolve("checkpoint-meta");
		List<Path> attempts = new ArrayList<>();
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			if (!dir.equals(meta)) {
				Files.createDirectory(dir);
				return;
			}
			attempts.add(dir);
			if (attempts.size() == 1) {
				Files.createDirectory(dir);
				Files.delete(dir);
				throw new FileAlreadyExistsException(dir.toString());
			}
			Files.createDirectory(dir);
		};
		String hash;
		try {
			hash = new CheckpointStore(worldDir).saveCheckpoint("Base").orElseThrow();
		} finally {
			CheckpointStore.createDirectory = original;
		}

		assertEquals(40, hash.length());
		assertEquals(List.of(meta, meta), attempts);
		assertTrue(Files.isDirectory(meta));
		assertEquals(List.of("Base"),
				new CheckpointStore(worldDir).listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void saveCheckpointStopsRetryingWhenConcurrentlyCreatedMetaDirectoryKeepsDisappearing() throws Exception {
		writeWorldFiles();
		Path meta = worldDir.resolve(".git").resolve("checkpoint-meta");
		List<Path> attempts = new ArrayList<>();
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			if (!dir.equals(meta)) {
				Files.createDirectory(dir);
				return;
			}
			attempts.add(dir);
			Files.createDirectory(dir);
			Files.delete(dir);
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> new CheckpointStore(worldDir).saveCheckpoint("Base"));
			assertEquals(META_NOT_NORMAL_MESSAGE, error.getMessage());
		} finally {
			CheckpointStore.createDirectory = original;
		}

		assertEquals(List.of(meta, meta, meta), attempts);
		assertFalse(Files.exists(meta));
	}

	@Test
	void saveScreenshotReusesConcurrentlyCreatedMetaAndScreenshotsDirectories() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		deleteCheckpointMeta(worldDir);
		byte[] png = pngBytes("race");
		List<Path> attempts = new ArrayList<>();
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			attempts.add(dir);
			Files.createDirectory(dir);
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			store.saveScreenshot(hash, png);
		} finally {
			CheckpointStore.createDirectory = original;
		}

		assertArrayEquals(png, store.readScreenshot(hash).orElseThrow());
		Path meta = worldDir.resolve(".git").resolve("checkpoint-meta");
		assertEquals(List.of(meta, meta.resolve("screenshots")), attempts);
	}

	@Test
	void restoreReusesConcurrentlyCreatedMetaDirectoryForTimelineMetadata() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		store.saveCheckpoint("Later").orElseThrow();
		deleteCheckpointMeta(worldDir);
		List<Path> attempts = new ArrayList<>();
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			attempts.add(dir);
			Files.createDirectory(dir);
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			store.restoreCheckpoint("Base");
		} finally {
			CheckpointStore.createDirectory = original;
		}

		Path meta = worldDir.resolve(".git").resolve("checkpoint-meta");
		assertEquals(List.of(meta), attempts);
		assertEquals("t1\tTimeline 1\n", read(meta.resolve("timelines")));
		assertEquals(List.of("Main", "Timeline 1"),
				store.listTimelines().stream().map(Timeline::name).toList());
	}

	@Test
	void editCheckpointNameReusesConcurrentlyCreatedMetaDirectoryForNameMetadata() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		deleteCheckpointMeta(worldDir);
		List<Path> attempts = new ArrayList<>();
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			attempts.add(dir);
			Files.createDirectory(dir);
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			store.editCheckpointName(hash, "Portal");
		} finally {
			CheckpointStore.createDirectory = original;
		}

		Path meta = worldDir.resolve(".git").resolve("checkpoint-meta");
		assertEquals(List.of(meta), attempts);
		assertEquals(hash + "\tPortal\n", read(meta.resolve("names")));
		assertEquals("Portal", store.listCheckpoints().get(0).message());
	}

	@Test
	void concurrentSymlinkCreationIsRejectedAtEveryCheckpointMetaDirectory() throws Exception {
		List<String> failures = new ArrayList<>();
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		try {
			Path saveWorld = root.resolve("race-symlink-save").resolve("world");
			writeWorldFiles(saveWorld);
			CheckpointStore saveStore = new CheckpointStore(saveWorld);
			saveStore.saveCheckpoint("Base").orElseThrow();
			deleteCheckpointMeta(saveWorld);
			write(saveWorld.resolve("level.dat"), "later");
			Path saveTarget = Files.createDirectories(root.resolve("outside-symlink-save"));
			CheckpointStore.createDirectory = symlinkRacingCreator(saveTarget);
			expectIllegalArgumentMessage(() -> saveStore.saveCheckpoint("Later"), META_NOT_NORMAL_MESSAGE,
					"save meta", failures);
			assertEmptyDirectory(saveTarget, "save meta", failures);
			CheckpointStore.createDirectory = original;

			Path restoreWorld = root.resolve("race-symlink-restore").resolve("world");
			writeWorldFiles(restoreWorld);
			CheckpointStore restoreStore = new CheckpointStore(restoreWorld);
			restoreStore.saveCheckpoint("Base").orElseThrow();
			write(restoreWorld.resolve("level.dat"), "later");
			restoreStore.saveCheckpoint("Later").orElseThrow();
			deleteCheckpointMeta(restoreWorld);
			Path restoreTarget = Files.createDirectories(root.resolve("outside-symlink-restore"));
			CheckpointStore.createDirectory = symlinkRacingCreator(restoreTarget);
			expectIllegalArgumentMessage(() -> restoreStore.restoreCheckpoint("Base"), META_NOT_NORMAL_MESSAGE,
					"restore meta", failures);
			assertEmptyDirectory(restoreTarget, "restore meta", failures);
			CheckpointStore.createDirectory = original;

			Path editWorld = root.resolve("race-symlink-edit").resolve("world");
			writeWorldFiles(editWorld);
			CheckpointStore editStore = new CheckpointStore(editWorld);
			String editHash = editStore.saveCheckpoint("Base").orElseThrow();
			deleteCheckpointMeta(editWorld);
			Path editTarget = Files.createDirectories(root.resolve("outside-symlink-edit"));
			CheckpointStore.createDirectory = symlinkRacingCreator(editTarget);
			expectIllegalArgumentMessage(() -> editStore.editCheckpointName(editHash, "Portal"),
					NAMES_NOT_NORMAL_MESSAGE, "edit meta", failures);
			assertEmptyDirectory(editTarget, "edit meta", failures);
			CheckpointStore.createDirectory = original;

			Path screenshotWorld = root.resolve("race-symlink-screenshot").resolve("world");
			writeWorldFiles(screenshotWorld);
			CheckpointStore screenshotStore = new CheckpointStore(screenshotWorld);
			String screenshotHash = screenshotStore.saveCheckpoint("Base").orElseThrow();
			Path screenshotTarget = Files.createDirectories(root.resolve("outside-symlink-screenshot"));
			CheckpointStore.createDirectory = symlinkRacingCreator(screenshotTarget);
			expectIllegalArgumentMessage(() -> screenshotStore.saveScreenshot(screenshotHash, pngBytes("x")),
					SCREENSHOTS_NOT_NORMAL_MESSAGE, "screenshots dir", failures);
			assertEmptyDirectory(screenshotTarget, "screenshots dir", failures);
		} finally {
			CheckpointStore.createDirectory = original;
		}
		assertTrue(failures.isEmpty(), failures.toString());
	}

	@Test
	void concurrentFileCreationIsRejectedForCheckpointMetaDirectory() throws Exception {
		writeWorldFiles();
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		deleteCheckpointMeta(worldDir);
		CheckpointStore.DirectoryCreator original = CheckpointStore.createDirectory;
		CheckpointStore.createDirectory = dir -> {
			Files.writeString(dir, "not a directory\n", StandardCharsets.UTF_8);
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> store.saveScreenshot(hash, pngBytes("x")));
			assertEquals(META_NOT_NORMAL_MESSAGE, error.getMessage());
		} finally {
			CheckpointStore.createDirectory = original;
		}
		Path meta = worldDir.resolve(".git").resolve("checkpoint-meta");
		assertTrue(Files.isRegularFile(meta));
		assertFalse(Files.exists(meta.resolve("screenshots")));
	}

	private static CheckpointStore.DirectoryCreator symlinkRacingCreator(Path target) {
		return dir -> {
			Files.createSymbolicLink(dir, target);
			throw new FileAlreadyExistsException(dir.toString());
		};
	}

	private static void deleteCheckpointMeta(Path world) throws IOException {
		Path meta = world.resolve(".git").resolve("checkpoint-meta");
		if (!Files.exists(meta)) {
			return;
		}
		try (var paths = Files.walk(meta)) {
			for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(path);
			}
		}
	}

	private static void expectIllegalArgumentMessage(ThrowingRunnable action, String expected, String caseName,
			List<String> failures) {
		try {
			action.run();
			failures.add(caseName + ": accepted");
		} catch (IllegalArgumentException e) {
			if (!expected.equals(e.getMessage())) {
				failures.add(caseName + ": unexpected message: " + e.getMessage());
			}
		} catch (Exception e) {
			failures.add(caseName + ": unexpected exception: " + e);
		}
	}

	private static void assertEmptyDirectory(Path directory, String caseName, List<String> failures) {
		try (var entries = Files.list(directory)) {
			if (entries.findAny().isPresent()) {
				failures.add(caseName + ": outside target was modified");
			}
		} catch (IOException e) {
			failures.add(caseName + ": could not inspect outside target: " + e);
		}
	}

	@FunctionalInterface
	private interface ThrowingRunnable {
		void run() throws Exception;
	}

	private Path namesFile() {
		return worldDir.resolve(".git").resolve("checkpoint-meta").resolve("names");
	}

	private Path privateIndexFile() {
		return worldDir.resolve(".git").resolve("checkpoint-meta").resolve("index");
	}

	private Path privateIndexLock() {
		return worldDir.resolve(".git").resolve("checkpoint-meta").resolve("index.lock");
	}

	private Path screenshotFile(String hash) {
		return worldDir.resolve(".git").resolve("checkpoint-meta").resolve("screenshots").resolve(hash + ".png");
	}

	private static void assertPngRejected(CheckpointStore store, String hash, byte[] png, String messagePart) {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> store.saveScreenshot(hash, png));
		assertTrue(error.getMessage().contains(messagePart), error.getMessage());
	}

	private static byte[] pngBytes(String payload) {
		return pngBytes(64, 36, payload.getBytes(StandardCharsets.UTF_8));
	}

	private static byte[] pngBytes(int width, int height, byte[] payload) {
		byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
		byte[] png = new byte[signature.length + 25 + payload.length + 12];
		System.arraycopy(signature, 0, png, 0, signature.length);
		writeInt(png, 8, 13);
		png[12] = 'I';
		png[13] = 'H';
		png[14] = 'D';
		png[15] = 'R';
		writeInt(png, 16, width);
		writeInt(png, 20, height);
		png[24] = 8;
		png[25] = 2;
		CRC32 crc = new CRC32();
		crc.update(png, 12, 17);
		writeInt(png, 29, (int) crc.getValue());
		System.arraycopy(payload, 0, png, 33, payload.length);
		int iend = 33 + payload.length;
		png[iend + 4] = 'I';
		png[iend + 5] = 'E';
		png[iend + 6] = 'N';
		png[iend + 7] = 'D';
		writeInt(png, iend + 8, 0xAE426082);
		return png;
	}

	private static void fixIhdrCrc(byte[] png) {
		CRC32 crc = new CRC32();
		crc.update(png, 12, 17);
		writeInt(png, 29, (int) crc.getValue());
	}

	private static void writeInt(byte[] data, int offset, int value) {
		data[offset] = (byte) (value >>> 24);
		data[offset + 1] = (byte) (value >>> 16);
		data[offset + 2] = (byte) (value >>> 8);
		data[offset + 3] = (byte) value;
	}

	private void writeWorldFiles() throws IOException {
		writeWorldFiles(worldDir);
	}

	private static void writeWorldFiles(Path dir) throws IOException {
		write(dir.resolve("level.dat"), "world");
		write(dir.resolve("region").resolve("r.0.0.mca"), "region");
		write(dir.resolve("session.lock"), "lock");
	}

	@Test
	void resolvePrefersFull64HexHashOverCheckpointNamedLikeHash() {
		String hashA = "a".repeat(64);
		String hashB = "b".repeat(64);
		Checkpoint target = new Checkpoint(hashA, "2026-12-31T12:00:00Z", "Base");
		Checkpoint namedLikeTarget = new Checkpoint(hashB, "2026-12-31T12:05:00Z", hashA);
		List<Checkpoint> checkpoints = List.of(namedLikeTarget, target);

		assertEquals(target, CheckpointStore.resolve(checkpoints, hashA));
		assertEquals(target,
				CheckpointStore.resolve(checkpoints, hashA.toUpperCase(java.util.Locale.ROOT)));
		assertEquals(namedLikeTarget, CheckpointStore.resolve(checkpoints, hashB));
		assertEquals(target, CheckpointStore.resolve(checkpoints, "a".repeat(12)));
	}

	private Path createSha256World(String name) throws Exception {
		Path dir = Files.createDirectories(root.resolve(name));
		writeWorldFiles(dir);
		gitAt(dir, "init", "-b", "main", "--object-format=sha256");
		assertEquals("sha256", gitAt(dir, "rev-parse", "--show-object-format").strip());
		write(dir.resolve(".git").resolve(CheckpointStore.MARKER_NAME), CheckpointStore.MARKER_CONTENT);
		return dir;
	}

	private static String gitAt(Path dir, String... args) throws Exception {
		List<String> command = new ArrayList<>();
		command.add("git");
		command.addAll(List.of(args));
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.directory(dir.toFile());
		builder.redirectErrorStream(true);
		for (String name : new ArrayList<>(builder.environment().keySet())) {
			if (name.startsWith("GIT_")) {
				builder.environment().remove(name);
			}
		}
		Process process = builder.start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		int exit = process.waitFor();
		assertEquals(0, exit, "git " + String.join(" ", args) + " failed: " + output);
		return output;
	}

	private static String lineStartingWith(String output, String prefix) {
		return output.lines().filter(line -> line.startsWith(prefix)).findFirst().orElse("");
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

	private static List<String> lines(String output) {
		return output.lines().toList();
	}
}
