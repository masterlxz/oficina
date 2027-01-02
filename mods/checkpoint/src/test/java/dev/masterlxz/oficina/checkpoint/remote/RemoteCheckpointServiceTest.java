package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.PendingRestore;
import dev.masterlxz.oficina.checkpoint.PendingRestoreApplier;
import dev.masterlxz.oficina.checkpoint.RemoteScreenshot;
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
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteCheckpointServiceTest {
	@TempDir
	Path root;
	Path worldDir;
	Path pendingFile;

	@BeforeEach
	void setUp() throws Exception {
		worldDir = Files.createDirectories(root.resolve("world"));
		pendingFile = PendingRestore.path(root.resolve("server"));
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
				true, false, worldDir, pendingFile, saves::incrementAndGet));
		assertFalse(list.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, list.error());
		assertEquals(0, saves.get());

		RemoteProtocol.Response save = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "Before"),
				true, false, worldDir, pendingFile, saves::incrementAndGet));
		assertFalse(save.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, save.error());
		assertEquals(0, saves.get());
		assertFalse(Files.exists(worldDir.resolve(".git")));
	}

	@Test
	void nonOpGoBackAndSwitchAreDeniedWithoutSideEffects() throws Exception {
		createSideTimeline(worldDir);
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.listCheckpoints().get(0).hash();
		write(worldDir.resolve("level.dat"), "unsaved");
		PendingRestore.write(pendingFile, PendingRestore.restore(baseHash));

		RemoteProtocol.Response goBack = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.GO_BACK, baseHash),
				true, false, worldDir, pendingFile, () -> {}));
		RemoteProtocol.Response switchTimeline = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SWITCH, "t1"),
						true, false, worldDir, pendingFile, () -> {}));

		assertFalse(goBack.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, goBack.error());
		assertFalse(switchTimeline.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, switchTimeline.error());
		assertEquals(Optional.of(PendingRestore.restore(baseHash)), PendingRestore.read(pendingFile));
		assertEquals("unsaved", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("Main", "Timeline 1"),
				store.listTimelines().stream().map(Timeline::name).toList());
	}

	@Test
	void capabilityReportsAllowedAndFeaturesWithoutSideEffects() throws Exception {
		AtomicInteger saves = new AtomicInteger();
		RemoteProtocol.Response op = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.CAPABILITY, ""),
						true, true, worldDir, pendingFile, saves::incrementAndGet));
		assertNotNull(op);
		assertTrue(op.ok());
		assertNull(op.error());
		assertEquals(RemoteProtocol.Kind.CAPABILITY, op.kind());
		assertTrue(op.allowed());
		assertEquals(RemoteCheckpointService.FEATURES, op.features());
		assertEquals(7, RemoteCheckpointService.FEATURES);
		assertEquals(1, RemoteProtocol.FEATURE_THUMBNAILS);
		assertEquals(2, RemoteProtocol.FEATURE_SCREENSHOT);
		assertEquals(4, RemoteProtocol.FEATURE_EDIT);

		RemoteProtocol.Response nonOp = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.CAPABILITY, ""),
						true, false, worldDir, pendingFile, saves::incrementAndGet));
		assertNotNull(nonOp);
		assertTrue(nonOp.ok());
		assertNull(nonOp.error());
		assertEquals(RemoteProtocol.Kind.CAPABILITY, nonOp.kind());
		assertFalse(nonOp.allowed());
		assertEquals(RemoteCheckpointService.FEATURES, nonOp.features());

		assertEquals(0, saves.get());
		assertFalse(Files.exists(worldDir.resolve(".git")));
		assertFalse(Files.exists(pendingFile));
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.CAPABILITY, ""),
				false, true, worldDir, pendingFile, saves::incrementAndGet));
	}

	@Test
	void integratedServerRequestIsIgnoredWithoutTouchingWorld() {
		AtomicInteger saves = new AtomicInteger();
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "Before"),
				false, true, worldDir, pendingFile, saves::incrementAndGet));
		assertEquals(0, saves.get());
		assertFalse(Files.exists(worldDir.resolve(".git")));
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.LIST, "main"),
				false, true, worldDir, pendingFile, saves::incrementAndGet));
	}

	@Test
	void integratedServerIgnoresGoBackAndSwitch() throws Exception {
		createSideTimeline(worldDir);
		String baseHash = new CheckpointStore(worldDir).listCheckpoints().get(0).hash();
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.GO_BACK, baseHash),
				false, true, worldDir, pendingFile, () -> {}));
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SWITCH, "t1"),
				false, true, worldDir, pendingFile, () -> {}));
		assertFalse(Files.exists(pendingFile));
	}

	@Test
	void opSaveSavesWorldThenCommitsAndSecondSaveReportsNoChange() throws Exception {
		AtomicInteger saves = new AtomicInteger();
		RemoteProtocol.Response saved = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE, "Before the house"),
				true, true, worldDir, pendingFile, () -> {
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
				true, true, worldDir, pendingFile, () -> {}));
		assertTrue(unchanged.ok());
		assertNull(unchanged.saveHash());
		assertEquals(1, store.listCheckpoints().size());
	}

	@Test
	void opGoBackSchedulesPendingRestoreWithoutTouchingWorld() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		String laterHash = store.saveCheckpoint("Later").orElseThrow();
		write(worldDir.resolve("level.dat"), "unsaved");

		RemoteProtocol.Response response = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.GO_BACK, baseHash),
				true, true, worldDir, pendingFile, () -> {}));

		assertTrue(response.ok());
		assertNull(response.error());
		assertEquals(RemoteProtocol.Kind.GO_BACK, response.kind());
		assertEquals(Optional.of(PendingRestore.restore(baseHash)), PendingRestore.read(pendingFile));
		assertEquals("unsaved", read(worldDir.resolve("level.dat")));
		assertEquals(List.of(laterHash, baseHash),
				store.listCheckpoints().stream().map(Checkpoint::hash).toList());
		assertEquals(List.of("Main"),
				store.listTimelines().stream().map(Timeline::name).toList());
	}

	@Test
	void opGoBackSchedulesAndAppliesPendingRestoreInSha256World() throws Exception {
		Path sha256World = createSha256World();
		CheckpointStore store = new CheckpointStore(sha256World);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		assertEquals(64, baseHash.length());
		write(sha256World.resolve("level.dat"), "later");
		String laterHash = store.saveCheckpoint("Later").orElseThrow();
		assertEquals(64, laterHash.length());
		write(sha256World.resolve("level.dat"), "unsaved");

		RemoteProtocol.Response response = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.GO_BACK, baseHash),
				true, true, sha256World, pendingFile, () -> {}));

		assertTrue(response.ok());
		assertNull(response.error());
		assertEquals(RemoteProtocol.Kind.GO_BACK, response.kind());
		assertEquals(Optional.of(PendingRestore.restore(baseHash)), PendingRestore.read(pendingFile));
		assertEquals("unsaved", read(sha256World.resolve("level.dat")));

		Optional<PendingRestoreApplier.Applied> applied = PendingRestoreApplier.apply(sha256World, pendingFile);
		assertTrue(applied.isPresent());
		assertEquals(PendingRestore.Action.RESTORE, applied.get().pending().action());
		assertEquals("Base", applied.get().result().target().message());
		assertEquals("base", read(sha256World.resolve("level.dat")));
		assertFalse(Files.exists(pendingFile));
		assertEquals(List.of("Base"), new CheckpointStore(sha256World).listCheckpoints().stream()
				.map(Checkpoint::message).toList());
	}

	@Test
	void opGoBackRejectsInvalidOrNonMainHashesWithoutWritingPending() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		String laterHash = store.saveCheckpoint("Later").orElseThrow();
		store.restoreCheckpoint("Base");
		String hexName = "c".repeat(40);
		write(worldDir.resolve("level.dat"), "named");
		store.saveCheckpoint(hexName).orElseThrow();
		assertTrue(store.listCheckpoints().stream().anyMatch(checkpoint -> checkpoint.hash().equals(baseHash)));
		String upperHash = baseHash.toUpperCase(java.util.Locale.ROOT);
		if (upperHash.equals(baseHash)) {
			upperHash = "A" + baseHash.substring(1);
		}

		List<String> rejected = List.of(
				"",
				"abc",
				upperHash,
				baseHash + "0",
				"g" + "0".repeat(39),
				"deadbeefdeadbeefdeadbeefdeadbeefdeadbeef",
				laterHash,
				hexName);
		for (String argument : rejected) {
			RemoteProtocol.Response response = RemoteProtocol.decodeResponse(
					RemoteCheckpointService.handleRequest(
							RemoteProtocol.encodeRequest(RemoteProtocol.Kind.GO_BACK, argument),
							true, true, worldDir, pendingFile, () -> {}));
			assertFalse(response.ok(), argument);
			assertEquals(RemoteCheckpointService.CHECKPOINT_NOT_FOUND, response.error(), argument);
			assertFalse(Files.exists(pendingFile), argument);
		}
	}

	@Test
	void opSwitchSchedulesPendingSwitchForSideTimelineWithoutTouchingWorld() throws Exception {
		createSideTimeline(worldDir);
		CheckpointStore store = new CheckpointStore(worldDir);
		write(worldDir.resolve("level.dat"), "unsaved");

		RemoteProtocol.Response response = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SWITCH, "t1"),
				true, true, worldDir, pendingFile, () -> {}));

		assertTrue(response.ok());
		assertNull(response.error());
		assertEquals(RemoteProtocol.Kind.SWITCH, response.kind());
		assertEquals(Optional.of(PendingRestore.switchTimeline("t1")), PendingRestore.read(pendingFile));
		assertEquals("unsaved", read(worldDir.resolve("level.dat")));
		assertEquals(List.of("Base"), store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(List.of("Main", "Timeline 1"),
				store.listTimelines().stream().map(Timeline::name).toList());
	}

	@Test
	void opSwitchRejectsInvalidOrUnknownTimelinesWithoutWritingPending() throws Exception {
		createSideTimeline(worldDir);
		List<String> rejected = List.of(
				"",
				"main",
				"Main",
				"t0",
				"t01",
				"t2",
				"t99",
				"Timeline 1",
				"t1\n",
				" t1",
				"../t1",
				"t1234567890");
		for (String argument : rejected) {
			RemoteProtocol.Response response = RemoteProtocol.decodeResponse(
					RemoteCheckpointService.handleRequest(
							RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SWITCH, argument),
							true, true, worldDir, pendingFile, () -> {}));
			assertFalse(response.ok(), argument);
			assertEquals(RemoteCheckpointService.TIMELINE_NOT_FOUND, response.error(), argument);
			assertFalse(Files.exists(pendingFile), argument);
		}
	}

	@Test
	void scheduleGoBackThenSwitchKeepsLastScheduledAction() throws Exception {
		createSideTimeline(worldDir);
		String baseHash = new CheckpointStore(worldDir).listCheckpoints().get(0).hash();

		RemoteProtocol.Response first = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.GO_BACK, baseHash),
						true, true, worldDir, pendingFile, () -> {}));
		assertTrue(first.ok());
		assertEquals(Optional.of(PendingRestore.restore(baseHash)), PendingRestore.read(pendingFile));

		RemoteProtocol.Response second = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SWITCH, "t1"),
						true, true, worldDir, pendingFile, () -> {}));
		assertTrue(second.ok());
		assertEquals(Optional.of(PendingRestore.switchTimeline("t1")), PendingRestore.read(pendingFile));

		RemoteProtocol.Response third = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.GO_BACK, baseHash),
						true, true, worldDir, pendingFile, () -> {}));
		assertTrue(third.ok());
		assertEquals(Optional.of(PendingRestore.restore(baseHash)), PendingRestore.read(pendingFile));
	}

	@Test
	void scheduledSwitchAppliesAtServerStop() throws Exception {
		createSideTimeline(worldDir);
		write(worldDir.resolve("level.dat"), "unsaved");
		RemoteProtocol.Response response = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SWITCH, "t1"),
				true, true, worldDir, pendingFile, () -> {}));
		assertTrue(response.ok());

		Optional<PendingRestoreApplier.Applied> applied = PendingRestoreApplier.apply(worldDir, pendingFile);

		assertTrue(applied.isPresent());
		assertEquals(PendingRestore.Action.SWITCH, applied.get().pending().action());
		assertEquals("Later", applied.get().result().target().message());
		assertEquals(Optional.of("Timeline 2"), applied.get().result().savedTimelineName());
		assertEquals("later", read(worldDir.resolve("level.dat")));
		assertFalse(Files.exists(pendingFile));
	}

	@Test
	void storeFailureOnScheduledActionsBecomesGenericError() throws Exception {
		Path brokenWorld = Files.createDirectories(root.resolve("broken-world"));
		Files.writeString(brokenWorld.resolve(".git"), "not a directory", StandardCharsets.UTF_8);
		Path brokenPending = PendingRestore.path(root.resolve("broken-server"));

		RemoteProtocol.Response goBack = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.GO_BACK, "0".repeat(40)),
						true, true, brokenWorld, brokenPending, () -> {}));
		assertFalse(goBack.ok());
		assertEquals(CheckpointText.error(null), goBack.error());
		assertFalse(goBack.error().contains(brokenWorld.toString()));
		assertFalse(Files.exists(brokenPending));

		RemoteProtocol.Response switchTimeline = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SWITCH, "t1"),
						true, true, brokenWorld, brokenPending, () -> {}));
		assertFalse(switchTimeline.ok());
		assertEquals(CheckpointText.error(null), switchTimeline.error());
		assertFalse(switchTimeline.error().contains(brokenWorld.toString()));
		assertFalse(Files.exists(brokenPending));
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
					true, true, worldDir, pendingFile, saves::incrementAndGet));
			assertFalse(response.ok(), bad);
			assertEquals(expected, response.error(), bad);
			assertEquals(0, saves.get(), bad);
			RemoteProtocol.Response screenshotSave = RemoteProtocol.decodeResponse(
					RemoteCheckpointService.handleRequest(
							RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, bad, null,
									png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "x")),
							true, true, worldDir, pendingFile, saves::incrementAndGet));
			assertFalse(screenshotSave.ok(), bad);
			assertEquals(expected, screenshotSave.error(), bad);
			assertEquals(0, saves.get(), bad);
		}
		assertFalse(Files.exists(worldDir.resolve(".git")));
	}

	@Test
	void malformedRequestIsIgnoredAndStoreFailureBecomesErrorResponse() throws Exception {
		assertNull(RemoteCheckpointService.handleRequest(new byte[] {1, 2, 3}, true, true, worldDir, pendingFile, () -> {}));
		assertNull(RemoteCheckpointService.handleRequest(new byte[0], true, true, worldDir, pendingFile, () -> {}));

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
						true, true, worldDir, pendingFile, saves::incrementAndGet));
		assertFalse(brokenSave.ok());
		assertEquals(CheckpointText.error(null), brokenSave.error());
		assertFalse(brokenSave.error().contains(worldDir.toString()));
		assertEquals(1, saves.get());
	}

	@Test
	void opRenameRenamesSideTimelineAndPersists() throws Exception {
		createSideTimeline(worldDir);
		CheckpointStore store = new CheckpointStore(worldDir);
		List<Checkpoint> mainBefore = store.listCheckpoints();
		List<Checkpoint> sideBefore = store.listCheckpoints("t1");

		RemoteProtocol.Response response = requestRename(worldDir, "t1", "Casa antiga", true);

		assertTrue(response.ok());
		assertNull(response.error());
		assertEquals(RemoteProtocol.Kind.RENAME, response.kind());
		List<Timeline> timelines = store.listTimelines();
		assertEquals(List.of("Main", "Casa antiga"), timelines.stream().map(Timeline::name).toList());
		assertEquals("t1", timelines.get(1).id());
		assertEquals(mainBefore, store.listCheckpoints());
		assertEquals(sideBefore, store.listCheckpoints("Casa antiga"));
	}

	@Test
	void opRenameNormalizesNameAndRejectsDuplicate() throws Exception {
		createSideTimeline(worldDir);
		write(worldDir.resolve("level.dat"), "other");
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Other").orElseThrow();
		store.restoreCheckpoint("Base");
		assertEquals(List.of("Main", "Timeline 1", "Timeline 2"),
				store.listTimelines().stream().map(Timeline::name).toList());

		RemoteProtocol.Response renamed = requestRename(worldDir, "t1", "  Casa antiga  ", true);
		assertTrue(renamed.ok());
		assertEquals(RemoteProtocol.Kind.RENAME, renamed.kind());
		assertEquals(List.of("Main", "Casa antiga", "Timeline 2"),
				store.listTimelines().stream().map(Timeline::name).toList());

		RemoteProtocol.Response duplicate = requestRename(worldDir, "t2", "CASA ANTIGA", true);
		assertFalse(duplicate.ok());
		assertEquals("There is already a timeline named \"Casa antiga\".", duplicate.error());
		assertEquals(List.of("Main", "Casa antiga", "Timeline 2"),
				store.listTimelines().stream().map(Timeline::name).toList());

		assertTrue(requestRename(worldDir, "t2", "I", true).ok());
		RemoteProtocol.Response duplicateUnicode = requestRename(worldDir, "t1", "i", true);
		assertFalse(duplicateUnicode.ok());
		assertEquals("There is already a timeline named \"I\".", duplicateUnicode.error());
		assertEquals(List.of("Main", "Casa antiga", "I"),
				store.listTimelines().stream().map(Timeline::name).toList());

		assertTrue(requestRename(worldDir, "t1", "ı", true).ok());
		assertEquals(List.of("Main", "ı", "I"),
				store.listTimelines().stream().map(Timeline::name).toList());
	}

	@Test
	void opRenameTruncatesLongDuplicateMessage() throws Exception {
		createSideTimeline(worldDir);
		write(worldDir.resolve("level.dat"), "other");
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Other").orElseThrow();
		store.restoreCheckpoint("Base");
		String longName = "N".repeat(200);
		assertTrue(requestRename(worldDir, "t1", longName, true).ok());

		RemoteProtocol.Response duplicate = requestRename(worldDir, "t2", longName, true);

		assertFalse(duplicate.ok());
		assertEquals(180, duplicate.error().codePointCount(0, duplicate.error().length()));
		assertTrue(duplicate.error().startsWith("There is already a timeline named \""));
		assertTrue(duplicate.error().endsWith("…"));
		assertEquals(List.of("Main", longName, "Timeline 2"),
				store.listTimelines().stream().map(Timeline::name).toList());
	}

	@Test
	void opRenameRejectsInvalidOrUnknownTimelineWithoutChanges() throws Exception {
		createSideTimeline(worldDir);
		CheckpointStore store = new CheckpointStore(worldDir);
		List<String> before = store.listTimelines().stream().map(Timeline::name).toList();
		List<String> rejected = List.of(
				"",
				"main",
				"Main",
				"t0",
				"t01",
				"t2",
				"t99",
				"Timeline 1",
				"T1",
				"t1\n",
				" t1",
				"t1 ",
				"../t1",
				"t1234567890");
		for (String argument : rejected) {
			RemoteProtocol.Response response = requestRename(worldDir, argument, "Casa", true);
			assertFalse(response.ok(), argument);
			assertEquals(RemoteCheckpointService.TIMELINE_NOT_FOUND, response.error(), argument);
			assertEquals(before, store.listTimelines().stream().map(Timeline::name).toList(), argument);
		}
	}

	@Test
	void opRenameRejectsInvalidNamesWithStoreMessage() throws Exception {
		createSideTimeline(worldDir);
		CheckpointStore store = new CheckpointStore(worldDir);
		List<String> invalidNames = List.of("", "   ", "line\nbreak", "bad \u00a7 name",
				"A".repeat(201), "Main", "maın", "t5");
		for (String bad : invalidNames) {
			String expected;
			try {
				CheckpointStore.validateTimelineName(bad);
				throw new AssertionError("expected invalid name: " + bad);
			} catch (IllegalArgumentException e) {
				expected = CheckpointText.cleanDisplay(
						CheckpointText.truncate(e.getMessage().replace("\u00a7", "section sign"), 180));
			}
			RemoteProtocol.Response response = requestRename(worldDir, "t1", bad, true);
			assertFalse(response.ok(), bad);
			assertEquals(expected, response.error(), bad);
			assertEquals(List.of("Main", "Timeline 1"),
					store.listTimelines().stream().map(Timeline::name).toList(), bad);
		}
	}

	@Test
	void opDeleteTruncatesTargetAndNewerAndReportsRemovedAndEmptied() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("Middle").orElseThrow();
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("Later").orElseThrow();
		String baseHash = store.listCheckpoints().get(2).hash();
		Path screenshot = worldDir.resolve(".git").resolve("checkpoint-meta").resolve("screenshots")
				.resolve(baseHash + ".png");
		Files.createDirectories(screenshot.getParent());
		Files.writeString(screenshot, "shot", StandardCharsets.UTF_8);

		RemoteProtocol.Response response = requestDelete(worldDir, baseHash, true);

		assertTrue(response.ok());
		assertNull(response.error());
		assertEquals(RemoteProtocol.Kind.DELETE, response.kind());
		assertEquals(3, response.deletedCount());
		assertTrue(response.emptied());
		assertTrue(store.listCheckpoints().isEmpty());
		assertFalse(Files.exists(screenshot));
		assertEquals("third", read(worldDir.resolve("level.dat")));
	}

	@Test
	void opDeleteReportsExactRemovedCountsAndEmptiedFlag() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("Middle").orElseThrow();
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("Later").orElseThrow();

		RemoteProtocol.Response newest = requestDelete(worldDir, store.listCheckpoints().get(0).hash(), true);
		assertTrue(newest.ok());
		assertEquals(1, newest.deletedCount());
		assertFalse(newest.emptied());
		assertEquals(List.of("Middle", "Base"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());

		RemoteProtocol.Response cascade = requestDelete(worldDir, store.listCheckpoints().get(1).hash(), true);
		assertTrue(cascade.ok());
		assertEquals(2, cascade.deletedCount());
		assertTrue(cascade.emptied());
		assertTrue(store.listCheckpoints().isEmpty());

		write(worldDir.resolve("level.dat"), "fourth");
		store.saveCheckpoint("Fresh").orElseThrow();
		write(worldDir.resolve("level.dat"), "fifth");
		store.saveCheckpoint("Middle2").orElseThrow();
		write(worldDir.resolve("level.dat"), "sixth");
		store.saveCheckpoint("Newer").orElseThrow();
		RemoteProtocol.Response middle = requestDelete(worldDir, store.listCheckpoints().get(1).hash(), true);
		assertTrue(middle.ok());
		assertEquals(2, middle.deletedCount());
		assertFalse(middle.emptied());
		assertEquals(List.of("Fresh"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());

		RemoteProtocol.Response base = requestDelete(worldDir, store.listCheckpoints().get(0).hash(), true);
		assertTrue(base.ok());
		assertEquals(1, base.deletedCount());
		assertTrue(base.emptied());
		assertTrue(store.listCheckpoints().isEmpty());
		assertEquals("sixth", read(worldDir.resolve("level.dat")));
	}

	@Test
	void opDeleteRejectsInvalidOrNonMainHashesWithoutChanges() throws Exception {
		createSideTimeline(worldDir);
		CheckpointStore store = new CheckpointStore(worldDir);
		List<Checkpoint> mainBefore = store.listCheckpoints();
		String baseHash = mainBefore.get(0).hash();
		List<Checkpoint> sideBefore = store.listCheckpoints("t1");
		String laterHash = sideBefore.get(0).hash();
		String worldBefore = read(worldDir.resolve("level.dat"));
		String upperHash = baseHash.toUpperCase(java.util.Locale.ROOT);
		if (upperHash.equals(baseHash)) {
			upperHash = "A" + baseHash.substring(1);
		}
		List<String> rejected = List.of(
				"",
				"abc",
				upperHash,
				baseHash + "0",
				"g" + "0".repeat(39),
				"deadbeefdeadbeefdeadbeefdeadbeefdeadbeef",
				"Base",
				laterHash);
		for (String argument : rejected) {
			RemoteProtocol.Response response = requestDelete(worldDir, argument, true);
			assertFalse(response.ok(), argument);
			assertEquals(RemoteCheckpointService.CHECKPOINT_NOT_FOUND, response.error(), argument);
			assertEquals(mainBefore, store.listCheckpoints(), argument);
			assertEquals(sideBefore, store.listCheckpoints("t1"), argument);
			assertEquals(worldBefore, read(worldDir.resolve("level.dat")), argument);
		}
	}

	@Test
	void opDeleteRejectsStaleMainTopWithoutChanges() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "second");
		store.saveCheckpoint("Later").orElseThrow();
		String staleTop = store.listCheckpoints().get(0).hash();
		write(worldDir.resolve("level.dat"), "third");
		store.saveCheckpoint("Newer").orElseThrow();

		RemoteProtocol.Response response = requestDelete(worldDir, baseHash, staleTop, true);

		assertFalse(response.ok());
		assertEquals("The checkpoint list changed. Reopen Checkpoints and try again.", response.error());
		assertEquals(List.of("Newer", "Later", "Base"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals("third", read(worldDir.resolve("level.dat")));

		RemoteProtocol.Response emptyTop = requestDelete(worldDir, baseHash, "", true);
		assertFalse(emptyTop.ok());
		assertEquals("The checkpoint list changed. Reopen Checkpoints and try again.", emptyTop.error());
		assertEquals(List.of("Newer", "Later", "Base"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals("third", read(worldDir.resolve("level.dat")));
	}

	@Test
	void opDeleteAcceptsMainTopFromListResponseAndRejectsEmptyMain() throws Exception {
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.saveCheckpoint("Base").orElseThrow();
		RemoteProtocol.Response list = requestList(worldDir, "main", () -> {});
		assertTrue(list.ok());
		assertEquals(baseHash, list.mainTopHash());

		RemoteProtocol.Response deleted = requestDelete(worldDir, baseHash, list.mainTopHash(), true);
		assertTrue(deleted.ok());
		assertEquals(1, deleted.deletedCount());
		assertTrue(deleted.emptied());
		assertTrue(store.listCheckpoints().isEmpty());

		RemoteProtocol.Response emptyMain = requestDelete(worldDir, baseHash, list.mainTopHash(), true);
		assertFalse(emptyMain.ok());
		assertEquals("The checkpoint list changed. Reopen Checkpoints and try again.", emptyMain.error());
		assertTrue(store.listCheckpoints().isEmpty());
	}

	@Test
	void nonOpRenameAndDeleteAreDeniedWithoutSideEffects() throws Exception {
		createSideTimeline(worldDir);
		CheckpointStore store = new CheckpointStore(worldDir);
		List<Checkpoint> mainBefore = store.listCheckpoints();
		String baseHash = mainBefore.get(0).hash();
		List<Checkpoint> sideBefore = store.listCheckpoints("t1");
		String worldBefore = read(worldDir.resolve("level.dat"));

		RemoteProtocol.Response rename = requestRename(worldDir, "t1", "Casa", false);
		RemoteProtocol.Response delete = requestDelete(worldDir, baseHash, false);

		assertFalse(rename.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, rename.error());
		assertFalse(delete.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, delete.error());
		assertEquals(List.of("Main", "Timeline 1"),
				store.listTimelines().stream().map(Timeline::name).toList());
		assertEquals(mainBefore, store.listCheckpoints());
		assertEquals(sideBefore, store.listCheckpoints("t1"));
		assertEquals(worldBefore, read(worldDir.resolve("level.dat")));
	}

	@Test
	void integratedServerIgnoresRenameAndDelete() throws Exception {
		createSideTimeline(worldDir);
		CheckpointStore store = new CheckpointStore(worldDir);
		String baseHash = store.listCheckpoints().get(0).hash();
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.RENAME, "t1", "Casa"),
				false, true, worldDir, pendingFile, () -> {}));
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.DELETE, baseHash, baseHash),
				false, true, worldDir, pendingFile, () -> {}));
		assertEquals(List.of("Main", "Timeline 1"),
				store.listTimelines().stream().map(Timeline::name).toList());
		assertEquals(List.of("Base"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void storeFailureOnRenameAndDeleteBecomesGenericError() throws Exception {
		Path brokenWorld = Files.createDirectories(root.resolve("broken-world-rename"));
		Files.writeString(brokenWorld.resolve(".git"), "not a directory", StandardCharsets.UTF_8);

		RemoteProtocol.Response rename = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.RENAME, "t1", "Casa"),
						true, true, brokenWorld, pendingFile, () -> {}));
		assertFalse(rename.ok());
		assertEquals(CheckpointText.error(null), rename.error());
		assertFalse(rename.error().contains(brokenWorld.toString()));

		RemoteProtocol.Response delete = RemoteProtocol.decodeResponse(
				RemoteCheckpointService.handleRequest(
						RemoteProtocol.encodeRequest(RemoteProtocol.Kind.DELETE, "0".repeat(40),
								"0".repeat(40)),
						true, true, brokenWorld, pendingFile, () -> {}));
		assertFalse(delete.ok());
		assertEquals(CheckpointText.error(null), delete.error());
		assertFalse(delete.error().contains(brokenWorld.toString()));
	}

	@Test
	void malformedActionRequestsAreIgnored() {
		List<byte[]> malformed = List.of(
				new byte[] {1, 3},
				new byte[] {1, 3, 0, 0, 0, 5, 't'},
				new byte[] {1, 4, 0, 0, 0, 2, 't', '1', 'x'},
				new byte[] {1, 5, 0, 0, 0, 2, 't', '1'},
				new byte[] {1, 5, 0, 0, 0, 2, 't', '1', 0, 0, 0, 1, 'x', 0},
				new byte[] {1, 6, 0, 0, 0, 1, 'a'},
				new byte[] {1, 6, 0, 0, 0, 1, 'a', 0},
				new byte[] {1, 6, 0, 0, 0, 1, 'a', 0, 0, 0, 1, 'b', 0},
				new byte[] {1, 10, 0, 0, 0, 0},
				new byte[] {1, 7, 0, 0, 0, 1, 'x'},
				new byte[] {1, 7, 0, 0, 0, 0, 0},
				new byte[] {1, 8, 0, 0, 0, 0},
				new byte[] {1, 8, 0, 0, 0, 1, 'a', 0, 0, 0, 0},
				new byte[] {1, 9, 0, 0, 0, 0, 0},
				new byte[] {2, 3, 0, 0, 0, 0});
		for (byte[] data : malformed) {
			assertNull(RemoteCheckpointService.handleRequest(data, true, true, worldDir, pendingFile, () -> {}));
			assertFalse(Files.exists(pendingFile));
		}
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

	@Test
	void opSaveWithScreenshotStoresCheckpointAndPng() throws Exception {
		write(worldDir.resolve("level.dat"), "with-shot");
		byte[] shot = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "shot-data");

		RemoteProtocol.Response saved = requestSaveScreenshot("With shot", shot, true);

		assertTrue(saved.ok());
		assertEquals(RemoteProtocol.Kind.SAVE_SCREENSHOT, saved.kind());
		assertNotNull(saved.saveHash());
		assertNull(saved.screenshotError());
		CheckpointStore store = new CheckpointStore(worldDir);
		assertEquals(saved.saveHash(), store.listCheckpoints().get(0).hash());
		assertEquals("With shot", store.listCheckpoints().get(0).message());
		Optional<byte[]> stored = store.readScreenshot(saved.saveHash());
		assertTrue(stored.isPresent());
		assertArrayEquals(shot, stored.get());
	}

	@Test
	void saveWithScreenshotFailureKeepsCheckpointAndReportsError() throws Exception {
		write(worldDir.resolve("level.dat"), "one");
		RemoteProtocol.Response badPng = requestSaveScreenshot("Invalid", new byte[] {1, 2, 3}, true);
		assertTrue(badPng.ok());
		assertEquals(RemoteProtocol.Kind.SAVE_SCREENSHOT, badPng.kind());
		assertNotNull(badPng.saveHash());
		assertEquals("The checkpoint screenshot is not a valid PNG image.", badPng.screenshotError());
		CheckpointStore store = new CheckpointStore(worldDir);
		assertEquals(Optional.empty(), store.readScreenshot(badPng.saveHash()));
		assertEquals(List.of("Invalid"), store.listCheckpoints().stream().map(Checkpoint::message).toList());

		write(worldDir.resolve("level.dat"), "two");
		RemoteProtocol.Response wrongSize = requestSaveScreenshot("Small", png(160, 90, "x"), true);
		assertTrue(wrongSize.ok());
		assertNotNull(wrongSize.saveHash());
		assertEquals("The checkpoint screenshot is too big.", wrongSize.screenshotError());
		assertEquals(Optional.empty(), store.readScreenshot(wrongSize.saveHash()));
		assertEquals(List.of("Small", "Invalid"),
				store.listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void saveWithScreenshotWithoutChangesSkipsPngAndReportsNothingChanged() throws Exception {
		write(worldDir.resolve("level.dat"), "one");
		byte[] firstShot = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "first");
		RemoteProtocol.Response first = requestSaveScreenshot("Base", firstShot, true);
		assertTrue(first.ok());
		String hash = first.saveHash();
		assertNotNull(hash);

		RemoteProtocol.Response again = requestSaveScreenshot("Again",
				png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "second"), true);
		assertTrue(again.ok());
		assertNull(again.saveHash());
		assertNull(again.screenshotError());
		CheckpointStore store = new CheckpointStore(worldDir);
		assertEquals(1, store.listCheckpoints().size());
		assertArrayEquals(firstShot, store.readScreenshot(hash).orElseThrow());
	}

	@Test
	void nonOpSaveWithScreenshotAndThumbnailsAreDeniedWithoutSideEffects() throws Exception {
		AtomicInteger saves = new AtomicInteger();
		byte[] shot = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "x");
		RemoteProtocol.Response save = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, "Before", null, shot),
				true, false, worldDir, pendingFile, saves::incrementAndGet));
		assertFalse(save.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, save.error());
		RemoteProtocol.Response thumbs = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.THUMBNAILS, "0".repeat(40)),
				true, false, worldDir, pendingFile, saves::incrementAndGet));
		assertFalse(thumbs.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, thumbs.error());
		assertEquals(0, saves.get());
		assertFalse(Files.exists(worldDir.resolve(".git")));
		assertFalse(Files.exists(pendingFile));
	}

	@Test
	void integratedServerIgnoresSaveWithScreenshotAndThumbnails() {
		byte[] shot = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "x");
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, "A", null, shot),
				false, true, worldDir, pendingFile, () -> {}));
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.THUMBNAILS, "0".repeat(40)),
				false, true, worldDir, pendingFile, () -> {}));
	}

	@Test
	void opThumbnailsReturnsStoredPngsInRequestedOrderAndSkipsUnknownHashes() throws Exception {
		byte[] shotA = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "shot-a");
		byte[] shotB = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "shot-b");
		write(worldDir.resolve("level.dat"), "a");
		String hashA = requestSaveScreenshot("A", shotA, true).saveHash();
		write(worldDir.resolve("level.dat"), "b");
		String hashB = requestSaveScreenshot("B", shotB, true).saveHash();

		RemoteProtocol.Response response = requestThumbnails(hashB + "," + hashA);
		assertTrue(response.ok());
		assertEquals(RemoteProtocol.Kind.THUMBNAILS, response.kind());
		assertEquals(2, response.thumbnails().size());
		assertEquals(hashB, response.thumbnails().get(0).hash());
		assertArrayEquals(shotB, response.thumbnails().get(0).png());
		assertEquals(hashA, response.thumbnails().get(1).hash());
		assertArrayEquals(shotA, response.thumbnails().get(1).png());

		RemoteProtocol.Response skipped = requestThumbnails("not-a-hash," + hashA + "," + "f".repeat(40));
		assertTrue(skipped.ok());
		assertEquals(1, skipped.thumbnails().size());
		assertEquals(hashA, skipped.thumbnails().get(0).hash());

		RemoteProtocol.Response duplicated = requestThumbnails(hashA + "," + hashA);
		assertTrue(duplicated.ok());
		assertEquals(1, duplicated.thumbnails().size());
		assertEquals(hashA, duplicated.thumbnails().get(0).hash());

		RemoteProtocol.Response empty = requestThumbnails("");
		assertTrue(empty.ok());
		assertEquals(List.of(), empty.thumbnails());

		RemoteProtocol.Response tooMany = requestThumbnails(
				"a".repeat(40) + "," + "b".repeat(40) + "," + "c".repeat(40) + "," + "d".repeat(40));
		assertFalse(tooMany.ok());
		assertEquals(CheckpointText.error(null), tooMany.error());
	}

	@Test
	void screenshotErrorMessageKeepsValidationTextAndHidesPaths() {
		assertEquals("The checkpoint screenshot is too big.",
				RemoteCheckpointService.screenshotErrorMessage(
						new IllegalArgumentException("The checkpoint screenshot is too big.")));
		assertEquals("The checkpoint screenshot is not a valid PNG image.",
				RemoteCheckpointService.screenshotErrorMessage(
						new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.")));
		String leaked = RemoteCheckpointService.screenshotErrorMessage(new RuntimeException(
				"Could not save the checkpoint screenshot: /srv/world/.git/checkpoint-meta/screenshots/a.png.tmp"));
		assertEquals(CheckpointText.error(null), leaked);
		assertFalse(leaked.contains("/srv"));
		assertEquals(CheckpointText.error(null), RemoteCheckpointService.screenshotErrorMessage(
				new IllegalArgumentException("The checkpoint screenshots folder is not a normal directory")));
	}

	@Test
	void opThumbnailsSkipsInvalidOrOversizedStoredFiles() throws Exception {
		write(worldDir.resolve("level.dat"), "a");
		byte[] good = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "good");
		String goodHash = requestSaveScreenshot("Good", good, true).saveHash();
		CheckpointStore store = new CheckpointStore(worldDir);
		write(worldDir.resolve("level.dat"), "b");
		String wrongSizeHash = store.saveCheckpoint("WrongSize").orElseThrow();
		write(worldDir.resolve("level.dat"), "c");
		String tooBigHash = store.saveCheckpoint("TooBig").orElseThrow();
		Path shots = worldDir.resolve(".git").resolve("checkpoint-meta").resolve("screenshots");
		Files.createDirectories(shots);
		Files.write(shots.resolve(wrongSizeHash + ".png"), png(160, 90, "small"));
		Files.write(shots.resolve(tooBigHash + ".png"),
				png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "x".repeat(RemoteScreenshot.MAX_BYTES)));

		RemoteProtocol.Response response = requestThumbnails(goodHash + "," + wrongSizeHash + "," + tooBigHash);

		assertTrue(response.ok());
		assertEquals(1, response.thumbnails().size());
		assertEquals(goodHash, response.thumbnails().get(0).hash());
		assertArrayEquals(good, response.thumbnails().get(0).png());
	}

	@Test
	void opEditChangesNameAndPhotoOnMainWithoutRewritingHistory() throws Exception {
		write(worldDir.resolve("level.dat"), "a");
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] first = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "first");
		byte[] second = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "second");
		store.saveScreenshot(hash, first);

		RemoteProtocol.Response renamed = requestEdit(hash, "  Portal  ", null);

		assertTrue(renamed.ok());
		assertEquals(RemoteProtocol.Kind.EDIT, renamed.kind());
		assertNull(renamed.screenshotError());
		CheckpointStore reread = new CheckpointStore(worldDir);
		assertEquals(List.of("Portal"), reread.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(hash, reread.listCheckpoints().get(0).hash());
		assertEquals(hash, read(worldDir.resolve(".git/refs/heads/main")).strip());
		assertArrayEquals(first, reread.readScreenshot(hash).orElseThrow());

		RemoteProtocol.Response photo = requestEdit(hash, "Portal", second);

		assertTrue(photo.ok());
		assertEquals(RemoteProtocol.Kind.EDIT, photo.kind());
		assertNull(photo.screenshotError());
		CheckpointStore afterPhoto = new CheckpointStore(worldDir);
		assertEquals(List.of("Portal"), afterPhoto.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertArrayEquals(second, afterPhoto.readScreenshot(hash).orElseThrow());
	}

	@Test
	void opEditWorksForSideOnlyCheckpoint() throws Exception {
		createSideTimeline(worldDir);
		CheckpointStore store = new CheckpointStore(worldDir);
		String laterHash = store.listCheckpoints("Timeline 1").get(0).hash();
		byte[] shot = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "side");

		RemoteProtocol.Response response = requestEdit(laterHash, "Futuro", shot);

		assertTrue(response.ok());
		assertEquals(RemoteProtocol.Kind.EDIT, response.kind());
		assertNull(response.screenshotError());
		CheckpointStore reread = new CheckpointStore(worldDir);
		assertEquals(List.of("Base"), reread.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertEquals(List.of("Futuro", "Base"),
				reread.listCheckpoints("Timeline 1").stream().map(Checkpoint::message).toList());
		assertArrayEquals(shot, reread.readScreenshot(laterHash).orElseThrow());
	}

	@Test
	void opEditPhotoOnlyKeepsOriginalNameAndCreatesNoNamesMetadata() throws Exception {
		write(worldDir.resolve("level.dat"), "a");
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] shot = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "only-photo");

		RemoteProtocol.Response response = requestEdit(hash, "Base", shot);

		assertTrue(response.ok());
		assertEquals(RemoteProtocol.Kind.EDIT, response.kind());
		assertNull(response.screenshotError());
		CheckpointStore reread = new CheckpointStore(worldDir);
		assertEquals(List.of("Base"), reread.listCheckpoints().stream().map(Checkpoint::message).toList());
		assertArrayEquals(shot, reread.readScreenshot(hash).orElseThrow());
		assertFalse(Files.exists(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("names")));
	}

	@Test
	void opEditPhotoOnlyKeepsDisplayedTruncatedNameWithoutCreatingNamesMetadata() throws Exception {
		write(worldDir.resolve("level.dat"), "a");
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		// O git cru do teste usa .git/index; o commit legado do cenário recebe a cópia do índice privado.
		Files.copy(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("index"),
				worldDir.resolve(".git").resolve("index"));
		git(worldDir, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "--amend", "--no-verify",
				"-m", "\u00a7Legacy " + "A".repeat(210));
		CheckpointStore legacy = new CheckpointStore(worldDir);
		String amendedHash = legacy.listCheckpoints().get(0).hash();
		String displayed = requestList(worldDir, "main", () -> {}).checkpoints().get(0).message();
		assertEquals(200, displayed.length());
		assertFalse(displayed.contains("\u00a7"));
		byte[] shot = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "legacy-photo");

		RemoteProtocol.Response response = requestEdit(amendedHash, displayed, shot);

		assertTrue(response.ok());
		assertEquals(RemoteProtocol.Kind.EDIT, response.kind());
		assertNull(response.screenshotError());
		CheckpointStore reread = new CheckpointStore(worldDir);
		assertArrayEquals(shot, reread.readScreenshot(amendedHash).orElseThrow());
		assertFalse(Files.exists(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("names")));
		assertEquals(displayed,
				requestList(worldDir, "main", () -> {}).checkpoints().get(0).message());
	}

	@Test
	void opEditWithNoChangeDoesNothingAndCreatesNoMetadata() throws Exception {
		write(worldDir.resolve("level.dat"), "a");
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();

		RemoteProtocol.Response response = requestEdit(hash, "  Base  ", null);

		assertTrue(response.ok());
		assertEquals(RemoteProtocol.Kind.EDIT, response.kind());
		assertNull(response.screenshotError());
		assertFalse(Files.exists(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("names")));
		assertEquals(List.of("Base"),
				new CheckpointStore(worldDir).listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void opEditRejectsInvalidNameUnknownHashAndNonOpWithoutChanges() throws Exception {
		write(worldDir.resolve("level.dat"), "a");
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		List<String> invalidNames = List.of("", "   ", "line\nbreak", "bad \u00a7 name", "A".repeat(201));
		for (String bad : invalidNames) {
			String expected;
			try {
				CheckpointStore.validateName(bad);
				throw new AssertionError("expected invalid name: " + bad);
			} catch (IllegalArgumentException e) {
				expected = CheckpointText.cleanDisplay(e.getMessage().replace("\u00a7", "section sign"));
			}
			RemoteProtocol.Response response = requestEdit(hash, bad, null);
			assertFalse(response.ok(), bad);
			assertEquals(expected, response.error(), bad);
		}
		for (String bad : List.of("f".repeat(40), "../escape", hash.substring(0, 7))) {
			RemoteProtocol.Response response = requestEdit(bad, "Portal", null);
			assertFalse(response.ok(), bad);
			assertEquals(RemoteCheckpointService.CHECKPOINT_NOT_FOUND, response.error(), bad);
		}
		AtomicInteger saves = new AtomicInteger();
		RemoteProtocol.Response denied = RemoteProtocol.decodeResponse(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, hash, "Portal"),
				true, false, worldDir, pendingFile, saves::incrementAndGet));
		assertFalse(denied.ok());
		assertEquals(RemoteCheckpointService.NEED_CHEATS, denied.error());
		assertNull(RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, hash, "Portal"),
				false, true, worldDir, pendingFile, saves::incrementAndGet));
		assertEquals(0, saves.get());
		assertFalse(Files.exists(worldDir.resolve(".git").resolve("checkpoint-meta").resolve("names")));
		assertEquals(List.of("Base"),
				new CheckpointStore(worldDir).listCheckpoints().stream().map(Checkpoint::message).toList());
	}

	@Test
	void opEditInvalidScreenshotReportsPartialFailureLikeLocalFlow() throws Exception {
		write(worldDir.resolve("level.dat"), "a");
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		byte[] oldPhoto = png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "old");
		store.saveScreenshot(hash, oldPhoto);
		byte[] wrongSize = png(160, 90, "small");

		RemoteProtocol.Response nameAndBadPhoto = requestEdit(hash, "Portal", wrongSize);
		assertTrue(nameAndBadPhoto.ok());
		assertEquals(RemoteProtocol.Kind.EDIT, nameAndBadPhoto.kind());
		assertEquals("The checkpoint screenshot is too big.", nameAndBadPhoto.screenshotError());
		CheckpointStore afterFirst = new CheckpointStore(worldDir);
		assertEquals("Portal", afterFirst.listCheckpoints().get(0).message());
		assertArrayEquals(oldPhoto, afterFirst.readScreenshot(hash).orElseThrow());

		RemoteProtocol.Response photoOnlyBad = requestEdit(hash, "Portal", wrongSize);
		assertFalse(photoOnlyBad.ok());
		assertEquals("The checkpoint screenshot is too big.", photoOnlyBad.error());
		assertArrayEquals(oldPhoto, new CheckpointStore(worldDir).readScreenshot(hash).orElseThrow());

		RemoteProtocol.Response invalidBytes = requestEdit(hash, "Outro", new byte[] {1, 2, 3});
		assertTrue(invalidBytes.ok());
		assertEquals("The checkpoint screenshot is not a valid PNG image.", invalidBytes.screenshotError());
		CheckpointStore afterThird = new CheckpointStore(worldDir);
		assertEquals("Outro", afterThird.listCheckpoints().get(0).message());
		assertArrayEquals(oldPhoto, afterThird.readScreenshot(hash).orElseThrow());
	}

	@Test
	void opEditScreenshotStoreFailureReportsFixedErrorWithoutPath() throws Exception {
		write(worldDir.resolve("level.dat"), "a");
		CheckpointStore store = new CheckpointStore(worldDir);
		String hash = store.saveCheckpoint("Base").orElseThrow();
		Path screenshot = worldDir.resolve(".git").resolve("checkpoint-meta").resolve("screenshots")
				.resolve(hash + ".png");
		Files.createDirectories(screenshot);

		RemoteProtocol.Response nameAndFailure = requestEdit(hash, "Portal",
				png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "new"));
		assertTrue(nameAndFailure.ok());
		assertEquals(CheckpointText.error(null), nameAndFailure.screenshotError());
		assertFalse(nameAndFailure.screenshotError().contains(worldDir.toString()));
		assertEquals("Portal", new CheckpointStore(worldDir).listCheckpoints().get(0).message());

		RemoteProtocol.Response photoOnlyFailure = requestEdit(hash, "Portal",
				png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "new2"));
		assertFalse(photoOnlyFailure.ok());
		assertEquals(CheckpointText.error(null), photoOnlyFailure.error());
		assertFalse(photoOnlyFailure.error().contains(worldDir.toString()));
	}

	private RemoteProtocol.Response requestEdit(String hash, String name, byte[] png) {
		byte[] response = RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.EDIT, hash, name, png),
				true, true, worldDir, pendingFile, () -> {});
		assertNotNull(response);
		return RemoteProtocol.decodeResponse(response);
	}

	private RemoteProtocol.Response requestSaveScreenshot(String name, byte[] png, boolean allowed) {
		byte[] response = RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.SAVE_SCREENSHOT, name, null, png),
				true, allowed, worldDir, pendingFile, () -> {});
		assertNotNull(response);
		return RemoteProtocol.decodeResponse(response);
	}

	private RemoteProtocol.Response requestThumbnails(String hashes) {
		byte[] response = RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.THUMBNAILS, hashes),
				true, true, worldDir, pendingFile, () -> {});
		assertNotNull(response);
		return RemoteProtocol.decodeResponse(response);
	}

	private static byte[] png(int width, int height, String payload) {
		byte[] data = payload.getBytes(StandardCharsets.UTF_8);
		byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
		byte[] png = new byte[signature.length + 25 + data.length + 12];
		System.arraycopy(signature, 0, png, 0, signature.length);
		writeInt(png, 8, 13);
		png[12] = 'I';
		png[13] = 'H';
		png[14] = 'D';
		png[15] = 'R';
		writeInt(png, 16, width);
		writeInt(png, 20, height);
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

	private RemoteProtocol.Response requestRename(Path worldDir, String timelineId, String name, boolean allowed) {
		byte[] response = RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.RENAME, timelineId, name),
				true, allowed, worldDir, pendingFile, () -> {});
		assertNotNull(response);
		return RemoteProtocol.decodeResponse(response);
	}

	private RemoteProtocol.Response requestDelete(Path worldDir, String hash, boolean allowed) {
		List<Checkpoint> checkpoints = new CheckpointStore(worldDir).listCheckpoints();
		String expectedMainTop = checkpoints.isEmpty() ? "" : checkpoints.get(0).hash();
		return requestDelete(worldDir, hash, expectedMainTop, allowed);
	}

	private RemoteProtocol.Response requestDelete(Path worldDir, String hash, String expectedMainTop,
			boolean allowed) {
		byte[] response = RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.DELETE, hash, expectedMainTop),
				true, allowed, worldDir, pendingFile, () -> {});
		assertNotNull(response);
		return RemoteProtocol.decodeResponse(response);
	}

	private RemoteProtocol.Response requestList(Path worldDir, String timeline, Runnable saveWorld) {
		byte[] response = RemoteCheckpointService.handleRequest(
				RemoteProtocol.encodeRequest(RemoteProtocol.Kind.LIST, timeline),
				true, true, worldDir, pendingFile, saveWorld);
		assertNotNull(response);
		return RemoteProtocol.decodeResponse(response);
	}

	private Path createSha256World() throws Exception {
		Path dir = Files.createDirectories(root.resolve("sha256-world"));
		write(dir.resolve("level.dat"), "base");
		git(dir, "init", "-b", "main", "--object-format=sha256");
		assertEquals("sha256", git(dir, "rev-parse", "--show-object-format").strip());
		// Marcador do mod (CheckpointStore.MARKER_NAME/MARKER_CONTENT, package-private).
		Files.writeString(dir.resolve(".git").resolve("checkpoint-oficina"), "oficina-checkpoint\n",
				StandardCharsets.UTF_8);
		return dir;
	}

	private static void createSideTimeline(Path worldDir) {
		CheckpointStore store = new CheckpointStore(worldDir);
		store.saveCheckpoint("Base").orElseThrow();
		write(worldDir.resolve("level.dat"), "later");
		store.saveCheckpoint("Later").orElseThrow();
		store.restoreCheckpoint("Base");
	}

	private static String git(Path dir, String... args) throws Exception {
		List<String> command = new ArrayList<>();
		command.add("git");
		command.addAll(List.of(args));
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.directory(dir.toFile());
		builder.redirectErrorStream(true);
		for (String name : new ArrayList<>(builder.environment().keySet())) {
			if (name.startsWith("GIT_")) {
				builder.environment().remove(name);
			}
		}
		Process process = builder.start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		int exit = process.waitFor();
		assertEquals(0, exit, "git failed: " + output);
		return output;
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
