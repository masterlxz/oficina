package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.Timeline;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteCheckpointServiceTest {
	@TempDir
	Path root;
	Path worldDir;

	@BeforeEach
	void setUp() throws Exception {
		worldDir = Files.createDirectories(root.resolve("world"));
		write(worldDir.resolve("level.dat"), "base");
	}

	@Test
	void listReturnsTimelinesCheckpointsAndMainTopForOp() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		assertTrue(store.saveCheckpoint("Later").isPresent());
		store.restoreCheckpoint("Base");

		RemoteProtocol.Response main = requestList(worldDir, "main", () -> {});
		assertTrue(main.ok());
		assertEquals(RemoteProtocol.Kind.LIST, main.kind());
		assertEquals(List.of("Main", "Timeline 1"),
				main.timelines().stream().map(Timeline::name).toList());
		assertEquals(List.of("Base"),
				main.checkpoints().stream().map(Checkpoint::message).toList());
		assertEquals(baseHash, main.mainTopHash());

		RemoteProtocol.Response side = requestList(worldDir, "t1", () -> {});
		assertTrue(side.ok());
		assertEquals(List.of("Later", "Base"),
				side.checkpoints().stream().map(Checkpoint::message).toList());
		assertEquals(baseHash, side.mainTopHash());
	}

	@Test
	void listFallsBackToMainForUnknownTimeline() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		store.saveCheckpoint("Later").orElseThrow();

		RemoteProtocol.Response response = requestList(worldDir, "t99", () -> {});
		assertTrue(response.ok());
		assertEquals(List.of("Later", "Base"),
				response.checkpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void nonOpListAndSaveAreDeniedWithoutSideEffects() throws Exception {
		AtomicInteger saves = new AtomicInteger();
		RemoteProtocol.Response list = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.LIST, "main"),
				true, false, worldDir, saves::incrementAndGet));
		assertFalse(list.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, list.error());
		assertEquals(0, saves.get());

		RemoteProtocol.Response save = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "Before"),
				true, false, worldDir, saves::incrementAndGet));
		assertFalse(save.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, save.error());
		assertEquals(0, saves.get());
		assertFalse(Files.exists(worldDir.resolve(".git")));
	}

	@Test
	void integratedServerRequestIsIgnoredWithoutTouchingWorld() {
		AtomicInteger saves = new AtomicInteger();
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "Before"),
				false, true, worldDir, saves::incrementAndGet));
		assertEquals(0, saves.get());
		assertFalse(Files.exists(worldDir.resolve(".git")));
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.LIST, "main"),
				false, true, worldDir, saves::incrementAndGet));
	}

	@Test
	void opSaveSavesWorldThenCommitsAndSecondSaveReportsNoChange() throws Exception {
		AtomicInteger saves = new AtomicInteger();
		RemoteProtocol.Response saved = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "Before the house"),
				true, true, worldDir, () -> {
					saves.incrementAndGet();
					write(worldDir.resolve("level.dat"), "saved by server");
				}));
		assertTrue(saved.ok());
		assertEquals(RemoteProtocol.Kind.SAVE, saved.kind());
		assertNotNull(saved.saveHash());
		assertFalse(saved.saveHash().isEmpty());
		assertEquals(1, saves.get());
		assertEquals("saved by server", read(worldDir.resolve("level.dat")));

		CheckpointStore store = new CheckpointStore(worldDir);
		assertEquals("Before the house", store.listCheckpoints().get(0).message());
		assertEquals(saved.saveHash(), store.listCheckpoints().get(0).hash());
		assertTrue(store.saveCheckpoint("Probe").isEmpty());
		assertEquals(1, store.listCheckpoints().size());

		RemoteProtocol.Response unchanged = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "Again"),
				true, true, worldDir, () -> {}));
		assertTrue(unchanged.ok());
		assertNull(unchanged.saveHash());
		assertEquals(1, store.listCheckpoints().size());
	}

	@Test
	void invalidNamesAreRejectedBeforeSavingWorldOrCreatingRepo() throws Exception {
		List<String> invalidNames = List.of("", "   ", "line\nbreak", "bad \u00a7 name", "A".repeat(201));
		for (String bad : invalidNames) {
			String expected;
			try {
				CheckpointStore.validateName(bad);
				throw new AssertionError("expected invalid name: " + bad);
			} catch (IllegalArgumentException e) {
				expected = CheckpointText.cleanDisplay(e.getMessage().replace("\u00a7", "section sign"));
			}
			AtomicInteger saves = new AtomicInteger();
			RemoteProtocol.Response response = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
					RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, bad),
					true, true, worldDir, saves::incrementAndGet));
			assertFalse(response.ok(), bad);
			assertEquals(expected, response.error(), bad);
			assertEquals(0, saves.get(), bad);
		}
		assertFalse(Files.exists(worldDir.resolve(".git")));
	}

	@Test
	void malformedRequestIsIgnoredAndStoreFailureBecomesErrorResponse() throws Exception {
		assertNull(RemoteCheckpointService.handleRequest(new byte[] {1, 2, 3}, true, true, worldDir, () -> {}));
		assertNull(RemoteCheckpointService.handleRequest(new byte[0], true, true, worldDir, () -> {}));

		Files.writeString(worldDir.resolve(".git"), "not a directory", StandardCharsets.UTF_8);
		RemoteProtocol.Response broken = requestList(worldDir, "main", () -> {});
		assertFalse(broken.ok());
		assertNotNull(broken.error());
		assertEquals(CheckpointText.error(null), broken.error());
		assertFalse(broken.error().contains(worldDir.toString()));

		AtomicInteger saves = new AtomicInteger();
		RemoteProtocol.Response brokenSave = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "Before"),
						true, true, worldDir, saves::incrementAndGet));
		assertFalse(brokenSave.ok());
		assertEquals(CheckpointText.error(null), brokenSave.error());
		assertFalse(brokenSave.error().contains(worldDir.toString()));
		assertEquals(1, saves.get());
	}

	@Test
	void oversizedListResponseBecomesFriendlyError() {
		List<Checkpoint> many = new ArrayList<>();
		String message = "A".repeat(200);
		for (int i = 0; i < 6000; i++) {
			many.add(new Checkpoint(String.format("%040x", i), "2026-12-30T12:00:00Z", message));
		}
		RemoteProtocol.Response huge = RemoteProtocol.Response.list(
				List.of(new Timeline("main", "Main", true)), many, null);
		RemoteProtocol.Response error = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.encodeOrTooLarge(huge));
		assertFalse(error.ok());
		assertEquals(RemoteCheckpointService.TOO_LARGE, error.error());
	}

	private static RemoteProtocol.Response requestList(Path worldDir, String timeline, Runnable saveWorld) {
		byte[] response = RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.LIST, timeline),
				true, true, worldDir, saveWorld);
		assertNotNull(response);
		return RemoteProtocol.decodeResponse(response);
	}

	private static void write(Path path, String content) {
		try {
			Files.createDirectories(path.getParent());
			Files.writeString(path, content, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	private static String read(Path path) throws IOException {
		return Files.readString(path, StandardCharsets.UTF_8);
	}
}
