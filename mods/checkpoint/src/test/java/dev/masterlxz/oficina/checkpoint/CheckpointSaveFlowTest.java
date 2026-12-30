package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckpointSaveFlowTest {
	@TempDir
	Path root;
	Path worldDir;

	@BeforeEach
	void setUp() throws Exception {
		worldDir = Files.createDirectories(root.resolve("world"));
		write(worldDir.resolve("level.dat"), "world");
	}

	@Test
	void finishSaveWithoutChangesDoesNotStoreScreenshot() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();

		String result = CheckpointSaveFlow.finishSave(store, "No change", Optional.empty(), pngBytes("x"), null);
		String errorResult = CheckpointSaveFlow.finishSave(store, "No change", Optional.empty(), pngBytes("x"),
				new IllegalStateException("capture failed"));

		assertEquals("Nothing changed since the last checkpoint.", result);
		assertEquals("Nothing changed since the last checkpoint.", errorResult);
		assertTrue(store.readScreenshot(base).isEmpty());
		assertFalse(Files.exists(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("screenshots")));
	}

	@Test
	void finishSaveKeepsCheckpointWhenCaptureFailsOrTimesOut() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();

		String result = CheckpointSaveFlow.finishSave(store, "Base", Optional.of(base), null,
				new IllegalStateException("capture failed"));
		String timedOut = CheckpointSaveFlow.finishSave(store, "Base", Optional.of(base), pngBytes("x"),
				new IllegalStateException("The screenshot timed out."));

		assertEquals("Checkpoint saved, but the screenshot could not be saved: capture failed.", result);
		assertEquals("Checkpoint saved, but the screenshot could not be saved: The screenshot timed out.",
				timedOut);
		assertEquals(1, store.listCheckpoints().size());
		assertTrue(store.readScreenshot(base).isEmpty());
	}

	@Test
	void finishSaveKeepsCheckpointWhenScreenshotCannotBeStored() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();
		Path screenshot = worldDir.resolve(".git").resolve("checkpoint-meta").resolve("screenshots")
				.resolve(base + ".png");
		Files.createDirectories(screenshot);

		String result = CheckpointSaveFlow.finishSave(store, "Base", Optional.of(base), pngBytes("pixels"), null);

		assertTrue(result.startsWith("Checkpoint saved, but the screenshot could not be saved: "));
		assertTrue(result.contains("not a normal file"));
		assertTrue(result.endsWith("touch it."));
		assertFalse(result.endsWith(".."));
		assertEquals(1, store.listCheckpoints().size());
	}

	@Test
	void finishSaveStoresScreenshotAndReportsTheShortHash() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String base = store.saveCheckpoint("Base").orElseThrow();
		byte[] png = pngBytes("pixels");

		String result = CheckpointSaveFlow.finishSave(store, "Base", Optional.of(base), png, null);

		assertEquals("Checkpoint saved: \"Base\" (" + base.substring(0, 7) + ").", result);
		assertArrayEquals(png, store.readScreenshot(base).orElseThrow());
	}

	private static void write(Path path, String content) throws IOException {
		Files.createDirectories(path.getParent());
		Files.writeString(path, content, StandardCharsets.UTF_8);
	}

	private static byte[] pngBytes(String payload) {
		byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
		byte[] tail = payload.getBytes(StandardCharsets.UTF_8);
		byte[] png = new byte[signature.length + 25 + tail.length + 12];
		System.arraycopy(signature, 0, png, 0, signature.length);
		writeInt(png, 8, 13);
		png[12] = 'I';
		png[13] = 'H';
		png[14] = 'D';
		png[15] = 'R';
		writeInt(png, 16, 64);
		writeInt(png, 20, 36);
		png[24] = 8;
		png[25] = 2;
		CRC32 crc = new CRC32();
		crc.update(png, 12, 17);
		writeInt(png, 29, (int) crc.getValue());
		System.arraycopy(tail, 0, png, 33, tail.length);
		int iend = 33 + tail.length;
		png[iend + 4] = 'I';
		png[iend + 5] = 'E';
		png[iend + 6] = 'N';
		png[iend + 7] = 'D';
		writeInt(png, iend + 8, 0xAE426082);
		return png;
	}

	private static void writeInt(byte[] data, int offset, int value) {
		data[offset] = (byte) (value >>> 24);
		data[offset + 1] = (byte) (value >>> 16);
		data[offset + 2] = (byte) (value >>> 8);
		data[offset + 3] = (byte) value;
	}
}
