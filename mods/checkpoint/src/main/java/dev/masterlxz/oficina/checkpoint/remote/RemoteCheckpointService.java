package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.Timeline;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Server-side validation and execution of remote checkpoint requests. */
public final class RemoteCheckpointService {
	public static final String NEED_CHEATS = "You need cheats to use Checkpoints.";
	public static final String TOO_LARGE = "The checkpoint list is too large to show here.";

	private RemoteCheckpointService() {
	}

	public static byte[] handleRequest(byte[] requestData, boolean dedicated, boolean allowed, Path worldDir,
			Runnable saveWorld) {
		if (!dedicated) {
			return null;
		}
		RemoteProtocol.Request request;
		try {
			request = RemoteProtocol.decodeRequest(requestData);
		} catch (RuntimeException e) {
			return null;
		}
		if (!allowed) {
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(NEED_CHEATS));
		}
		try {
			if (request.kind() == RemoteProtocol.Kind.LIST) {
				return handleList(request.argument(), worldDir);
			}
			if (request.kind() == RemoteProtocol.Kind.SAVE) {
				return handleSave(request.argument(), worldDir, saveWorld);
			}
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error("Unknown request."));
		} catch (RemoteProtocol.ResponseTooLargeException e) {
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(TOO_LARGE));
		} catch (Throwable t) {
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(CheckpointText.error(t)));
		}
	}

	static byte[] encodeOrTooLarge(RemoteProtocol.Response response) {
		try {
			return RemoteProtocol.encodeResponse(response);
		} catch (RemoteProtocol.ResponseTooLargeException e) {
			return RemoteProtocol.encodeResponse(RemoteProtocol.Response.error(TOO_LARGE));
		}
	}

	private static byte[] handleList(String timelineArgument, Path worldDir) {
		CheckpointStore store = new CheckpointStore(worldDir);
		List<Timeline> timelines = store.listTimelines();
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
				mainTopHash = mainCheckpoints.get(0).hash();
			}
		}
		return encodeOrTooLarge(RemoteProtocol.Response.list(timelines, checkpoints, mainTopHash));
	}

	private static byte[] handleSave(String rawName, Path worldDir, Runnable saveWorld) {
		String name = CheckpointStore.validateName(rawName);
		if (saveWorld != null) {
			saveWorld.run();
		}
		Optional<String> hash = new CheckpointStore(worldDir).saveCheckpoint(name);
		return encodeOrTooLarge(RemoteProtocol.Response.save(hash.orElse(null)));
	}

	private static List<Checkpoint> sanitizeCheckpoints(List<Checkpoint> checkpoints) {
		List<Checkpoint> sanitized = new ArrayList<>(checkpoints.size());
		for (Checkpoint checkpoint : checkpoints) {
			String message = CheckpointText.cleanDisplay(CheckpointText.truncate(checkpoint.message(), 200));
			String date = CheckpointText.truncate(checkpoint.date(), 64);
			sanitized.add(new Checkpoint(checkpoint.hash(), date, message));
		}
		return List.copyOf(sanitized);
	}
}
