package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.Timeline;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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
		assertThrows(IllegalArgumentException.class, () -> RemoteProtocol.Kind.fromId((byte) 9));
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
}
