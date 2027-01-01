package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.RemoteScreenshot;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteRequestRegistryTest {
	@Test
	void deliversDecodedResponseOnceAndIgnoresUnknownIds() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		int id = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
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
		int first = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {});
		int second = registry.begin(RemoteProtocol.Kind.SAVE, (response, error) -> {});
		assertTrue(first != second);
		assertTrue(first > 0);
		assertTrue(second > 0);
	}

	@Test
	void rejectsResponseWhoseKindDiffersFromRequest() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		int id = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
			responses.add(response);
			errors.add(error);
		});
		byte[] encoded = RemoteProtocol.encodeResponse(RemoteProtocol.Response.save("abc"));
		List<byte[]> chunks = RemoteProtocol.splitChunks(encoded);
		for (int i = 0; i < chunks.size(); i++) {
			registry.accept(id, i, chunks.size(), chunks.get(i));
		}
		assertFalse(registry.isPending(id));
		assertEquals(1, responses.size());
		assertNull(responses.get(0));
		assertEquals(CheckpointText.error(null), errors.get(0));
	}

	@Test
	void malformedResponseReleasesPendingCallbackWithError() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		int id = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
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
	void callbackExceptionIsNotSwallowedAndPendingIsAlreadyGone() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		int id = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
			throw new IllegalStateException("callback failed");
		});
		byte[] encoded = RemoteProtocol.encodeResponse(RemoteProtocol.Response.error("x"));
		List<byte[]> chunks = RemoteProtocol.splitChunks(encoded);
		IllegalStateException error = assertThrows(IllegalStateException.class,
				() -> registry.accept(id, 0, chunks.size(), chunks.get(0)));
		assertEquals("callback failed", error.getMessage());
		assertFalse(registry.isPending(id));
	}

	@Test
	void failCancelAndClearReleasePendingCallbacks() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<String> errors = new ArrayList<>();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		int failed = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
			responses.add(response);
			errors.add(error);
		});
		registry.fail(failed, "Could not reach the server.");
		assertFalse(registry.isPending(failed));
		assertEquals(1, responses.size());
		assertNull(responses.get(0));
		assertEquals("Could not reach the server.", errors.get(0));

		List<RemoteProtocol.Response> cancelledResponses = new ArrayList<>();
		int cancelled = registry.begin(RemoteProtocol.Kind.LIST,
				(response, error) -> cancelledResponses.add(response));
		assertTrue(registry.isPending(cancelled));
		registry.cancel(cancelled);
		assertFalse(registry.isPending(cancelled));
		registry.accept(cancelled, 0, 1, new byte[] {1});
		assertTrue(cancelledResponses.isEmpty());

		List<RemoteProtocol.Response> clearedResponses = new ArrayList<>();
		int cleared = registry.begin(RemoteProtocol.Kind.LIST,
				(response, error) -> clearedResponses.add(response));
		assertTrue(registry.isPending(cleared));
		registry.clear();
		assertFalse(registry.isPending(cleared));
		registry.accept(cleared, 0, 1, new byte[] {1});
		assertTrue(clearedResponses.isEmpty());
	}

	@Test
	void expiresTimedOutRequestsOnTickAndIgnoresLateChunks() {
		AtomicLong now = new AtomicLong(1000);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get, 100);
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		int id = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
			responses.add(response);
			errors.add(error);
		});
		now.set(1099);
		registry.expire();
		assertTrue(registry.isPending(id));
		assertTrue(responses.isEmpty());
		now.set(1100);
		registry.expire();
		assertFalse(registry.isPending(id));
		assertEquals(1, responses.size());
		assertNull(responses.get(0));
		assertEquals(CheckpointText.error(null), errors.get(0));
		registry.accept(id, 0, 1, new byte[] {1});
		assertEquals(1, responses.size());
	}

	@Test
	void evictsOldestPendingWhenPendingCapIsReachedAndIgnoresItsLateChunks() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<String> errors = new ArrayList<>();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		int first = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
			if (response != null) {
				responses.add(response);
			}
			errors.add(error);
		});
		for (int i = 1; i < RemoteRequestRegistry.MAX_PENDING; i++) {
			registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {});
		}
		assertTrue(registry.isPending(first));
		assertTrue(errors.isEmpty());
		int newest = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {});
		assertFalse(registry.isPending(first));
		assertEquals(List.of(CheckpointText.error(null)), errors);
		assertTrue(registry.isPending(newest));
		assertEquals(RemoteRequestRegistry.MAX_PENDING, registry.pendingCount());
		registry.accept(first, 0, 1, new byte[] {1});
		assertTrue(responses.isEmpty());
		assertEquals(List.of(CheckpointText.error(null)), errors);
	}

	@Test
	void evictionCallbackCanStartAnotherRequestWithoutExceedingCap() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<String> errors = new ArrayList<>();
		int[] nested = new int[] {-1};
		int first = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
			errors.add(error);
			nested[0] = registry.begin(RemoteProtocol.Kind.LIST, (nestedResponse, nestedError) -> {});
		});
		for (int i = 1; i < RemoteRequestRegistry.MAX_PENDING; i++) {
			registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {});
		}
		int newest = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {});
		assertFalse(registry.isPending(first));
		assertEquals(1, errors.size());
		assertTrue(registry.isPending(nested[0]));
		assertTrue(registry.isPending(newest));
		assertEquals(RemoteRequestRegistry.MAX_PENDING, registry.pendingCount());
	}

	@Test
	void goBackAndSwitchRequestsExpireLikeListRequests() {
		AtomicLong now = new AtomicLong(0);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get, 100, 0);
		List<String> errors = new ArrayList<>();
		int goBack = registry.begin(RemoteProtocol.Kind.GO_BACK, (response, error) -> errors.add(error));
		int switchTimeline = registry.begin(RemoteProtocol.Kind.SWITCH, (response, error) -> errors.add(error));
		now.set(99);
		registry.expire();
		assertTrue(registry.isPending(goBack));
		assertTrue(registry.isPending(switchTimeline));
		assertTrue(errors.isEmpty());
		now.set(100);
		registry.expire();
		assertFalse(registry.isPending(goBack));
		assertFalse(registry.isPending(switchTimeline));
		assertEquals(List.of(CheckpointText.error(null), CheckpointText.error(null)), errors);
	}

	@Test
	void capabilityRequestsExpireAtShortTimeoutQuickly() {
		assertEquals(5_000_000_000L, RemoteRequestRegistry.CAPABILITY_TIMEOUT_NANOS);
		AtomicLong now = new AtomicLong(0);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get,
				RemoteRequestRegistry.LIST_TIMEOUT_NANOS, 0);
		List<String> errors = new ArrayList<>();
		int capability = registry.begin(RemoteProtocol.Kind.CAPABILITY, (response, error) -> errors.add(error));
		int list = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> errors.add(error));
		now.set(RemoteRequestRegistry.CAPABILITY_TIMEOUT_NANOS - 1);
		registry.expire();
		assertTrue(registry.isPending(capability));
		assertTrue(registry.isPending(list));
		assertTrue(errors.isEmpty());
		now.set(RemoteRequestRegistry.CAPABILITY_TIMEOUT_NANOS);
		registry.expire();
		assertFalse(registry.isPending(capability));
		assertTrue(registry.isPending(list));
		assertEquals(List.of(CheckpointText.error(null)), errors);
	}

	@Test
	void capabilityStillExpiresWhenListTimeoutIsDisabled() {
		AtomicLong now = new AtomicLong(0);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get, 0);
		List<String> errors = new ArrayList<>();
		int capability = registry.begin(RemoteProtocol.Kind.CAPABILITY, (response, error) -> errors.add(error));
		int list = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> errors.add(error));
		now.set(RemoteRequestRegistry.CAPABILITY_TIMEOUT_NANOS);
		registry.expire();
		assertFalse(registry.isPending(capability));
		assertTrue(registry.isPending(list));
		assertEquals(List.of(CheckpointText.error(null)), errors);
	}

	@Test
	void deliversCapabilityResponsesAndRejectsDifferentKind() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		int allowed = registry.begin(RemoteProtocol.Kind.CAPABILITY, (response, error) -> {
			responses.add(response);
			errors.add(error);
		});
		List<byte[]> allowedChunks = RemoteProtocol.splitChunks(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.capability(true, 3)));
		for (int i = 0; i < allowedChunks.size(); i++) {
			registry.accept(allowed, i, allowedChunks.size(), allowedChunks.get(i));
		}
		assertEquals(1, responses.size());
		assertTrue(responses.get(0).ok());
		assertTrue(responses.get(0).allowed());
		assertEquals(3, responses.get(0).features());
		assertEquals(RemoteProtocol.Kind.CAPABILITY, responses.get(0).kind());
		assertNull(errors.get(0));

		List<RemoteProtocol.Response> deniedResponses = new ArrayList<>();
		int denied = registry.begin(RemoteProtocol.Kind.CAPABILITY, (response, error) -> deniedResponses.add(response));
		List<byte[]> deniedChunks = RemoteProtocol.splitChunks(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.capability(false, 0)));
		for (int i = 0; i < deniedChunks.size(); i++) {
			registry.accept(denied, i, deniedChunks.size(), deniedChunks.get(i));
		}
		assertEquals(1, deniedResponses.size());
		assertTrue(deniedResponses.get(0).ok());
		assertFalse(deniedResponses.get(0).allowed());

		List<String> mismatchErrors = new ArrayList<>();
		int mismatch = registry.begin(RemoteProtocol.Kind.CAPABILITY, (response, error) -> mismatchErrors.add(error));
		List<byte[]> saveChunks = RemoteProtocol.splitChunks(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.save("abc")));
		for (int i = 0; i < saveChunks.size(); i++) {
			registry.accept(mismatch, i, saveChunks.size(), saveChunks.get(i));
		}
		assertEquals(List.of(CheckpointText.error(null)), mismatchErrors);
	}

	@Test
	void deliversScheduledActionResultForGoBack() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<RemoteProtocol.Response> responses = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		int id = registry.begin(RemoteProtocol.Kind.GO_BACK, (response, error) -> {
			responses.add(response);
			errors.add(error);
		});
		byte[] encoded = RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.GO_BACK));
		List<byte[]> chunks = RemoteProtocol.splitChunks(encoded);
		for (int i = 0; i < chunks.size(); i++) {
			registry.accept(id, i, chunks.size(), chunks.get(i));
		}
		assertFalse(registry.isPending(id));
		assertEquals(1, responses.size());
		assertTrue(responses.get(0).ok());
		assertEquals(RemoteProtocol.Kind.GO_BACK, responses.get(0).kind());
		assertNull(errors.get(0));
	}

	@Test
	void renameAndDeleteRequestsExpireLikeListRequests() {
		AtomicLong now = new AtomicLong(0);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get, 100, 0);
		List<String> errors = new ArrayList<>();
		int rename = registry.begin(RemoteProtocol.Kind.RENAME, (response, error) -> errors.add(error));
		int delete = registry.begin(RemoteProtocol.Kind.DELETE, (response, error) -> errors.add(error));
		now.set(99);
		registry.expire();
		assertTrue(registry.isPending(rename));
		assertTrue(registry.isPending(delete));
		assertTrue(errors.isEmpty());
		now.set(100);
		registry.expire();
		assertFalse(registry.isPending(rename));
		assertFalse(registry.isPending(delete));
		assertEquals(List.of(CheckpointText.error(null), CheckpointText.error(null)), errors);
	}

	@Test
	void editRequestsExpireLikeListRequestsWhileSaveScreenshotDoesNot() {
		AtomicLong now = new AtomicLong(0);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get, 100, 0);
		List<String> errors = new ArrayList<>();
		int edit = registry.begin(RemoteProtocol.Kind.EDIT, (response, error) -> errors.add(error));
		int saveScreenshot = registry.begin(RemoteProtocol.Kind.SAVE_SCREENSHOT,
				(response, error) -> errors.add(error));
		now.set(99);
		registry.expire();
		assertTrue(registry.isPending(edit));
		assertTrue(registry.isPending(saveScreenshot));
		assertTrue(errors.isEmpty());
		now.set(100);
		registry.expire();
		assertFalse(registry.isPending(edit));
		assertTrue(registry.isPending(saveScreenshot));
		assertEquals(List.of(CheckpointText.error(null)), errors);
		registry.cancel(saveScreenshot);
	}

	@Test
	void deliversActionResultsForRenameAndDelete() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<RemoteProtocol.Response> renameResponses = new ArrayList<>();
		List<String> renameErrors = new ArrayList<>();
		int rename = registry.begin(RemoteProtocol.Kind.RENAME, (response, error) -> {
			renameResponses.add(response);
			renameErrors.add(error);
		});
		List<byte[]> renameChunks = RemoteProtocol.splitChunks(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.renamed()));
		for (int i = 0; i < renameChunks.size(); i++) {
			registry.accept(rename, i, renameChunks.size(), renameChunks.get(i));
		}
		assertEquals(1, renameResponses.size());
		assertTrue(renameResponses.get(0).ok());
		assertEquals(RemoteProtocol.Kind.RENAME, renameResponses.get(0).kind());
		assertNull(renameErrors.get(0));

		List<RemoteProtocol.Response> deleteResponses = new ArrayList<>();
		List<String> deleteErrors = new ArrayList<>();
		int delete = registry.begin(RemoteProtocol.Kind.DELETE, (response, error) -> {
			deleteResponses.add(response);
			deleteErrors.add(error);
		});
		List<byte[]> deleteChunks = RemoteProtocol.splitChunks(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.deleted(2, true)));
		for (int i = 0; i < deleteChunks.size(); i++) {
			registry.accept(delete, i, deleteChunks.size(), deleteChunks.get(i));
		}
		assertEquals(1, deleteResponses.size());
		assertTrue(deleteResponses.get(0).ok());
		assertEquals(RemoteProtocol.Kind.DELETE, deleteResponses.get(0).kind());
		assertEquals(2, deleteResponses.get(0).deletedCount());
		assertTrue(deleteResponses.get(0).emptied());
		assertNull(deleteErrors.get(0));
	}

	@Test
	void renameRequestRejectsDeleteResponseKind() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<String> errors = new ArrayList<>();
		int rename = registry.begin(RemoteProtocol.Kind.RENAME, (response, error) -> errors.add(error));
		List<byte[]> chunks = RemoteProtocol.splitChunks(
				RemoteProtocol.encodeResponse(RemoteProtocol.Response.deleted(1, false)));
		for (int i = 0; i < chunks.size(); i++) {
			registry.accept(rename, i, chunks.size(), chunks.get(i));
		}
		assertFalse(registry.isPending(rename));
		assertEquals(List.of(CheckpointText.error(null)), errors);
	}

	@Test
	void goBackRequestRejectsDifferentResponseKind() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<String> errors = new ArrayList<>();
		int id = registry.begin(RemoteProtocol.Kind.GO_BACK, (response, error) -> errors.add(error));
		byte[] encoded = RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.SWITCH));
		List<byte[]> chunks = RemoteProtocol.splitChunks(encoded);
		for (int i = 0; i < chunks.size(); i++) {
			registry.accept(id, i, chunks.size(), chunks.get(i));
		}
		assertFalse(registry.isPending(id));
		assertEquals(List.of(CheckpointText.error(null)), errors);
	}

	@Test
	void saveRequestsDoNotExpireByDefaultButListRequestsDo() {
		AtomicLong now = new AtomicLong(0);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get, 100, 0);
		List<String> listErrors = new ArrayList<>();
		List<String> saveErrors = new ArrayList<>();
		int list = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> listErrors.add(error));
		int save = registry.begin(RemoteProtocol.Kind.SAVE, (response, error) -> saveErrors.add(error));
		now.set(10000);
		registry.expire();
		assertFalse(registry.isPending(list));
		assertEquals(List.of(CheckpointText.error(null)), listErrors);
		assertTrue(registry.isPending(save));
		assertTrue(saveErrors.isEmpty());
	}

	@Test
	void negativeNanoTimeClockStillExpiresListRequests() {
		AtomicLong now = new AtomicLong(-100);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get, 100);
		List<String> errors = new ArrayList<>();
		int id = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> errors.add(error));
		now.set(-1);
		registry.expire();
		assertTrue(registry.isPending(id));
		assertTrue(errors.isEmpty());
		now.set(0);
		registry.expire();
		assertFalse(registry.isPending(id));
		assertEquals(List.of(CheckpointText.error(null)), errors);
	}

	@Test
	void evictionCallbackExceptionRollsBackNewRequestAndPropagates() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		int first = registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
			throw new IllegalStateException("evicted callback failed");
		});
		for (int i = 1; i < RemoteRequestRegistry.MAX_PENDING; i++) {
			registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {});
		}
		IllegalStateException failure = assertThrows(IllegalStateException.class,
				() -> registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {}));
		assertEquals("evicted callback failed", failure.getMessage());
		assertFalse(registry.isPending(first));
		assertEquals(RemoteRequestRegistry.MAX_PENDING - 1, registry.pendingCount());
	}

	@Test
	void expireProcessesEveryExpiredCallbackEvenIfOneThrows() {
		AtomicLong now = new AtomicLong(0);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get, 100);
		List<String> errors = new ArrayList<>();
		registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> {
			throw new IllegalStateException("boom");
		});
		registry.begin(RemoteProtocol.Kind.LIST, (response, error) -> errors.add(error));
		now.set(100);
		IllegalStateException failure = assertThrows(IllegalStateException.class, registry::expire);
		assertEquals("boom", failure.getMessage());
		assertEquals(List.of(CheckpointText.error(null)), errors);
		assertEquals(0, registry.pendingCount());
	}

	@Test
	void saveScreenshotAndThumbnailsDeliverAndHaveExpectedTimeouts() {
		AtomicLong now = new AtomicLong(0);
		RemoteRequestRegistry registry = new RemoteRequestRegistry(now::get, 100, 0);
		List<String> errors = new ArrayList<>();
		int saveScreenshot = registry.begin(RemoteProtocol.Kind.SAVE_SCREENSHOT,
				(response, error) -> errors.add(error));
		int thumbnails = registry.begin(RemoteProtocol.Kind.THUMBNAILS,
				(response, error) -> errors.add(error));
		now.set(100);
		registry.expire();
		assertTrue(registry.isPending(saveScreenshot));
		assertFalse(registry.isPending(thumbnails));
		assertEquals(List.of(CheckpointText.error(null)), errors);
		registry.cancel(saveScreenshot);
	}

	@Test
	void deliversSaveScreenshotAndThumbnailsResponsesAndRejectsWrongKind() {
		RemoteRequestRegistry registry = new RemoteRequestRegistry();
		List<RemoteProtocol.Response> saveResponses = new ArrayList<>();
		List<String> saveErrors = new ArrayList<>();
		int save = registry.begin(RemoteProtocol.Kind.SAVE_SCREENSHOT, (response, error) -> {
			saveResponses.add(response);
			saveErrors.add(error);
		});
		List<byte[]> saveChunks = RemoteProtocol.splitChunks(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.saveWithScreenshot("abc", "The checkpoint screenshot is too big.")));
		for (int i = 0; i < saveChunks.size(); i++) {
			registry.accept(save, i, saveChunks.size(), saveChunks.get(i));
		}
		assertEquals(1, saveResponses.size());
		assertTrue(saveResponses.get(0).ok());
		assertEquals(RemoteProtocol.Kind.SAVE_SCREENSHOT, saveResponses.get(0).kind());
		assertEquals("abc", saveResponses.get(0).saveHash());
		assertEquals("The checkpoint screenshot is too big.", saveResponses.get(0).screenshotError());
		assertNull(saveErrors.get(0));

		List<RemoteProtocol.Response> thumbResponses = new ArrayList<>();
		int thumbs = registry.begin(RemoteProtocol.Kind.THUMBNAILS,
				(response, error) -> thumbResponses.add(response));
		List<byte[]> thumbChunks = RemoteProtocol.splitChunks(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.thumbnails(
						List.of(new RemoteProtocol.Thumbnail("abc", png())))));
		for (int i = 0; i < thumbChunks.size(); i++) {
			registry.accept(thumbs, i, thumbChunks.size(), thumbChunks.get(i));
		}
		assertEquals(1, thumbResponses.size());
		assertEquals(RemoteProtocol.Kind.THUMBNAILS, thumbResponses.get(0).kind());
		assertEquals(1, thumbResponses.get(0).thumbnails().size());

		List<String> mismatchErrors = new ArrayList<>();
		int mismatch = registry.begin(RemoteProtocol.Kind.THUMBNAILS,
				(response, error) -> mismatchErrors.add(error));
		List<byte[]> mismatchChunks = RemoteProtocol.splitChunks(RemoteProtocol.encodeResponse(
				RemoteProtocol.Response.saveWithScreenshot("abc", null)));
		for (int i = 0; i < mismatchChunks.size(); i++) {
			registry.accept(mismatch, i, mismatchChunks.size(), mismatchChunks.get(i));
		}
		assertEquals(List.of(CheckpointText.error(null)), mismatchErrors);
	}

	private static byte[] png() {
		byte[] data = "x".getBytes(StandardCharsets.UTF_8);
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
