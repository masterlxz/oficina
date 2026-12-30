package dev.masterlxz.oficina.checkpoint.remote;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteResponseAssemblerTest {
	@Test
	void reassemblesOutOfOrderChunksAndForgetsCompletedRequest() {
		RemoteResponseAssembler assembler = new RemoteResponseAssembler();
		assembler.expect(7);
		assertTrue(assembler.isPending(7));
		assertTrue(assembler.accept(7, 1, 2, new byte[] {3, 4}).isEmpty());
		Optional<byte[]> done = assembler.accept(7, 0, 2, new byte[] {1, 2});
		assertTrue(done.isPresent());
		assertArrayEquals(new byte[] {1, 2, 3, 4}, done.get());
		assertFalse(assembler.isPending(7));
		assertTrue(assembler.accept(7, 0, 2, new byte[] {1, 2}).isEmpty());
	}

	@Test
	void ignoresUnknownRequestsAndSupportsCancelAndClear() {
		RemoteResponseAssembler assembler = new RemoteResponseAssembler();
		assertTrue(assembler.accept(99, 0, 1, new byte[] {1}).isEmpty());
		assembler.expect(1);
		assembler.cancel(1);
		assertFalse(assembler.isPending(1));
		assertTrue(assembler.accept(1, 0, 1, new byte[] {1}).isEmpty());
		assembler.expect(2);
		assembler.expect(3);
		assembler.clear();
		assertFalse(assembler.isPending(2));
		assertFalse(assembler.isPending(3));
	}

	@Test
	void rejectsMalformedChunkHeadersAndDropsRequest() {
		RemoteResponseAssembler assembler = new RemoteResponseAssembler();
		assembler.expect(1);
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(1, 0, 0, new byte[] {1}));
		assertFalse(assembler.isPending(1));

		assembler.expect(2);
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(2, 2, 2, new byte[] {1}));
		assertFalse(assembler.isPending(2));

		assembler.expect(3);
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(3, -1, 2, new byte[] {1}));
		assertFalse(assembler.isPending(3));

		assembler.expect(4);
		assertThrows(IllegalArgumentException.class,
				() -> assembler.accept(4, 0, 1, new byte[RemoteProtocol.MAX_CHUNK_BYTES + 1]));
		assertFalse(assembler.isPending(4));

		assembler.expect(5);
		assertThrows(IllegalArgumentException.class,
				() -> assembler.accept(5, 0, RemoteProtocol.MAX_CHUNKS + 1, new byte[] {1}));
		assertFalse(assembler.isPending(5));
	}

	@Test
	void rejectsDuplicateChunkOrMismatchedCount() {
		RemoteResponseAssembler assembler = new RemoteResponseAssembler();
		assembler.expect(6);
		assertTrue(assembler.accept(6, 0, 2, new byte[] {1}).isEmpty());
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(6, 0, 2, new byte[] {1}));
		assertFalse(assembler.isPending(6));

		assembler.expect(7);
		assertTrue(assembler.accept(7, 0, 2, new byte[] {1}).isEmpty());
		assertThrows(IllegalArgumentException.class, () -> assembler.accept(7, 1, 3, new byte[] {2}));
		assertFalse(assembler.isPending(7));
	}
}
