package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.RemoteScreenshot;
import dev.masterlxz.oficina.checkpoint.Timeline;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteProtocolTest {
	private static final Checkpoint CHECKPOINT = new Checkpoint("0123456789abcdef0123456789abcdef01234567",
			"2026-12-30T12:00:00Z", "Before the house");

	@Test
	void requestRoundTripsAndRejectsMalformedData() {
		RemoteProtocol.Request list = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.LIST, "main"));
		assertEquals(RemoteProtocol.Kind.LIST, list.kind());
		assertEquals("main", list.argument());

		RemoteProtocol.Request save = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "Before the house"));
		assertEquals(RemoteProtocol.Kind.SAVE, save.kind());
		assertEquals("Before the house", save.argument());

		assertEquals(RemoteProtocol.Kind.LIST, RemoteProtocol.Kind.fromId((byte) 1));
		assertEquals(RemoteProtocol.Kind.SAVE, RemoteProtocol.Kind.fromId((byte) 2));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.Kind.fromId((byte) 11));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.encodeRequest(null, "main"));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, null));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "A".repeat(2000)));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeRequest(null));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeRequest(new byte[0]));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeRequest(new byte[] {2}));

		byte[] valid = RemoteProtocol.encodeRequest(RemoteProtocol.Kind.LIST, "main");
		byte[] trailing = Arrays.copyOf(valid, valid.length + 1);
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeRequest(trailing));
		byte[] truncated = Arrays.copyOf(valid, valid.length - 1);
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeRequest(truncated));

		String maxArgument = "A".repeat(RemoteProtocol.MAX_REQUEST_BYTES - 6);
		RemoteProtocol.Request atLimit = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, maxArgument));
		assertEquals(maxArgument, atLimit.argument());
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, maxArgument + "A"));
		byte[] bigSave = new byte[RemoteProtocol.MAX_REQUEST_BYTES + 1];
		bigSave[0] = 1;
		bigSave[1] = 2;
		IllegalArgumentException tooLargeSave = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(bigSave));
		assertEquals("Request is too large.", tooLargeSave.getMessage());
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(new byte[RemoteProtocol.MAX_REQUEST_BYTES + 1]));
	}

	@Test
	void actionRequestsRoundTripWithNewKinds() {
		RemoteProtocol.Request goBack = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.GO_BACK, CHECKPOINT.hash()));
		assertEquals(RemoteProtocol.Kind.GO_BACK, goBack.kind());
		assertEquals(CHECKPOINT.hash(), goBack.argument());

		RemoteProtocol.Request switchTimeline = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SWITCH, "t12"));
		assertEquals(RemoteProtocol.Kind.SWITCH, switchTimeline.kind());
		assertEquals("t12", switchTimeline.argument());

		assertEquals(RemoteProtocol.Kind.GO_BACK, RemoteProtocol.Kind.fromId((byte) 3));
		assertEquals(RemoteProtocol.Kind.SWITCH, RemoteProtocol.Kind.fromId((byte) 4));
	}

	@Test
	void renameAndDeleteRequestsRoundTripWithNewKinds() {
		RemoteProtocol.Request rename = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.RENAME, "t1", "Casa antiga"));
		assertEquals(RemoteProtocol.Kind.RENAME, rename.kind());
		assertEquals("t1", rename.argument());
		assertEquals("Casa antiga", rename.secondArgument());

		String mainTop = "f".repeat(40);
		RemoteProtocol.Request delete = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.DELETE, CHECKPOINT.hash(), mainTop));
		assertEquals(RemoteProtocol.Kind.DELETE, delete.kind());
		assertEquals(CHECKPOINT.hash(), delete.argument());
		assertEquals(mainTop, delete.secondArgument());

		assertEquals(RemoteProtocol.Kind.RENAME, RemoteProtocol.Kind.fromId((byte) 5));
		assertEquals(RemoteProtocol.Kind.DELETE, RemoteProtocol.Kind.fromId((byte) 6));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.RENAME, "t1"));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.RENAME, "t1", null));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.DELETE, CHECKPOINT.hash()));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.LIST, "main", "extra"));

		byte[] renameBytes = RemoteProtocol.encodeRequest(RemoteProtocol.Kind.RENAME, "t1", "Casa antiga");
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(Arrays.copyOf(renameBytes, renameBytes.length - 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(Arrays.copyOf(renameBytes, renameBytes.length + 1)));
		byte[] deleteBytes = RemoteProtocol.encodeRequest(RemoteProtocol.Kind.DELETE, CHECKPOINT.hash(), mainTop);
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(Arrays.copyOf(deleteBytes, deleteBytes.length - 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(Arrays.copyOf(deleteBytes, deleteBytes.length + 1)));
	}

	@Test
	void capabilityRequestsAndResponsesRoundTripWithFeatures() {
		RemoteProtocol.Request request = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.CAPABILITY, ""));
		assertEquals(RemoteProtocol.Kind.CAPABILITY, request.kind());
		assertEquals("", request.argument());
		assertEquals(RemoteProtocol.Kind.CAPABILITY, RemoteProtocol.Kind.fromId((byte) 7));

		RemoteProtocol.Response allowed = RemoteProtocol.decodeResponse(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.capability(true, 5)));
		assertTrue(allowed.ok());
		assertNull(allowed.error());
		assertEquals(RemoteProtocol.Kind.CAPABILITY, allowed.kind());
		assertTrue(allowed.allowed());
		assertEquals(5, allowed.features());
		assertEquals(List.of(), allowed.timelines());
		assertEquals(List.of(), allowed.checkpoints());
		assertNull(allowed.saveHash());

		RemoteProtocol.Response denied = RemoteProtocol.decodeResponse(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.capability(false, 0)));
		assertTrue(denied.ok());
		assertFalse(denied.allowed());
		assertEquals(0, denied.features());

		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.Response.capability(true, -1));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.CAPABILITY, "x"));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(new byte[] {1, 7, 0, 0, 0, 1, 'x'}));

		byte[] encoded = RemoteProtocol.encodeResponse(RemoteProtocol.Response.capability(true, 5));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(encoded, encoded.length - 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(encoded, encoded.length + 1)));
		byte[] badBoolean = encoded.clone();
		badBoolean[3] = 2;
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(badBoolean));
		byte[] negativeFeatures = encoded.clone();
		negativeFeatures[4] = (byte) 0x80;
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(negativeFeatures));
	}

	@Test
	void scheduledActionResponsesRoundTripWithoutPayload() {
		RemoteProtocol.Response goBack = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.GO_BACK)));
		assertTrue(goBack.ok());
		assertNull(goBack.error());
		assertEquals(RemoteProtocol.Kind.GO_BACK, goBack.kind());
		assertEquals(List.of(), goBack.timelines());
		assertEquals(List.of(), goBack.checkpoints());
		assertNull(goBack.mainTopHash());
		assertNull(goBack.saveHash());

		RemoteProtocol.Response switchTimeline = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.SWITCH)));
		assertTrue(switchTimeline.ok());
		assertEquals(RemoteProtocol.Kind.SWITCH, switchTimeline.kind());
		assertNull(switchTimeline.saveHash());

		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.LIST));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.SAVE));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.Response.scheduled(null));
	}

	@Test
	void renameAndDeleteResponsesRoundTrip() {
		RemoteProtocol.Response renamed = RemoteProtocol.decodeResponse(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.renamed()));
		assertTrue(renamed.ok());
		assertNull(renamed.error());
		assertEquals(RemoteProtocol.Kind.RENAME, renamed.kind());
		assertEquals(List.of(), renamed.timelines());
		assertEquals(List.of(), renamed.checkpoints());
		assertNull(renamed.saveHash());
		assertEquals(0, renamed.deletedCount());
		assertFalse(renamed.emptied());

		RemoteProtocol.Response deleted = RemoteProtocol.decodeResponse(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.deleted(2, true)));
		assertTrue(deleted.ok());
		assertNull(deleted.error());
		assertEquals(RemoteProtocol.Kind.DELETE, deleted.kind());
		assertEquals(2, deleted.deletedCount());
		assertTrue(deleted.emptied());

		RemoteProtocol.Response notEmptied = RemoteProtocol.decodeResponse(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.deleted(1, false)));
		assertEquals(1, notEmptied.deletedCount());
		assertFalse(notEmptied.emptied());

		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.RENAME));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.DELETE));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.Response.deleted(0, false));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeResponse(new RemoteProtocol.Response(true, null,
						RemoteProtocol.Kind.DELETE, List.of(), List.of(), null, null, 0, false, false, 0, null, List.of())));

		byte[] encoded = RemoteProtocol.encodeResponse(RemoteProtocol.Response.deleted(2, true));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(encoded, encoded.length - 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(encoded, encoded.length + 1)));
		byte[] zeroCount = encoded.clone();
		zeroCount[3] = 0;
		zeroCount[4] = 0;
		zeroCount[5] = 0;
		zeroCount[6] = 0;
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(zeroCount));
		byte[] badBoolean = encoded.clone();
		badBoolean[7] = 2;
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(badBoolean));
	}

	@Test
	void responseRoundTripsListSaveAndError() {
		List<Timeline> timelines = List.of(
				new Timeline("main", "Main", true),
				new Timeline("t1", "Timeline 1", false));
		List<Checkpoint> checkpoints = List.of(CHECKPOINT);

		RemoteProtocol.Response list = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.list(timelines, checkpoints, CHECKPOINT.hash())));
		assertTrue(list.ok());
		assertNull(list.error());
		assertEquals(RemoteProtocol.Kind.LIST, list.kind());
		assertEquals(timelines, list.timelines());
		assertEquals(checkpoints, list.checkpoints());
		assertEquals(CHECKPOINT.hash(), list.mainTopHash());
		assertNull(list.saveHash());

		RemoteProtocol.Response noMain = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.list(timelines, List.of(), null)));
		assertTrue(noMain.ok());
		assertEquals(List.of(), noMain.checkpoints());
		assertNull(noMain.mainTopHash());

		RemoteProtocol.Response saved = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.save(CHECKPOINT.hash())));
		assertTrue(saved.ok());
		assertEquals(RemoteProtocol.Kind.SAVE, saved.kind());
		assertEquals(CHECKPOINT.hash(), saved.saveHash());

		RemoteProtocol.Response unchanged = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.save(null)));
		assertTrue(unchanged.ok());
		assertNull(unchanged.saveHash());

		RemoteProtocol.Response error = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.error("You need cheats to use Checkpoints.")));
		assertFalse(error.ok());
		assertEquals("You need cheats to use Checkpoints.", error.error());
		assertNull(error.kind());
		assertEquals(List.of(), error.timelines());
		assertEquals(List.of(), error.checkpoints());
	}

	@Test
	void responseDecodeRejectsMalformedOrOversizedData() {
		byte[] valid = RemoteProtocol.encodeResponse(RemoteProtocol.Response.error("x"));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(null));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(new byte[0]));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(new byte[] {2, 0}));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(valid, valid.length - 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(valid, valid.length + 1)));
		byte[] badStatus = valid.clone();
		badStatus[1] = 9;
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(badStatus));
		IllegalArgumentException oversized = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(new byte[RemoteProtocol.MAX_RESPONSE_BYTES + 1]));
		assertEquals("Response is too large.", oversized.getMessage());
		byte[] badStringLength = new byte[] {1, 0, 0, 0, 8, 1};
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(badStringLength));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(new byte[] {1, 1, 7}));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(new byte[] {1, 1, 3, 0}));
		byte[] tooManyTimelines = new byte[] {1, 1, 1, 0, 0, 0, 0, 0, 0, 4, 1};
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(tooManyTimelines));
	}

	@Test
	void responseDecodeSanitizesLongAndFormattedStrings() {
		RemoteProtocol.Response formatted = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.error("bad\u00a7name\u202E")));
		assertEquals("badname", formatted.error());

		String longError = "E".repeat(2048);
		RemoteProtocol.Response error = RemoteProtocol.decodeResponse(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(longError)));
		assertEquals("E".repeat(179) + "…", error.error());

		String longName = "A".repeat(2048);
		String longHash = "b".repeat(2048);
		RemoteProtocol.Response list = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.list(
						List.of(new Timeline("t1", longName, false)),
						List.of(new Checkpoint(longHash, longName, longName)),
						longHash)));
		assertEquals("A".repeat(199) + "…", list.timelines().get(0).name());
		assertEquals("A".repeat(199) + "…", list.checkpoints().get(0).message());
		assertEquals("A".repeat(63) + "…", list.checkpoints().get(0).date());
		assertEquals("b".repeat(127) + "…", list.checkpoints().get(0).hash());
		assertEquals("b".repeat(127) + "…", list.mainTopHash());

		RemoteProtocol.Response save = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.save(longHash)));
		assertEquals("b".repeat(127) + "…", save.saveHash());

		String clean = "T\u00a7est\u202E" + "A".repeat(300);
		RemoteProtocol.Response cleaned = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.list(
						List.of(new Timeline("main", clean, true)), List.of(), null)));
		assertEquals("Test" + "A".repeat(195) + "…", cleaned.timelines().get(0).name());
	}

	@Test
	void encodeEnforcesTimelineAndStringLimits() {
		List<Timeline> maxTimelines = new ArrayList<>();
		for (int i = 0; i < RemoteProtocol.MAX_TIMELINES; i++) {
			maxTimelines.add(new Timeline("main", "Main", i == 0));
		}
		RemoteProtocol.Response atLimit = RemoteProtocol.decodeResponse(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.list(maxTimelines, List.of(), null)));
		assertEquals(RemoteProtocol.MAX_TIMELINES, atLimit.timelines().size());

		List<Timeline> tooManyTimelines = new ArrayList<>(maxTimelines);
		tooManyTimelines.add(new Timeline("t1", "Timeline 1", false));
		assertThrows(RemoteProtocol.ResponseTooLargeException.class,
				() -> RemoteProtocol.encodeResponse(
						RemoteProtocol.Response.list(tooManyTimelines, List.of(), null)));

		RemoteProtocol.Response maxString = RemoteProtocol.Response.list(
				List.of(new Timeline("main", "A".repeat(RemoteProtocol.MAX_STRING_BYTES), true)),
				List.of(), null);
		assertTrue(RemoteProtocol.encodeResponse(maxString).length > 0);
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeResponse(RemoteProtocol.Response.list(
						List.of(new Timeline("main", "A".repeat(RemoteProtocol.MAX_STRING_BYTES + 1), true)),
						List.of(), null)));
	}

	@Test
	void responseSizeLimitAndChunkSplit() {
		List<Checkpoint> many = new ArrayList<>();
		String message = "A".repeat(200);
		for (int i = 0; i < 6000; i++) {
			many.add(new Checkpoint(String.format("%040x", i), "2026-12-30T12:00:00Z", message));
		}
		RemoteProtocol.Response tooLarge = RemoteProtocol.Response.list(
				List.of(new Timeline("main", "Main", true)), many, null);
		assertThrows(RemoteProtocol.ResponseTooLargeException.class,
				() -> RemoteProtocol.encodeResponse(tooLarge));

		byte[] small = RemoteProtocol.encodeResponse(RemoteProtocol.Response.error("x"));
		List<byte[]> smallChunks = RemoteProtocol.splitChunks(small);
		assertEquals(1, smallChunks.size());
		assertArrayEquals(small, smallChunks.get(0));

		byte[] exact = new byte[RemoteProtocol.MAX_RESPONSE_BYTES];
		Arrays.fill(exact, (byte) 7);
		List<byte[]> chunks = RemoteProtocol.splitChunks(exact);
		assertEquals(RemoteProtocol.MAX_CHUNKS, chunks.size());
		for (byte[] chunk : chunks) {
			assertTrue(chunk.length <= RemoteProtocol.MAX_CHUNK_BYTES);
		}
		assertEquals(RemoteProtocol.MAX_RESPONSE_BYTES, chunks.stream().mapToInt(c -> c.length).sum());
		assertThrows(RemoteProtocol.ResponseTooLargeException.class,
				() -> RemoteProtocol.splitChunks(new byte[RemoteProtocol.MAX_RESPONSE_BYTES + 1]));
		assertThrows(RemoteProtocol.ResponseTooLargeException.class,
				() -> RemoteProtocol.encodeResponse(RemoteProtocol.Response.list(
						List.of(new Timeline("main", "Main", true)),
						java.util.Collections.nCopies(RemoteProtocol.MAX_CHECKPOINTS + 1, CHECKPOINT), null)));
	}

	@Test
	void saveScreenshotAndThumbnailsRequestsRoundTrip() {
		byte[] screenshot = {1, 2, 3, 4, 5};
		RemoteProtocol.Request save = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, "Before", null, screenshot));
		assertEquals(RemoteProtocol.Kind.SAVE_SCREENSHOT, save.kind());
		assertEquals("Before", save.argument());
		assertNull(save.secondArgument());
		assertArrayEquals(screenshot, save.screenshot());
		assertEquals(RemoteProtocol.Kind.SAVE_SCREENSHOT, RemoteProtocol.Kind.fromId((byte) 8));

		RemoteProtocol.Request thumbnails = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.THUMBNAILS, CHECKPOINT.hash() + ",abc"));
		assertEquals(RemoteProtocol.Kind.THUMBNAILS, thumbnails.kind());
		assertEquals(CHECKPOINT.hash() + ",abc", thumbnails.argument());
		assertNull(thumbnails.screenshot());
		assertEquals(RemoteProtocol.Kind.THUMBNAILS, RemoteProtocol.Kind.fromId((byte) 9));

		byte[] atLimit = new byte[RemoteScreenshot.MAX_BYTES];
		RemoteProtocol.Request maxSave = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, "Max", null, atLimit));
		assertEquals(RemoteScreenshot.MAX_BYTES, maxSave.screenshot().length);

		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, "A", null, null));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, "A", null, new byte[0]));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, "A", null,
						new byte[RemoteScreenshot.MAX_BYTES + 1]));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "A", null, screenshot));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.THUMBNAILS, "a", "b"));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.THUMBNAILS, "a", null, screenshot));

		byte[] encoded = RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, "Before", null, screenshot);
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(Arrays.copyOf(encoded, encoded.length - 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(Arrays.copyOf(encoded, encoded.length + 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(new byte[] {1, 8, 0, 0, 0, 0}));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(new byte[] {1, 8, 0, 0, 0, 0, 0, 0, 0, 0}));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(new byte[] {1, 8, 0, 0, 0, 0, 0, 4, 0, 1, 1}));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(new byte[] {1, 9, 0, 0, 0, 0, 0}));
	}

	@Test
	void editRequestsAndResponsesRoundTripWithOptionalScreenshot() {
		assertEquals(RemoteProtocol.Kind.EDIT, RemoteProtocol.Kind.fromId((byte) 10));
		assertEquals(4, RemoteProtocol.FEATURE_EDIT);

		RemoteProtocol.Request nameOnly = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, CHECKPOINT.hash(), "Portal"));
		assertEquals(RemoteProtocol.Kind.EDIT, nameOnly.kind());
		assertEquals(CHECKPOINT.hash(), nameOnly.argument());
		assertEquals("Portal", nameOnly.secondArgument());
		assertNull(nameOnly.screenshot());

		byte[] shot = png("edit-shot");
		RemoteProtocol.Request withPhoto = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, CHECKPOINT.hash(), "Portal", shot));
		assertEquals(RemoteProtocol.Kind.EDIT, withPhoto.kind());
		assertEquals("Portal", withPhoto.secondArgument());
		assertArrayEquals(shot, withPhoto.screenshot());

		RemoteProtocol.Request atLimit = RemoteProtocol.decodeRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, CHECKPOINT.hash(), "Portal",
						new byte[RemoteScreenshot.MAX_BYTES]));
		assertEquals(RemoteScreenshot.MAX_BYTES, atLimit.screenshot().length);

		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, CHECKPOINT.hash()));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, CHECKPOINT.hash(), null));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, CHECKPOINT.hash(), "Portal", new byte[0]));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, CHECKPOINT.hash(), "Portal",
						new byte[RemoteScreenshot.MAX_BYTES + 1]));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, "a".repeat(600), "b".repeat(600)));

		byte[] encoded = RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, CHECKPOINT.hash(), "Portal");
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(Arrays.copyOf(encoded, encoded.length - 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(Arrays.copyOf(encoded, encoded.length + 1)));
		byte[] encodedPhoto = RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, CHECKPOINT.hash(), "Portal", shot);
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(Arrays.copyOf(encodedPhoto, encodedPhoto.length - 1)));

		RemoteProtocol.Response edited = RemoteProtocol.decodeResponse(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.edited(null)));
		assertTrue(edited.ok());
		assertNull(edited.error());
		assertEquals(RemoteProtocol.Kind.EDIT, edited.kind());
		assertNull(edited.screenshotError());

		RemoteProtocol.Response photoFailed = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.edited("The checkpoint screenshot is too big.")));
		assertTrue(photoFailed.ok());
		assertEquals("The checkpoint screenshot is too big.", photoFailed.screenshotError());

		String longError = "E".repeat(2048);
		RemoteProtocol.Response truncated = RemoteProtocol.decodeResponse(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.edited(longError)));
		assertEquals("E".repeat(179) + "…", truncated.screenshotError());

		byte[] encodedResponse = RemoteProtocol.encodeResponse(RemoteProtocol.Response.edited(null));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(encodedResponse, encodedResponse.length - 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(encodedResponse, encodedResponse.length + 1)));
	}

	@Test
	void editDecodeRejectsCraftedScreenshotAndSizeGuards() {
		String hash = CHECKPOINT.hash();

		IllegalArgumentException badFlag = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(editRequestBytes(hash, "Portal", 2, -1, null)));
		assertEquals("Invalid boolean.", badFlag.getMessage());

		IllegalArgumentException emptyLength = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(editRequestBytes(hash, "Portal", 1, 0, new byte[0])));
		assertEquals("Invalid screenshot length.", emptyLength.getMessage());

		IllegalArgumentException hugeLength = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(
						editRequestBytes(hash, "Portal", 1, RemoteScreenshot.MAX_BYTES + 1, new byte[0])));
		assertEquals("Invalid screenshot length.", hugeLength.getMessage());

		IllegalArgumentException truncated = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(editRequestBytes(hash, "Portal", 1, 5, new byte[] {1, 2, 3})));
		assertTrue(truncated.getMessage().contains("Truncated"), truncated.getMessage());

		IllegalArgumentException oversized = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeRequest(editRequestBytes("a".repeat(600), "b".repeat(600), 0, -1, null)));
		assertEquals("Request is too large.", oversized.getMessage());

		IllegalArgumentException emptyEncode = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, hash, "Portal", new byte[0]));
		assertEquals("Missing request argument.", emptyEncode.getMessage());

		IllegalArgumentException requiredEmpty = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, "A", null, new byte[0]));
		assertEquals("Missing request argument.", requiredEmpty.getMessage());

		IllegalArgumentException unexpectedScreenshot = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeRequest(RemoteProtocol.Kind.LIST, "a", null, new byte[0]));
		assertEquals("Unexpected request argument.", unexpectedScreenshot.getMessage());
	}

	@Test
	void saveScreenshotAndThumbnailsResponsesRoundTrip() {
		RemoteProtocol.Response saved = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.saveWithScreenshot(CHECKPOINT.hash(), null)));
		assertTrue(saved.ok());
		assertEquals(RemoteProtocol.Kind.SAVE_SCREENSHOT, saved.kind());
		assertEquals(CHECKPOINT.hash(), saved.saveHash());
		assertNull(saved.screenshotError());

		RemoteProtocol.Response failedShot = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.saveWithScreenshot(CHECKPOINT.hash(), "The checkpoint screenshot is too big.")));
		assertTrue(failedShot.ok());
		assertEquals("The checkpoint screenshot is too big.", failedShot.screenshotError());
		assertEquals(CHECKPOINT.hash(), failedShot.saveHash());

		String longError = "E".repeat(2048);
		RemoteProtocol.Response truncated = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.saveWithScreenshot(null, longError)));
		assertNull(truncated.saveHash());
		assertEquals("E".repeat(179) + "…", truncated.screenshotError());

		byte[] firstPng = png("first");
		byte[] secondPng = png("second");
		RemoteProtocol.Thumbnail first = new RemoteProtocol.Thumbnail(CHECKPOINT.hash(), firstPng);
		RemoteProtocol.Thumbnail second = new RemoteProtocol.Thumbnail("f".repeat(40), secondPng);
		RemoteProtocol.Response thumbs = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.thumbnails(List.of(first, second))));
		assertTrue(thumbs.ok());
		assertEquals(RemoteProtocol.Kind.THUMBNAILS, thumbs.kind());
		assertEquals(2, thumbs.thumbnails().size());
		assertEquals(CHECKPOINT.hash(), thumbs.thumbnails().get(0).hash());
		assertArrayEquals(firstPng, thumbs.thumbnails().get(0).png());
		assertEquals("f".repeat(40), thumbs.thumbnails().get(1).hash());
		assertArrayEquals(secondPng, thumbs.thumbnails().get(1).png());

		RemoteProtocol.Response emptyThumbs = RemoteProtocol.decodeResponse(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.thumbnails(List.of())));
		assertEquals(0, emptyThumbs.thumbnails().size());

		byte[] thumbEncoded = RemoteProtocol.encodeResponse(RemoteProtocol.Response.thumbnails(List.of(first)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(thumbEncoded, thumbEncoded.length - 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(thumbEncoded, thumbEncoded.length + 1)));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(new byte[] {1, 1, 9, 0, 0, 0, 4}));
		byte[] tooLongThumbnail = {1, 1, 9, 0, 0, 0, 1, 0, 0, 0, 1, 'a', 0, 4, 0, 1};
		IllegalArgumentException tooLongError = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(tooLongThumbnail));
		assertEquals("Invalid thumbnail length.", tooLongError.getMessage());
		byte[] zeroLengthThumbnail = {1, 1, 9, 0, 0, 0, 1, 0, 0, 0, 1, 'a', 0, 0, 0, 0};
		IllegalArgumentException zeroLengthError = assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(zeroLengthThumbnail));
		assertEquals("Invalid thumbnail length.", zeroLengthError.getMessage());
		byte[] notPng = RemoteProtocol.encodeResponse(RemoteProtocol.Response.thumbnails(List.of(first)));
		notPng[notPng.length - 1] ^= 0x7F;
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.decodeResponse(notPng));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(new byte[] {1, 1, 9, 0, 0, 0, 1, 0, 0, 0, 1, 'a',
						0, 0, 0, 3, 1, 2, 3}));

		assertThrows(RemoteProtocol.ResponseTooLargeException.class,
				() -> RemoteProtocol.encodeResponse(RemoteProtocol.Response.thumbnails(List.of(first, second, first, second))));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeResponse(RemoteProtocol.Response.thumbnails(
						List.of(new RemoteProtocol.Thumbnail("h", new byte[RemoteScreenshot.MAX_BYTES + 1])))));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeResponse(RemoteProtocol.Response.thumbnails(
						List.of(new RemoteProtocol.Thumbnail("h", new byte[0])))));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.encodeResponse(RemoteProtocol.Response.thumbnails(
						List.of(new RemoteProtocol.Thumbnail("h", new byte[] {1, 2, 3})))));

		byte[] saveEncoded = RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.saveWithScreenshot(CHECKPOINT.hash(), null));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.decodeResponse(Arrays.copyOf(saveEncoded, saveEncoded.length - 1)));
	}

	@Test
	void uploadChunksSplitAndCheckLimits() {
		byte[] small = new byte[10];
		List<byte[]> smallChunks = RemoteProtocol.splitUploadChunks(small);
		assertEquals(1, smallChunks.size());
		assertArrayEquals(small, smallChunks.get(0));

		byte[] exact = new byte[RemoteProtocol.MAX_UPLOAD_REQUEST_BYTES];
		Arrays.fill(exact, (byte) 3);
		List<byte[]> chunks = RemoteProtocol.splitUploadChunks(exact);
		assertEquals(RemoteProtocol.MAX_UPLOAD_CHUNKS, chunks.size());
		for (byte[] chunk : chunks) {
			assertTrue(chunk.length <= RemoteProtocol.MAX_CHUNK_BYTES);
		}
		assertEquals(exact.length, chunks.stream().mapToInt(c -> c.length).sum());
		assertEquals(3, chunks.get(chunks.size() - 1)[0]);
		assertThrows(IllegalArgumentException.class,
				() -> RemoteProtocol.splitUploadChunks(new byte[RemoteProtocol.MAX_UPLOAD_REQUEST_BYTES + 1]));
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.splitUploadChunks(null));
	}

	private static byte[] editRequestBytes(String hash, String name, int flag, int length, byte[] payload) {
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		out.write(1);
		out.write(10);
		byte[] hashBytes = hash.getBytes(StandardCharsets.UTF_8);
		writeInt(out, hashBytes.length);
		out.writeBytes(hashBytes);
		byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
		writeInt(out, nameBytes.length);
		out.writeBytes(nameBytes);
		out.write(flag);
		if (length >= 0) {
			writeInt(out, length);
		}
		if (payload != null) {
			out.writeBytes(payload);
		}
		return out.toByteArray();
	}

	private static void writeInt(java.io.ByteArrayOutputStream out, int value) {
		out.write((value >>> 24) & 0xFF);
		out.write((value >>> 16) & 0xFF);
		out.write((value >>> 8) & 0xFF);
		out.write(value & 0xFF);
	}

	private static byte[] png(String payload) {
		byte[] data = payload.getBytes(StandardCharsets.UTF_8);
		byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
		byte[] png = new byte[signature.length + 25 + data.length + 12];
		System.arraycopy(signature, 0, png, 0, signature.length);
		writeInt(png, 8, 13);
		png[12] = 'I';
		png[13] = 'H';
		png[14] = 'D';
		png[15] = 'R';
		writeInt(png, 16, RemoteScreenshot.WIDTH);
		writeInt(png, 20, RemoteScreenshot.HEIGHT);
		png[24] = 8;
		png[25] = 2;
		CRC32 crc = new CRC32();
		crc.update(png, 12, 17);
		writeInt(png, 29, (int) crc.getValue());
		System.arraycopy(data, 0, png, 33, data.length);
		int iend = 33 + data.length;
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
