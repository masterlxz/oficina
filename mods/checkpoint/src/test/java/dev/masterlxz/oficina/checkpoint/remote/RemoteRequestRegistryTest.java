package dev.masterlxz.oficina.checkpoint.remote;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteRequestRegistryTest {
	@Test
	void deliversDecodedResponseOnceAndIgnoresUnknownIds() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		int id = registry.begin((response, error) -> {
			responses.add(response);
			errors.add(error);
		});
		assertTrue(registry.isPending(id));

		byte[] encoded = RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.error("You need cheats to use Checkpoints."));
		List<byte[]> chunks = RemoteProtocol.splitChunks(encoded);
		assertFalse(chunks.isEmpty());
		registry.accept(id + 100, 0, 1, new byte[] {1});
		for (int i = 0; i < chunks.size(); i++) {
			registry.accept(id, i, chunks.size(), chunks.get(i));
		}
		assertFalse(registry.isPending(id));
		assertEquals(1, responses.size());
		assertEquals("You need cheats to use Checkpoints.", responses.get(0).error());
		assertNull(errors.get(0));

		registry.accept(id, 0, chunks.size(), chunks.get(0));
		assertEquals(1, responses.size());
	}

	@Test
	void assignedRequestIdsAreUnique() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		int first = registry.begin((response, error) -> {});
		int second = registry.begin((response, error) -> {});
		assertTrue(first != second);
		assertTrue(first > 0);
		assertTrue(second > 0);
	}

	@Test
	void malformedResponseReleasesPendingCallbackWithError() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		int id = registry.begin((response, error) -> {
			responses.add(response);
			errors.add(error);
		});
		registry.accept(id, 0, 1, new byte[] {1, 2, 3});
		assertFalse(registry.isPending(id));
		assertEquals(1, responses.size());
		assertNull(responses.get(0));
		assertNotNull(errors.get(0));
	}

	@Test
	void failAndClearReleasePendingCallbacks() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<String> errors = new ArrayList<>();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		int failed = registry.begin((response, error) -> {
			responses.add(response);
			errors.add(error);
		});
		registry.fail(failed, "Could not reach the server.");
		assertFalse(registry.isPending(failed));
		assertEquals(1, responses.size());
		assertNull(responses.get(0));
		assertEquals("Could not reach the server.", errors.get(0));

		List<RemoteProtocol.Response> clearedResponses = new ArrayList<>();
		int cleared = registry.begin((response, error) -> clearedResponses.add(response));
		assertTrue(registry.isPending(cleared));
		registry.clear();
		assertFalse(registry.isPending(cleared));
		registry.accept(cleared, 0, 1, new byte[] {1});
		assertTrue(clearedResponses.isEmpty());
	}
}
