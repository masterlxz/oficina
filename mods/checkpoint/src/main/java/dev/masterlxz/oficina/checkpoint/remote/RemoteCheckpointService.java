package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.PendingRestore;
import dev.masterlxz.oficina.checkpoint.RemoteScreenshot;
import dev.masterlxz.oficina.checkpoint.Timeline;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Server-side validation and execution of remote checkpoint requests. */
public final class RemoteCheckpointService {
	public static final String NEED_CHEATS = "You need cheats to use Checkpoints.";
	public static final String TOO_LARGE = "The checkpoint list is too large to show here.";
	public static final String CHECKPOINT_NOT_FOUND = "Could not find that checkpoint.";
	public static final String TIMELINE_NOT_FOUND = "Could not find that timeline.";
	public static final String LIST_CHANGED = "The checkpoint list changed. Reopen Checkpoints and try again.";
	public static final int FEATURES = RemoteProtocol.FEATURE_THUMBNAILS | RemoteProtocol.FEATURE_SCREENSHOT
			| RemoteProtocol.FEATURE_EDIT;
	private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{40}(?:[0-9a-f]{24})?");
	private static final Logger LOGGER = LoggerFactory.getLogger(RemoteCheckpointService.class);

	private RemoteCheckpointService() {
	}

	public static byte[] handleRequest(byte[] requestData, boolean dedicated, boolean allowed, Path worldDir,
			Path pendingFile, Runnable saveWorld) {
		if (!dedicated) {
			return null;
		}
		RemoteProtocol.Request request;
		try {
			request = RemoteProtocol.decodeRequest(requestData);
		} catch (RuntimeException e) {
			return null;
		}
		if (request.kind() != RemoteProtocol.Kind.CAPABILITY && !allowed) {
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(NEED_CHEATS));
		}
		return switch (request.kind()) {
			case LIST -> handleList(request.argument(), worldDir);
			case SAVE -> handleSave(request.argument(), worldDir, saveWorld);
			case GO_BACK -> handleGoBack(request.argument(), worldDir, pendingFile);
			case SWITCH -> handleSwitch(request.argument(), worldDir, pendingFile);
			case RENAME -> handleRename(request.argument(), request.secondArgument(), worldDir);
			case DELETE -> handleDelete(request.argument(), request.secondArgument(), worldDir);
			case CAPABILITY -> handleCapability(allowed);
			case SAVE_SCREENSHOT -> handleSaveWithScreenshot(request.argument(), request.screenshot(), worldDir,
					saveWorld);
			case THUMBNAILS -> handleThumbnails(request.argument(), worldDir);
			case EDIT -> handleEdit(request.argument(), request.secondArgument(), request.screenshot(), worldDir);
		};
	}

	private static byte[] handleCapability(boolean allowed) {
		return RemoteProtocol.encodeResponse(RemoteProtocol.Response.capability(allowed, FEATURES));
	}

	static byte[] encodeOrTooLarge(RemoteProtocol.Response response) {
		try {
			return RemoteProtocol.encodeResponse(response);
		} catch (RemoteProtocol.ResponseTooLargeException e) {
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(TOO_LARGE));
		}
	}

	private static byte[] handleList(String timelineArgument, Path worldDir) {
		try {
			CheckpointStore store = new CheckpointStore(worldDir);
			List<Timeline> timelines = sanitizeTimelines(store.listTimelines());
			String requested = timelineArgument == null ? "" : timelineArgument.strip();
			String effective = Timeline.MAIN_ID;
			for (Timeline timeline : timelines) {
				if (timeline.id().equals(requested)) {
					effective = timeline.id();
					break;
				}
			}
			List<Checkpoint> checkpoints = sanitizeCheckpoints(store.listCheckpoints(effective));
			String mainTopHash = null;
			if (Timeline.MAIN_ID.equals(effective)) {
				if (!checkpoints.isEmpty()) {
					mainTopHash = checkpoints.get(0).hash();
				}
			} else {
				List<Checkpoint> mainCheckpoints = store.listCheckpoints(Timeline.MAIN_ID);
				if (!mainCheckpoints.isEmpty()) {
					mainTopHash = sanitize(mainCheckpoints.get(0).hash(), 128);
				}
			}
			return encodeOrTooLarge(RemoteProtocol.Response.list(timelines, checkpoints, mainTopHash));
		} catch (Throwable t) {
			LOGGER.warn("Remote checkpoint list failed for {}", worldDir, t);
			return genericError();
		}
	}

	private static byte[] handleSave(String rawName, Path worldDir, Runnable saveWorld) {
		String name;
		try {
			name = CheckpointStore.validateName(rawName);
		} catch (IllegalArgumentException e) {
			return validationError(e);
		}
		try {
			if (saveWorld != null) {
				saveWorld.run();
			}
			Optional<String> hash = new CheckpointStore(worldDir).saveCheckpoint(name);
			return encodeOrTooLarge(RemoteProtocol.Response.save(hash.orElse(null)));
		} catch (Throwable t) {
			LOGGER.warn("Remote checkpoint save failed for {}", worldDir, t);
			return genericError();
		}
	}

	private static byte[] handleSaveWithScreenshot(String rawName, byte[] screenshot, Path worldDir,
			Runnable saveWorld) {
		String name;
		try {
			name = CheckpointStore.validateName(rawName);
		} catch (IllegalArgumentException e) {
			return validationError(e);
		}
		try {
			if (saveWorld != null) {
				saveWorld.run();
			}
			CheckpointStore store = new CheckpointStore(worldDir);
			Optional<String> hash = store.saveCheckpoint(name);
			String screenshotError = null;
			if (hash.isPresent()) {
				try {
					RemoteScreenshot.validate(screenshot);
					store.saveScreenshot(hash.get(), screenshot);
				} catch (RuntimeException e) {
					LOGGER.warn("Remote checkpoint screenshot failed for {}", worldDir, e);
					screenshotError = screenshotErrorMessage(e);
				}
			}
			return encodeOrTooLarge(RemoteProtocol.Response.saveWithScreenshot(hash.orElse(null), screenshotError));
		} catch (Throwable t) {
			LOGGER.warn("Remote checkpoint save failed for {}", worldDir, t);
			return genericError();
		}
	}

	static String screenshotErrorMessage(RuntimeException e) {
		String message = e.getMessage();
		if ("The checkpoint screenshot is too big.".equals(message)
				|| "The checkpoint screenshot is not a valid PNG image.".equals(message)) {
			return message;
		}
		return CheckpointText.error(null);
	}

	private static byte[] handleEdit(String rawHash, String rawName, byte[] screenshot, Path worldDir) {
		try {
			String hash = rawHash == null ? "" : rawHash.strip();
			if (!HASH_PATTERN.matcher(hash).matches()) {
				return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(CHECKPOINT_NOT_FOUND));
			}
			CheckpointStore store = new CheckpointStore(worldDir);
			String canonical = null;
			String currentName = null;
			for (Timeline timeline : store.listTimelines()) {
				if (!timeline.current()) {
					continue;
				}
				List<Checkpoint> checkpoints = timeline.current()
						? store.listCheckpoints() : store.listCheckpoints(timeline.id());
				for (Checkpoint checkpoint : checkpoints) {
					if (checkpoint.hash().equals(hash)) {
						canonical = checkpoint.hash();
						currentName = checkpoint.message();
						break;
					}
				}
				if (canonical != null) {
					break;
				}
			}
			if (canonical == null) {
				return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(CHECKPOINT_NOT_FOUND));
			}
			String cleanName;
			try {
				cleanName = CheckpointStore.validateName(rawName);
			} catch (IllegalArgumentException e) {
				return validationError(e);
			}
			String displayedName = currentName == null ? null : sanitize(currentName, 200).strip();
			boolean nameChanged = !cleanName.equals(displayedName);
			if (!nameChanged && screenshot == null) {
				return encodeOrTooLarge(RemoteProtocol.Response.edited(null));
			}
			String screenshotError = null;
			boolean storeScreenshot = screenshot != null;
			if (storeScreenshot) {
				try {
					RemoteScreenshot.validate(screenshot);
				} catch (RuntimeException e) {
					String message = screenshotErrorMessage(e);
					if (!nameChanged) {
						return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(message));
					}
					screenshotError = message;
					storeScreenshot = false;
				}
			}
			if (nameChanged) {
				try {
					store.editCheckpointName(canonical, cleanName);
				} catch (IllegalArgumentException e) {
					if ("Could not find that checkpoint.".equals(e.getMessage())) {
						return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(CHECKPOINT_NOT_FOUND));
					}
					throw e;
				}
			}
			if (storeScreenshot) {
				try {
					store.editCheckpointScreenshot(canonical, screenshot);
				} catch (RuntimeException e) {
					LOGGER.warn("Remote checkpoint edit screenshot failed for {}", worldDir, e);
					String message = "Could not find that checkpoint.".equals(e.getMessage())
							? CHECKPOINT_NOT_FOUND : screenshotErrorMessage(e);
					if (nameChanged) {
						screenshotError = message;
					} else {
						return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(message));
					}
				}
			}
			return encodeOrTooLarge(RemoteProtocol.Response.edited(screenshotError));
		} catch (Throwable t) {
			LOGGER.warn("Remote checkpoint edit failed for {}", worldDir, t);
			return genericError();
		}
	}

	private static byte[] handleThumbnails(String rawHashes, Path worldDir) {
		try {
			String raw = rawHashes == null ? "" : rawHashes;
			String[] tokens = raw.isEmpty() ? new String[0] : raw.split(",", -1);
			if (tokens.length > RemoteProtocol.MAX_THUMBNAILS) {
				return genericError();
			}
			List<String> hashes = new ArrayList<>();
			for (String token : tokens) {
				String hash = token.strip();
				if (hash.isEmpty() || !HASH_PATTERN.matcher(hash).matches() || hashes.contains(hash)) {
					continue;
				}
				hashes.add(hash);
			}
			if (hashes.isEmpty()) {
				return RemoteProtocol.encodeResponse(RemoteProtocol.Response.thumbnails(List.of()));
			}
			CheckpointStore.ScreenshotBatch batch = new CheckpointStore(worldDir)
					.readScreenshots(hashes, RemoteScreenshot.MAX_BYTES);
			for (Map.Entry<String, Throwable> error : batch.errors().entrySet()) {
				LOGGER.warn("Could not read remote checkpoint screenshot {}", error.getKey(), error.getValue());
			}
			List<RemoteProtocol.Thumbnail> thumbnails = new ArrayList<>();
			for (String hash : hashes) {
				byte[] png = batch.screenshots().get(hash);
				if (png == null) {
					continue;
				}
				try {
					RemoteScreenshot.validate(png);
				} catch (RuntimeException e) {
					LOGGER.warn("Could not use remote checkpoint screenshot {}", hash, e);
					continue;
				}
				thumbnails.add(new RemoteProtocol.Thumbnail(hash, png));
			}
			return encodeOrTooLarge(RemoteProtocol.Response.thumbnails(thumbnails));
		} catch (Throwable t) {
			LOGGER.warn("Remote checkpoint thumbnails failed for {}", worldDir, t);
			return genericError();
		}
	}

	private static byte[] handleGoBack(String rawHash, Path worldDir, Path pendingFile) {
		PendingRestore requested;
		try {
			requested = PendingRestore.restore(rawHash);
		} catch (IllegalArgumentException e) {
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(CHECKPOINT_NOT_FOUND));
		}
		try {
			CheckpointStore store = new CheckpointStore(worldDir);
			String canonical = null;
			for (Checkpoint checkpoint : store.listCheckpoints()) {
				if (checkpoint.hash().equals(requested.target())) {
					canonical = checkpoint.hash();
					break;
				}
			}
			if (canonical == null) {
				return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(CHECKPOINT_NOT_FOUND));
			}
			PendingRestore.write(pendingFile, PendingRestore.restore(canonical));
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.GO_BACK));
		} catch (Throwable t) {
			LOGGER.warn("Remote checkpoint go back failed for {}", worldDir, t);
			return genericError();
		}
	}

	private static byte[] handleSwitch(String rawTimelineId, Path worldDir, Path pendingFile) {
		PendingRestore requested;
		try {
			requested = PendingRestore.switchTimeline(rawTimelineId);
		} catch (IllegalArgumentException e) {
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(TIMELINE_NOT_FOUND));
		}
		try {
			CheckpointStore store = new CheckpointStore(worldDir);
			String canonical = null;
			for (Timeline timeline : store.listTimelines()) {
				if (!timeline.current() && timeline.id().equals(requested.target())) {
					canonical = timeline.id();
					break;
				}
			}
			if (canonical == null) {
				return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(TIMELINE_NOT_FOUND));
			}
			PendingRestore.write(pendingFile, PendingRestore.switchTimeline(canonical));
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.scheduled(RemoteProtocol.Kind.SWITCH));
		} catch (Throwable t) {
			LOGGER.warn("Remote checkpoint switch failed for {}", worldDir, t);
			return genericError();
		}
	}

	private static byte[] handleRename(String timelineId, String rawName, Path worldDir) {
		String requested = timelineId == null ? "" : timelineId;
		try {
			CheckpointStore store = new CheckpointStore(worldDir);
			List<Timeline> timelines = store.listTimelines();
			String canonical = null;
			for (Timeline timeline : timelines) {
				if (!timeline.current() && timeline.id().equals(requested)) {
					canonical = timeline.id();
					break;
				}
			}
			if (canonical == null) {
				return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(TIMELINE_NOT_FOUND));
			}
			String cleanName;
			try {
				cleanName = CheckpointStore.validateTimelineName(rawName);
			} catch (IllegalArgumentException e) {
				return validationError(e);
			}
			String normalized = CheckpointStore.timelineNameKey(cleanName);
			for (Timeline timeline : timelines) {
				if (!timeline.id().equals(canonical)
						&& CheckpointStore.timelineNameKey(timeline.name()).equals(normalized)) {
					return validationError(new IllegalArgumentException(
							CheckpointStore.duplicateTimelineNameMessage(timeline.name())));
				}
			}
			store.renameTimeline(canonical, cleanName);
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.renamed());
		} catch (Throwable t) {
			LOGGER.warn("Remote checkpoint rename failed for {}", worldDir, t);
			return genericError();
		}
	}

	private static byte[] handleDelete(String rawHash, String expectedMainTop, Path worldDir) {
		try {
			CheckpointStore store = new CheckpointStore(worldDir);
			List<Checkpoint> checkpoints = store.listCheckpoints();
			String currentTop = checkpoints.isEmpty() ? null : checkpoints.get(0).hash();
			if (currentTop == null || !currentTop.equals(expectedMainTop)) {
				return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(LIST_CHANGED));
			}
			String canonical = null;
			for (Checkpoint checkpoint : checkpoints) {
				if (checkpoint.hash().equals(rawHash)) {
					canonical = checkpoint.hash();
					break;
				}
			}
			if (canonical == null) {
				return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(CHECKPOINT_NOT_FOUND));
			}
			int removed = store.deleteCheckpoint(canonical);
			boolean emptied = false;
			try {
				emptied = store.listCheckpoints().isEmpty();
			} catch (Throwable rereadError) {
				LOGGER.warn("Could not reread checkpoints after remote delete of {}", worldDir, rereadError);
			}
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.deleted(removed, emptied));
		} catch (Throwable t) {
			LOGGER.warn("Remote checkpoint delete failed for {}", worldDir, t);
			return genericError();
		}
	}

	private static byte[] validationError(IllegalArgumentException e) {
		String message = e.getMessage() == null ? CheckpointText.error(null)
				: e.getMessage().replace("\u00a7", "section sign");
		return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(
				CheckpointText.cleanDisplay(CheckpointText.truncate(message, 180))));
	}

	private static byte[] genericError() {
		return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(CheckpointText.error(null)));
	}

	private static List<Timeline> sanitizeTimelines(List<Timeline> timelines) {
		List<Timeline> sanitized = new ArrayList<>(timelines.size());
		for (Timeline timeline : timelines) {
			String id = sanitize(timeline.id(), 64);
			String name = sanitize(timeline.name(), 200);
			sanitized.add(new Timeline(id, name, timeline.current()));
		}
		return List.copyOf(sanitized);
	}

	private static List<Checkpoint> sanitizeCheckpoints(List<Checkpoint> checkpoints) {
		List<Checkpoint> sanitized = new ArrayList<>(checkpoints.size());
		for (Checkpoint checkpoint : checkpoints) {
			String hash = sanitize(checkpoint.hash(), 128);
			String date = sanitize(checkpoint.date(), 64);
			String message = sanitize(checkpoint.message(), 200);
			sanitized.add(new Checkpoint(hash, date, message));
		}
		return List.copyOf(sanitized);
	}

	private static String sanitize(String value, int maxCodePoints) {
		if (value == null) {
			return "";
		}
		return CheckpointText.truncate(CheckpointText.cleanDisplay(value), maxCodePoints);
	}
}
