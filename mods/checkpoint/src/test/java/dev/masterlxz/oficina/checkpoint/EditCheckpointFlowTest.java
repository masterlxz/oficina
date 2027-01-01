package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EditCheckpointFlowTest {
	@TempDir
	Path root;
	Path worldDir;

	@BeforeEach
	void setUp() throws Exception {
		worldDir = Files.createDirectories(root.resolve("world"));
		write(worldDir.resolve("level.dat"), "world");
	}

	@Test
	void remoteEditVisibilityAndPhotoCaptureRespectLocalAndFeatureGates() {
		assertTrue(EditCheckpointFlow.remoteEditVisible(false, true, false));
		assertFalse(EditCheckpointFlow.remoteEditVisible(false, false, true));
		assertFalse(EditCheckpointFlow.remoteEditVisible(true, true, false));
		assertTrue(EditCheckpointFlow.remoteEditVisible(true, true, true));
		assertFalse(EditCheckpointFlow.remoteEditVisible(true, false, true));

		assertTrue(EditCheckpointFlow.photoCaptureAllowed(false, false, false));
		assertFalse(EditCheckpointFlow.photoCaptureAllowed(false, true, true));
		assertTrue(EditCheckpointFlow.photoCaptureAllowed(true, false, true));
		assertFalse(EditCheckpointFlow.photoCaptureAllowed(true, false, false));
	}

	@Test
	void remoteResultMatrixFollowsLocalSemantics() {
		EditCheckpointFlow.RemoteResult transport = EditCheckpointFlow.remoteResult(true, "timeout", false,
				null, null, null);
		assertEquals("Could not edit the checkpoint: timeout", transport.message());
		assertTrue(transport.error());
		assertTrue(transport.keepScreen());

		EditCheckpointFlow.RemoteResult serverError = EditCheckpointFlow.remoteResult(true, null, false,
				"You need cheats to use Checkpoints.", null, null);
		assertEquals("Could not edit the checkpoint: You need cheats to use Checkpoints.", serverError.message());
		assertTrue(serverError.error());
		assertTrue(serverError.keepScreen());

		EditCheckpointFlow.RemoteResult unknownError = EditCheckpointFlow.remoteResult(false, null, false,
				null, null, null);
		assertEquals("Could not edit the checkpoint: unknown error", unknownError.message());
		assertTrue(unknownError.error());
		assertTrue(unknownError.keepScreen());

		EditCheckpointFlow.RemoteResult serverShot = EditCheckpointFlow.remoteResult(true, null, true,
				null, "server photo fail", new IllegalStateException("local fail"));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: server photo fail.",
				serverShot.message());
		assertFalse(serverShot.error());
		assertFalse(serverShot.keepScreen());

		EditCheckpointFlow.RemoteResult localShotWithName = EditCheckpointFlow.remoteResult(true, null, true,
				null, null, new IllegalStateException("local fail"));
		assertEquals("Checkpoint updated, but the screenshot could not be saved: local fail.",
				localShotWithName.message());
		assertFalse(localShotWithName.error());
		assertFalse(localShotWithName.keepScreen());

		EditCheckpointFlow.RemoteResult localShotOnly = EditCheckpointFlow.remoteResult(false, null, true,
				null, null, new IllegalStateException("local fail"));
		assertEquals("Could not edit the checkpoint: local fail", localShotOnly.message());
		assertTrue(localShotOnly.error());
		assertTrue(localShotOnly.keepScreen());

		EditCheckpointFlow.RemoteResult success = EditCheckpointFlow.remoteResult(false, null, true,
				null, null, null);
		assertEquals("Checkpoint updated.", success.message());
		assertFalse(success.error());
		assertFalse(success.keepScreen());
	}

	@Test
	void noChangeDoesNotTouchStore() throws Exception {
		Path unversioned = Files.createDirectories(root.resolve("unversioned"));
		CheckpointStore store = new CheckpointStore(unversioned);

		EditCheckpointFlow.Result result = EditCheckpointFlow.apply(store, "a".repeat(40), "Base", "Base",
				false, null, null);

		assertNull(result.message());
		assertFalse(result.error());
		assertFalse(Files.exists(unversioned.resolve(".git")));
	}

	@Test
	void trimmedSameNameIsNoChangeAndNullNameIsReportedAsError() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();

		EditCheckpointFlow.Result same = EditCheckpointFlow.apply(store, hash, " Base ", "Base",
				false, null, null);
		EditCheckpointFlow.Result bothSpaced = EditCheckpointFlow.apply(store, hash, " Base ", " Base ",
				false, null, null);
		assertNull(same.message());
		assertFalse(same.error());
		assertNull(bothSpaced.message());
		assertFalse(bothSpaced.error());
		assertFalse(Files.exists(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("names")));

		EditCheckpointFlow.Result nullName = EditCheckpointFlow.apply(store, hash, "Base", null,
				false, null, null);
		assertTrue(nullName.error());
		assertEquals("Could not edit the checkpoint: The checkpoint name cannot be empty.",
				nullName.message());
		assertEquals("Base", store.listCheckpoints().get(0).message());
	}

	@Test
	void nameOnlyUpdatesLabelWithoutCreatingScreenshot() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();

		EditCheckpointFlow.Result result = EditCheckpointFlow.apply(store, hash, "Base", "  Portal  ",
				false, null, null);

		assertEquals("Checkpoint updated.", result.message());
		assertFalse(result.error());
		assertEquals("Portal", store.listCheckpoints().get(0).message());
		assertTrue(store.readScreenshot(hash).isEmpty());
	}

	@Test
	void photoOnlyReplacesScreenshotWithoutCreatingNamesMetadata() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] png = pngBytes("new");

		EditCheckpointFlow.Result result = EditCheckpointFlow.apply(store, hash, "Base", "Base",
				true, png, null);

		assertEquals("Checkpoint updated.", result.message());
		assertFalse(result.error());
		assertArrayEquals(png, store.readScreenshot(hash).orElseThrow());
		assertFalse(Files.exists(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("names")));
		assertEquals("Base", store.listCheckpoints().get(0).message());
	}

	@Test
	void nameAndPhotoUpdatesBoth() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] png = pngBytes("both");

		EditCheckpointFlow.Result result = EditCheckpointFlow.apply(store, hash, "Base", "Portal",
				true, png, null);

		assertEquals("Checkpoint updated.", result.message());
		assertFalse(result.error());
		assertEquals("Portal", store.listCheckpoints().get(0).message());
		assertArrayEquals(png, store.readScreenshot(hash).orElseThrow());
	}

	@Test
	void photoOnlyFailureDoesNotClaimUpdated() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] original = pngBytes("original");
		store.saveScreenshot(hash, original);

		EditCheckpointFlow.Result result = EditCheckpointFlow.apply(store, hash, "Base", "Base",
				true, new byte[] {1}, null);

		assertTrue(result.error());
		assertTrue(result.message().startsWith("Could not edit the checkpoint: "), result.message());
		assertFalse(result.message().contains("Checkpoint updated"), result.message());
		assertArrayEquals(original, store.readScreenshot(hash).orElseThrow());
		assertFalse(Files.exists(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("names")));
	}

	@Test
	void nameAndPhotoFailureKeepsNewNameAndWarns() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] original = pngBytes("original");
		store.saveScreenshot(hash, original);

		EditCheckpointFlow.Result result = EditCheckpointFlow.apply(store, hash, "Base", "Portal",
				true, new byte[] {1}, null);

		assertFalse(result.error());
		assertEquals("Checkpoint updated, but the screenshot could not be saved: "
				+ "The checkpoint screenshot is not a valid PNG image.", result.message());
		assertEquals("Portal", store.listCheckpoints().get(0).message());
		assertArrayEquals(original, store.readScreenshot(hash).orElseThrow());
	}

	@Test
	void captureTimeoutWithNameChangeAppliesNameAndWarns() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] original = pngBytes("original");
		store.saveScreenshot(hash, original);

		EditCheckpointFlow.Result result = EditCheckpointFlow.apply(store, hash, "Base", "Portal",
				true, null, new IllegalStateException("The screenshot timed out."));

		assertFalse(result.error());
		assertEquals("Checkpoint updated, but the screenshot could not be saved: The screenshot timed out.",
				result.message());
		assertEquals("Portal", store.listCheckpoints().get(0).message());
		assertArrayEquals(original, store.readScreenshot(hash).orElseThrow());
	}

	@Test
	void captureTimeoutWithPhotoOnlyReturnsError() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] original = pngBytes("original");
		store.saveScreenshot(hash, original);

		EditCheckpointFlow.Result result = EditCheckpointFlow.apply(store, hash, "Base", "Base",
				true, null, new IllegalStateException("The screenshot timed out."));

		assertTrue(result.error());
		assertEquals("Could not edit the checkpoint: The screenshot timed out.", result.message());
		assertArrayEquals(original, store.readScreenshot(hash).orElseThrow());
		assertEquals("Base", store.listCheckpoints().get(0).message());
	}

	@Test
	void nameFailureReportsErrorAndDoesNotReplacePhoto() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] original = pngBytes("original");
		byte[] replacement = pngBytes("replacement");
		store.saveScreenshot(hash, original);

		EditCheckpointFlow.Result result = EditCheckpointFlow.apply(store, hash, "Base", " ",
				true, replacement, null);

		assertTrue(result.error());
		assertEquals("Could not edit the checkpoint: The checkpoint name cannot be empty.", result.message());
		assertArrayEquals(original, store.readScreenshot(hash).orElseThrow());
		assertEquals("Base", store.listCheckpoints().get(0).message());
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
