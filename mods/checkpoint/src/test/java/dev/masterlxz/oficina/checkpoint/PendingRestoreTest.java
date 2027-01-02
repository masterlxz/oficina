package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class PendingRestoreTest {
	private static final String HASH = "0123456789abcdef0123456789abcdef01234567";
	private static final String HASH64 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

	@TempDir
	Path root;

	@Test
	void pendingFileLivesInServerConfigAndRoundTrips() throws Exception {
		Path serverDir = root.resolve("server");
		Path file = PendingRestore.path(serverDir);

		assertEquals(serverDir.resolve("config").resolve("checkpoint").resolve("pending-restore.txt"), file);
		PendingRestore.write(file, HASH);
		assertTrue(Files.isRegularFile(file));
		assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));
		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(file));
	}

	@Test
	void versionTwoRestoreAndSwitchRoundTripWithExactFormat() throws Exception {
		Path file = PendingRestore.path(root);

		PendingRestore.write(file, PendingRestore.restore(HASH));
		assertEquals("version=2\naction=restore\nhash=" + HASH + "\n",
				Files.readString(file, java.nio.charset.StandardCharsets.UTF_8));
		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(file));
		assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));

		PendingRestore.write(file, PendingRestore.switchTimeline("t12"));
		assertEquals("version=2\naction=switch\ntimeline=t12\n",
				Files.readString(file, java.nio.charset.StandardCharsets.UTF_8));
		assertEquals(Optional.of(PendingRestore.switchTimeline("t12")), PendingRestore.read(file));
		assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));
	}

	@Test
	void readAcceptsLegacyVersionOneAndBothVersionTwoActions() throws Exception {
		Path file = PendingRestore.path(root);
		Files.createDirectories(file.getParent());

		Files.writeString(file, "version=1\nhash=" + HASH + "\n");
		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(file));

		Files.writeString(file, "version=2\naction=restore\nhash=" + HASH + "\n");
		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(file));

		Files.writeString(file, "version=2\naction=switch\ntimeline=t1\n");
		assertEquals(Optional.of(PendingRestore.switchTimeline("t1")), PendingRestore.read(file));
	}

	@Test
	void writeRejectsInvalidSwitchTimelineIds() throws Exception {
		Path file = PendingRestore.path(root);
		List<String> invalid = java.util.Arrays.asList(
				null,
				"",
				"main",
				"Main",
				"t",
				"t0",
				"t01",
				"T1",
				"t-1",
				"t1\n",
				" t1",
				"t1234567890",
				"../t1");
		for (String id : invalid) {
			assertThrows(IllegalArgumentException.class,
					() -> PendingRestore.write(file, PendingRestore.switchTimeline(id)),
					"deveria recusar: " + id);
			assertFalse(Files.exists(file), "não deveria criar arquivo para timeline inválida: " + id);
		}
	}

	@Test
	void missingPendingFileReadsEmptyAndDeleteIsIdempotent() throws Exception {
		Path file = root.resolve("no-such-dir").resolve("pending-restore.txt");

		assertEquals(Optional.empty(), PendingRestore.read(file));
		PendingRestore.delete(file);
	}

	@Test
	void sha256HashRoundTripsVersionTwoAndLegacyVersionOne() throws Exception {
		Path file = PendingRestore.path(root);

		PendingRestore.write(file, PendingRestore.restore(HASH64));
		assertEquals("version=2\naction=restore\nhash=" + HASH64 + "\n",
				Files.readString(file, java.nio.charset.StandardCharsets.UTF_8));
		assertEquals(Optional.of(PendingRestore.restore(HASH64)), PendingRestore.read(file));
		assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));

		Files.writeString(file, "version=1\nhash=" + HASH64 + "\n");
		assertEquals(Optional.of(PendingRestore.restore(HASH64)), PendingRestore.read(file));
	}

	@Test
	void writeRejectsInvalidHashes() throws Exception {
		Path file = PendingRestore.path(root);
		List<String> invalid = List.of(
				"",
				"abc",
				"0123456789abcdef0123456789abcdef0123456",
				"0123456789abcdef0123456789abcdef012345678",
				"0".repeat(42),
				"0".repeat(48),
				"0".repeat(62),
				"0".repeat(63),
				"0".repeat(65),
				HASH64.toUpperCase(),
				"HASH".repeat(10),
				"g123456789abcdef0123456789abcdef01234567",
				"0123456789abcdef0123456789abcdef0123456\n");
		for (String hash : invalid) {
			assertThrows(IllegalArgumentException.class, () -> PendingRestore.write(file, hash), "deveria recusar: " + hash);
			assertFalse(Files.exists(file), "não deveria criar arquivo para hash inválido: " + hash);
		}
	}

	@Test
	void readRejectsCorruptOrInvalidContent() throws Exception {
		Path file = PendingRestore.path(root);
		List<String> invalidFiles = List.of(
				"",
				"lixo",
				"version=2\nhash=" + HASH + "\n",
				"version=1\nhash=abc\n",
				"version=1\nhash=" + HASH + "\nextra=1\n",
				"version=1\nhash=" + "0".repeat(41) + "\n",
				"version=1\nhash=" + "0".repeat(42) + "\n",
				"version=2\naction=restore\nhash=" + "0".repeat(63) + "\n",
				"version=1\nhash=" + HASH.toUpperCase() + "\n",
				"version=2\naction=restore\nhash=" + HASH.toUpperCase() + "\n",
				"version=2\naction=restore\ntimeline=t1\n",
				"version=2\naction=switch\nhash=" + HASH + "\n",
				"version=2\naction=switch\ntimeline=main\n",
				"version=2\naction=switch\ntimeline=../t1\n",
				"version=2\naction=delete\ntimeline=t1\n",
				"version=2\naction=restore\nhash=" + HASH + "\nextra=1\n",
				"version=2\naction=restore\nhash=" + HASH,
				"version=3\naction=restore\nhash=" + HASH + "\n",
				"version=2\naction=switch\ntimeline=t1\n\nextra\n");
		for (String content : invalidFiles) {
			Files.createDirectories(file.getParent());
			Files.writeString(file, content);
			assertThrows(IllegalArgumentException.class, () -> PendingRestore.read(file), "deveria recusar: " + content.replace("\n", "\\n"));
		}
	}

	@Test
	void writeRejectsSymlinkOrDirectoryTargetAndTemp() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "symlink test is POSIX only");
		Path symlinkTarget = PendingRestore.path(root.resolve("symlink-target"));
		Files.createDirectories(symlinkTarget.getParent());
		Path realTarget = root.resolve("real-target.txt");
		Files.writeString(realTarget, "keep");
		Files.createSymbolicLink(symlinkTarget, realTarget);
		assertEquals("The pending action file is not a normal file.",
				assertThrows(IllegalArgumentException.class,
						() -> PendingRestore.write(symlinkTarget, HASH)).getMessage());
		assertTrue(Files.isSymbolicLink(symlinkTarget));

		Path directoryTarget = PendingRestore.path(root.resolve("directory-target"));
		Files.createDirectories(directoryTarget);
		assertEquals("The pending action file is not a normal file.",
				assertThrows(IllegalArgumentException.class,
						() -> PendingRestore.write(directoryTarget, HASH)).getMessage());

		Path tempDir = PendingRestore.path(root.resolve("temp-dir"));
		Files.createDirectories(tempDir.getParent());
		Path temp = tempDir.resolveSibling(tempDir.getFileName() + ".tmp");
		Files.createDirectory(temp);
		assertEquals("The pending action temp file is not a normal file.",
				assertThrows(IllegalArgumentException.class,
						() -> PendingRestore.write(tempDir, HASH)).getMessage());
		assertFalse(Files.exists(tempDir));
	}

	@Test
	void writeAndReadRejectSymlinkedConfigDirectory() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "symlink test is POSIX only");
		Path realConfig = root.resolve("real-config");
		Files.createDirectories(realConfig.resolve("checkpoint"));
		Path serverDir = Files.createDirectories(root.resolve("server-symlink-config"));
		Files.createSymbolicLink(serverDir.resolve("config"), realConfig);
		Path file = PendingRestore.path(serverDir);
		String expected = "The pending action folder is not a normal directory.";

		assertEquals(expected, assertThrows(IllegalArgumentException.class,
				() -> PendingRestore.write(file, HASH)).getMessage());
		assertFalse(Files.exists(realConfig.resolve("checkpoint").resolve("pending-restore.txt")));

		Files.writeString(realConfig.resolve("checkpoint").resolve("pending-restore.txt"),
				"version=1\nhash=" + HASH + "\n");
		assertEquals(expected, assertThrows(IllegalArgumentException.class,
				() -> PendingRestore.read(file)).getMessage());
		assertEquals(expected, assertThrows(IllegalArgumentException.class,
				() -> PendingRestore.delete(file)).getMessage());
		assertTrue(Files.exists(realConfig.resolve("checkpoint").resolve("pending-restore.txt")));
	}

	@Test
	void writeAndReadRejectSymlinkedCheckpointDirectory() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "symlink test is POSIX only");
		Path serverDir = Files.createDirectories(root.resolve("server-symlink-checkpoint"));
		Path config = Files.createDirectories(serverDir.resolve("config"));
		Path realCheckpoint = Files.createDirectories(root.resolve("real-checkpoint"));
		Files.createSymbolicLink(config.resolve("checkpoint"), realCheckpoint);
		Path file = PendingRestore.path(serverDir);
		String expected = "The pending action folder is not a normal directory.";

		assertEquals(expected, assertThrows(IllegalArgumentException.class,
				() -> PendingRestore.write(file, HASH)).getMessage());
		assertFalse(Files.exists(realCheckpoint.resolve("pending-restore.txt")));

		Files.writeString(realCheckpoint.resolve("pending-restore.txt"),
				"version=1\nhash=" + HASH + "\n");
		assertEquals(expected, assertThrows(IllegalArgumentException.class,
				() -> PendingRestore.read(file)).getMessage());
		assertEquals(expected, assertThrows(IllegalArgumentException.class,
				() -> PendingRestore.delete(file)).getMessage());
		assertTrue(Files.exists(realCheckpoint.resolve("pending-restore.txt")));
	}

	@Test
	void writeRetriesWhenConcurrentlyCreatedConfigDirectoryDisappearsBeforeRevalidation() throws Exception {
		Path file = PendingRestore.path(root);
		Path config = root.resolve("config");
		Path checkpoint = config.resolve("checkpoint");
		List<Path> attempts = new ArrayList<>();
		PendingRestore.DirectoryCreator original = PendingRestore.createDirectory;
		PendingRestore.createDirectory = dir -> {
			if (!dir.equals(config)) {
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
		try {
			PendingRestore.write(file, HASH);
		} finally {
			PendingRestore.createDirectory = original;
		}

		assertEquals(List.of(config, config), attempts);
		assertTrue(Files.isDirectory(checkpoint));
		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(file));
		assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));
	}

	@Test
	void writeStopsRetryingWhenConcurrentlyCreatedConfigDirectoryKeepsDisappearing() throws Exception {
		Path file = PendingRestore.path(root);
		Path config = root.resolve("config");
		List<Path> attempts = new ArrayList<>();
		PendingRestore.DirectoryCreator original = PendingRestore.createDirectory;
		PendingRestore.createDirectory = dir -> {
			if (!dir.equals(config)) {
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
					() -> PendingRestore.write(file, HASH));
			assertEquals("The pending action folder is not a normal directory.", error.getMessage());
		} finally {
			PendingRestore.createDirectory = original;
		}

		assertEquals(List.of(config, config, config), attempts);
		assertFalse(Files.exists(config));
		assertFalse(Files.exists(file));
	}

	@Test
	void writeReusesDirectoryThatWinsOnLastAttempt() throws Exception {
		Path file = PendingRestore.path(root);
		Path config = root.resolve("config");
		Path checkpoint = config.resolve("checkpoint");
		List<Path> attempts = new ArrayList<>();
		PendingRestore.DirectoryCreator original = PendingRestore.createDirectory;
		PendingRestore.createDirectory = dir -> {
			if (!dir.equals(config)) {
				Files.createDirectory(dir);
				return;
			}
			attempts.add(dir);
			Files.createDirectory(dir);
			if (attempts.size() < 3) {
				Files.delete(dir);
			}
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			PendingRestore.write(file, HASH);
		} finally {
			PendingRestore.createDirectory = original;
		}

		assertEquals(List.of(config, config, config), attempts);
		assertTrue(Files.isDirectory(checkpoint));
		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(file));
		assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));
	}

	@Test
	void writeRejectsSymlinkWinnerThatAppearsOnLastAttempt() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "symlink test is POSIX only");
		Path file = PendingRestore.path(root);
		Path config = root.resolve("config");
		Path outside = Files.createDirectories(root.resolve("outside"));
		List<Path> attempts = new ArrayList<>();
		PendingRestore.DirectoryCreator original = PendingRestore.createDirectory;
		PendingRestore.createDirectory = dir -> {
			if (!dir.equals(config)) {
				Files.createDirectory(dir);
				return;
			}
			attempts.add(dir);
			if (attempts.size() < 3) {
				Files.createDirectory(dir);
				Files.delete(dir);
			} else {
				Files.createSymbolicLink(dir, outside);
			}
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> PendingRestore.write(file, HASH));
			assertEquals("The pending action folder is not a normal directory.", error.getMessage());
		} finally {
			PendingRestore.createDirectory = original;
		}

		assertEquals(List.of(config, config, config), attempts);
		assertTrue(Files.isSymbolicLink(config));
		assertFalse(Files.exists(file));
		assertFalse(Files.exists(outside.resolve("checkpoint")));
	}

	@Test
	void writeRejectsFileWinnerThatAppearsOnLastAttempt() throws Exception {
		Path file = PendingRestore.path(root);
		Path config = root.resolve("config");
		List<Path> attempts = new ArrayList<>();
		PendingRestore.DirectoryCreator original = PendingRestore.createDirectory;
		PendingRestore.createDirectory = dir -> {
			if (!dir.equals(config)) {
				Files.createDirectory(dir);
				return;
			}
			attempts.add(dir);
			if (attempts.size() < 3) {
				Files.createDirectory(dir);
				Files.delete(dir);
			} else {
				Files.writeString(dir, "not a directory");
			}
			throw new FileAlreadyExistsException(dir.toString());
		};
		try {
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
					() -> PendingRestore.write(file, HASH));
			assertEquals("The pending action folder is not a normal directory.", error.getMessage());
		} finally {
			PendingRestore.createDirectory = original;
		}

		assertEquals(List.of(config, config, config), attempts);
		assertTrue(Files.isRegularFile(config, LinkOption.NOFOLLOW_LINKS));
		assertEquals("not a directory", Files.readString(config));
		assertFalse(Files.exists(file));
	}

	@Test
	void writeAllowsSymlinkedServerDirectoryAndChecksOnlyConfigAndCheckpoint() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "symlink test is POSIX only");
		Path realServer = Files.createDirectories(root.resolve("real-server"));
		Path linkServer = root.resolve("link-server");
		Files.createSymbolicLink(linkServer, realServer);
		Path file = PendingRestore.path(linkServer);

		PendingRestore.write(file, PendingRestore.switchTimeline("t2"));

		assertEquals(Optional.of(PendingRestore.switchTimeline("t2")), PendingRestore.read(file));
		Path realFile = realServer.resolve("config").resolve("checkpoint").resolve("pending-restore.txt");
		assertTrue(Files.isRegularFile(realFile));
		assertFalse(Files.isSymbolicLink(realFile));
		PendingRestore.delete(file);
		assertFalse(Files.exists(realFile));
		assertEquals(Optional.empty(), PendingRestore.read(file));
	}

	@Test
	void writeReadAndDeleteAllowSymlinkAboveServerDirectory() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "symlink test is POSIX only");
		Path realParent = Files.createDirectories(root.resolve("real-parent"));
		Path linkParent = root.resolve("link-parent");
		Files.createSymbolicLink(linkParent, realParent);
		Path serverDir = Files.createDirectories(linkParent.resolve("server"));
		Path file = PendingRestore.path(serverDir);

		PendingRestore.write(file, PendingRestore.restore(HASH));

		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(file));
		Path realFile = realParent.resolve("server").resolve("config").resolve("checkpoint")
				.resolve("pending-restore.txt");
		assertTrue(Files.isRegularFile(realFile));
		PendingRestore.delete(file);
		assertFalse(Files.exists(realFile));
	}

	@Test
	void writeReadAndDeleteUseTheNormalizedTargetPath() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "symlink test is POSIX only");
		Path serverDir = Files.createDirectories(root.resolve("server-norm"));
		Path config = Files.createDirectories(serverDir.resolve("config"));
		Path outside = Files.createDirectories(root.resolve("outside"));
		Files.createSymbolicLink(config.resolve("link"), outside);
		Path expected = PendingRestore.path(serverDir);
		Path tricky = config.resolve("link").resolve("..").resolve("checkpoint")
				.resolve("pending-restore.txt");

		PendingRestore.write(tricky, PendingRestore.restore(HASH));

		assertTrue(Files.isRegularFile(expected));
		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(expected));
		assertFalse(Files.exists(root.resolve("checkpoint").resolve("pending-restore.txt")));
		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(tricky));
		PendingRestore.delete(tricky);
		assertFalse(Files.exists(expected));
		assertEquals(Optional.empty(), PendingRestore.read(expected));
	}

	@Test
	void writeReadAndDeleteRejectNonDirectoryParentComponent() throws Exception {
		Path serverDir = Files.createDirectories(root.resolve("server-file-config"));
		Path config = serverDir.resolve("config");
		Files.writeString(config, "not a directory");
		Path file = PendingRestore.path(serverDir);
		String expected = "The pending action folder is not a normal directory.";

		assertEquals(expected, assertThrows(IllegalArgumentException.class,
				() -> PendingRestore.write(file, HASH)).getMessage());
		assertEquals(expected, assertThrows(IllegalArgumentException.class,
				() -> PendingRestore.read(file)).getMessage());
		assertEquals(expected, assertThrows(IllegalArgumentException.class,
				() -> PendingRestore.delete(file)).getMessage());
		assertEquals("not a directory", Files.readString(config));
		assertTrue(Files.isRegularFile(config, LinkOption.NOFOLLOW_LINKS));
		assertFalse(Files.isSymbolicLink(config));
	}

	@Test
	void readRejectsSymlinkDirectoryAndOversizedFile() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "symlink test is POSIX only");
		Path symlinkDir = root.resolve("symlink-server");
		Path symlinkFile = PendingRestore.path(symlinkDir);
		Files.createDirectories(symlinkFile.getParent());
		Path target = root.resolve("real-pending.txt");
		Files.writeString(target, "version=1\nhash=" + HASH + "\n");
		Files.createSymbolicLink(symlinkFile, target);
		assertEquals("The pending action file is not a normal file.",
				assertThrows(IllegalArgumentException.class,
						() -> PendingRestore.read(symlinkFile)).getMessage());

		Path directoryFile = PendingRestore.path(root.resolve("dir-server"));
		Files.createDirectories(directoryFile);
		assertEquals("The pending action file is not a normal file.",
				assertThrows(IllegalArgumentException.class,
						() -> PendingRestore.read(directoryFile)).getMessage());

		Path bigFile = PendingRestore.path(root.resolve("big-server"));
		Files.createDirectories(bigFile.getParent());
		Files.writeString(bigFile, "x".repeat(257));
		assertEquals("The pending action file is too big.",
				assertThrows(IllegalArgumentException.class,
						() -> PendingRestore.read(bigFile)).getMessage());
	}

	@Test
	void deleteRejectsSymlinkAndDirectory() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "symlink test is POSIX only");
		Path symlinkDir = root.resolve("delete-symlink");
		Path symlinkFile = PendingRestore.path(symlinkDir);
		Files.createDirectories(symlinkFile.getParent());
		Path real = root.resolve("real-delete-target.txt");
		Files.writeString(real, "keep");
		Files.createSymbolicLink(symlinkFile, real);
		assertEquals("The pending action file is not a normal file.",
				assertThrows(IllegalArgumentException.class,
						() -> PendingRestore.delete(symlinkFile)).getMessage());
		assertTrue(Files.exists(real));
		assertTrue(Files.isSymbolicLink(symlinkFile));

		Path directory = PendingRestore.path(root.resolve("delete-dir"));
		Files.createDirectories(directory);
		assertEquals("The pending action file is not a normal file.",
				assertThrows(IllegalArgumentException.class,
						() -> PendingRestore.delete(directory)).getMessage());
		assertTrue(Files.isDirectory(directory));
	}

	@Test
	void readPropagatesPermissionErrorInsteadOfReturningEmpty() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "chmod test is POSIX only");
		Path file = PendingRestore.path(root);
		PendingRestore.write(file, HASH);
		var original = Files.getPosixFilePermissions(file);
		try {
			Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
			assumeFalse(Files.isReadable(file), "root ignores file permissions");
			assertThrows(IOException.class, () -> PendingRestore.read(file));
		} finally {
			if (Files.exists(file)) {
				Files.setPosixFilePermissions(file, original);
			}
		}
	}

	@Test
	void writeOverwritesExistingRegularPendingFile() throws Exception {
		Path file = PendingRestore.path(root);
		PendingRestore.write(file, HASH);
		String otherHash = "f".repeat(40);

		PendingRestore.write(file, otherHash);
		assertEquals(Optional.of(PendingRestore.restore(otherHash)), PendingRestore.read(file));

		PendingRestore.write(file, PendingRestore.switchTimeline("t3"));
		assertEquals(Optional.of(PendingRestore.switchTimeline("t3")), PendingRestore.read(file));
		assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));
	}

	@Test
	void writeFallsBackToNonAtomicReplaceWhenAtomicMoveIsUnsupported() throws Exception {
		Path file = PendingRestore.path(root);
		Files.createDirectories(file.getParent());
		Files.writeString(file, "old");
		List<Set<CopyOption>> attempts = new ArrayList<>();
		PendingRestore.MoveOperation original = PendingRestore.writeMove;
		PendingRestore.writeMove = (source, destination, options) -> {
			attempts.add(Set.copyOf(List.of(options)));
			if (List.of(options).contains(StandardCopyOption.ATOMIC_MOVE)) {
				throw new AtomicMoveNotSupportedException(source.toString(), destination.toString(),
						"atomic move unsupported");
			}
			Files.move(source, destination, options);
		};
		try {
			PendingRestore.write(file, HASH);
		} finally {
			PendingRestore.writeMove = original;
		}

		assertEquals(2, attempts.size());
		assertEquals(Set.of(StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING),
				attempts.get(0));
		assertEquals(Set.of(StandardCopyOption.REPLACE_EXISTING), attempts.get(1));
		assertEquals("version=2\naction=restore\nhash=" + HASH + "\n", Files.readString(file));
		assertEquals(Optional.of(PendingRestore.restore(HASH)), PendingRestore.read(file));
		assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));
	}

	@Test
	void moveIntoPlaceFallsBackToNonAtomicReplaceWhenAtomicMoveIsUnsupported() throws Exception {
		Path directory = Files.createDirectories(root.resolve("fallback"));
		Path target = directory.resolve("pending-restore.txt");
		Path temp = directory.resolve("pending-restore.txt.tmp");
		Files.writeString(temp, "content");
		Files.writeString(target, "old");
		List<Set<CopyOption>> attempts = new ArrayList<>();

		PendingRestore.moveIntoPlace(temp, target, (source, destination, options) -> {
			attempts.add(Set.copyOf(List.of(options)));
			if (List.of(options).contains(StandardCopyOption.ATOMIC_MOVE)) {
				throw new AtomicMoveNotSupportedException(source.toString(), destination.toString(),
						"atomic move unsupported");
			}
			Files.move(source, destination, options);
		});

		assertEquals(2, attempts.size());
		assertEquals(Set.of(StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING),
				attempts.get(0));
		assertEquals(Set.of(StandardCopyOption.REPLACE_EXISTING), attempts.get(1));
		assertEquals("content", Files.readString(target));
		assertFalse(Files.exists(temp));
	}

	@Test
	void writePropagatesPermissionErrorWhenParentIsReadOnly() throws Exception {
		assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "chmod test is POSIX only");
		Path file = PendingRestore.path(root);
		Path directory = file.getParent();
		Files.createDirectories(directory);
		var original = Files.getPosixFilePermissions(directory);
		try {
			Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("r-xr-xr-x"));
			assumeFalse(Files.isWritable(directory), "root ignores directory permissions");
			assertThrows(IOException.class, () -> PendingRestore.write(file, HASH));
			assertFalse(Files.exists(file));
			assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));
		} finally {
			Files.setPosixFilePermissions(directory, original);
		}
	}

	@Test
	void deleteRemovesExistingPendingFile() throws Exception {
		Path file = PendingRestore.path(root);
		PendingRestore.write(file, HASH);
		assertTrue(Files.exists(file));

		PendingRestore.delete(file);

		assertFalse(Files.exists(file));
		assertEquals(Optional.empty(), PendingRestore.read(file));
	}
}
