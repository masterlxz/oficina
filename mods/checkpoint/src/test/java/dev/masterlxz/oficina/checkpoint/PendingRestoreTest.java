package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingRestoreTest {
	private static final String HASH = "0123456789abcdef0123456789abcdef01234567";

	@TempDir
	Path root;

	@Test
	void pendingFileLivesInServerConfigAndRoundTrips() throws Exception {
		Path serverDir = root.resolve("server");
		Path file = PendingRestore.path(serverDir);

		assertEquals(serverDir.resolve("config").resolve("checkpoint").resolve("pending-restore.txt"), file);
		PendingRestore.write(file, HASH);
		assertTrue(Files.isRegularFile(file));
		assertEquals(Optional.of(new PendingRestore(HASH)), PendingRestore.read(file));
	}

	@Test
	void missingPendingFileReadsEmptyAndDeleteIsIdempotent() throws Exception {
		Path file = root.resolve("no-such-dir").resolve("pending-restore.txt");

		assertEquals(Optional.empty(), PendingRestore.read(file));
		PendingRestore.delete(file);
	}

	@Test
	void writeRejectsInvalidHashes() throws Exception {
		Path file = PendingRestore.path(root);
		List<String> invalid = List.of(
				"",
				"abc",
				"0123456789abcdef0123456789abcdef0123456",
				"0123456789abcdef0123456789abcdef012345678",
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
				"version=1\nhash=" + HASH.toUpperCase() + "\n");
		for (String content : invalidFiles) {
			Files.createDirectories(file.getParent());
			Files.writeString(file, content);
			assertThrows(IllegalArgumentException.class, () -> PendingRestore.read(file), "deveria recusar: " + content.replace("\n", "\\n"));
		}
	}

	@Test
	void deleteRemovesExistingPendingFile() throws Exception {
		Path file = PendingRestore.path(root);
		PendingRestore.write(file, HASH);

		PendingRestore.delete(file);

		assertFalse(Files.exists(file));
		assertEquals(Optional.empty(), PendingRestore.read(file));
	}
}
