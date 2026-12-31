package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.PendingRestore;
import dev.masterlxz.oficina.checkpoint.Timeline;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Server-side validation and execution of remote checkpoint requests. */
public final class RemoteCheckpointService {
	public static final String NEED_CHEATS = "You need cheats to use Checkpoints.";
	public static final String TOO_LARGE = "The checkpoint list is too large to show here.";
	public static final String CHECKPOINT_NOT_FOUND = "Could not find that checkpoint.";
	public static final String TIMELINE_NOT_FOUND = "Could not find that timeline.";
	public static final String LIST_CHANGED = "The checkpoint list changed. Reopen Checkpoints and try again.";
	public static final int FEATURES = RemoteProtocol.FEATURE_THUMBNAILS | RemoteProtocol.FEATURE_SCREENSHOT;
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
			case SAVE_SCREENSHOT, THUMBNAILS -> notImplemented();
		};
	}

	private static byte[] notImplemented() {
		return genericError();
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
			String normalized = cleanName.toLowerCase(java.util.Locale.ROOT);
			for (Timeline timeline : timelines) {
				if (!timeline.id().equals(canonical)
						&& timeline.name().toLowerCase(java.util.Locale.ROOT).equals(normalized)) {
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
