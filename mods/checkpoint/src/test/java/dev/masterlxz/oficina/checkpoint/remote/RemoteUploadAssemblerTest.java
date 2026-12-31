package dev.masterlxz.oficina.checkpoint.remote;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteUploadAssemblerTest {
	@Test
	void reassemblesChunksOutOfOrderWithinLimits() {
		RemoteUploadAssembler assembler = new RemoteUploadAssembler();
		byte[] part0 = filled(RemoteProtocol.MAX_CHUNK_BYTES, 1);
		byte[] part1 = filled(100, 2);
		assertTrue(assembler.accept(7, 1, 2, part1).isEmpty());
		assertEquals(1, assembler.pendingCount());
		Optional<byte[]> done = assembler.accept(7, 0, 2, part0);
		assertTrue(done.isPresent());
		assertEquals(RemoteProtocol.MAX_CHUNK_BYTES + 100, done.get().length);
		assertArrayEquals(part0, Arrays.copyOfRange(done.get(), 0, part0.length));
		assertArrayEquals(part1, Arrays.copyOfRange(done.get(), part0.length, done.get().length));
		assertEquals(0, assembler.pendingCount());
		assertTrue(assembler.accept(7, 0, 1, part1).isPresent());

		RemoteUploadAssembler max = new RemoteUploadAssembler();
		for (int i = 0; i < RemoteProtocol.MAX_UPLOAD_CHUNKS; i++) {
			Optional<byte[]> result = max.accept(1, i, RemoteProtocol.MAX_UPLOAD_CHUNKS,
					filled(RemoteProtocol.MAX_CHUNK_BYTES, i));
			assertEquals(i + 1 == RemoteProtocol.MAX_UPLOAD_CHUNKS, result.isPresent());
		}
		assertEquals(0, max.pendingCount());
	}

	@Test
	void rejectsMalformedChunksAndClearsPendingUpload() {
		RemoteUploadAssembler assembler = new RemoteUploadAssembler();
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(1, 0, 1, null));
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(1, 0, 1, new byte[0]));
		assertThrows(IllegalArgumentException.class,
				() -> assembler.accept(1, 0, 1, new byte[RemoteProtocol.MAX_CHUNK_BYTES + 1]));
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(1, 0, 0, new byte[] {1}));
		assertThrows(IllegalArgumentException.class,
				() -> assembler.accept(1, 0, RemoteProtocol.MAX_UPLOAD_CHUNKS + 1, new byte[] {1}));
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(1, -1, 1, new byte[] {1}));
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(1, 1, 1, new byte[] {1}));
		assertEquals(0, assembler.pendingCount());

		assertTrue(assembler.accept(2, 0, 2, new byte[] {1}).isEmpty());
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(2, 1, 3, new byte[] {2, 3}));
		assertEquals(0, assembler.pendingCount());
		assertTrue(assembler.accept(3, 0, 2, new byte[] {1}).isEmpty());
		IllegalArgumentException duplicate = assertThrows(IllegalArgumentException.class,
				() -> assembler.accept(3, 0, 2, new byte[] {1}));
		assertEquals("Duplicate chunk.", duplicate.getMessage());
		assertEquals(0, assembler.pendingCount());
		assertTrue(assembler.accept(4, 0, 1, new byte[] {9}).isPresent());
	}

	@Test
	void boundsPendingUploadsEvictsOldestAndSupportsCancelAndClear() {
		RemoteUploadAssembler assembler = new RemoteUploadAssembler();
		for (int id = 1; id <= RemoteUploadAssembler.MAX_PENDING; id++) {
			assertTrue(assembler.accept(id, 0, 2, new byte[] {1}).isEmpty());
		}
		assertEquals(RemoteUploadAssembler.MAX_PENDING, assembler.pendingCount());
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(99, 0, 0, new byte[] {1}));
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(99, 2, 2, new byte[] {1}));
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(99, -1, 2, new byte[] {1}));
		assertThrows(IllegalArgumentException.class,
				() -> assembler.accept(99, 0, 1, new byte[RemoteProtocol.MAX_CHUNK_BYTES + 1]));
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(99, 0, 2, null));
		assertEquals(RemoteUploadAssembler.MAX_PENDING, assembler.pendingCount());
		assertTrue(assembler.accept(99, 0, 2, new byte[] {1}).isEmpty());
		assertEquals(RemoteUploadAssembler.MAX_PENDING, assembler.pendingCount());
		assertTrue(assembler.accept(1, 0, 2, new byte[] {7}).isEmpty());
		assertEquals(RemoteUploadAssembler.MAX_PENDING, assembler.pendingCount());
		assembler.cancel(99);
		assertEquals(RemoteUploadAssembler.MAX_PENDING - 1, assembler.pendingCount());
		assembler.clear();
		assertEquals(0, assembler.pendingCount());
	}

	@Test
	void pendingUploadsExpireAfterIdleTimeout() {
		AtomicLong now = new AtomicLong(0);
		RemoteUploadAssembler assembler = new RemoteUploadAssembler(now::get,
				RemoteUploadAssembler.PENDING_TIMEOUT_NANOS);
		assertTrue(assembler.accept(1, 0, 2, new byte[] {1}).isEmpty());
		now.set(RemoteUploadAssembler.PENDING_TIMEOUT_NANOS - 1);
		assertTrue(assembler.accept(2, 0, 1, new byte[] {2}).isPresent());
		assertEquals(1, assembler.pendingCount());
		now.set(RemoteUploadAssembler.PENDING_TIMEOUT_NANOS);
		assertTrue(assembler.accept(3, 0, 1, new byte[] {3}).isPresent());
		assertEquals(0, assembler.pendingCount());
	}

	private static byte[] filled(int length, int value) {
		byte[] bytes = new byte[length];
		Arrays.fill(bytes, (byte) value);
		return bytes;
	}
}
