package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.RemoteScreenshot;
import dev.masterlxz.oficina.checkpoint.Timeline;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Wire format for the client/server checkpoint requests (protocol versioned). */
public final class RemoteProtocol {
	public static final byte VERSION = 1;
	public static final int MAX_REQUEST_BYTES = 1024;
	public static final int MAX_RESPONSE_BYTES = 1_048_576;
	public static final int MAX_CHUNK_BYTES = 4096;
	public static final int MAX_CHUNKS = MAX_RESPONSE_BYTES / MAX_CHUNK_BYTES;
	public static final int MAX_STRING_BYTES = 2048;
	public static final int MAX_TIMELINES = 1024;
	public static final int MAX_CHECKPOINTS = 8192;
	public static final int MAX_THUMBNAILS = 3;
	public static final int MAX_UPLOAD_CHUNKS = 72;
	public static final int MAX_UPLOAD_REQUEST_BYTES = MAX_UPLOAD_CHUNKS * MAX_CHUNK_BYTES;
	public static final int FEATURE_THUMBNAILS = 1;
	public static final int FEATURE_SCREENSHOT = 2;
	public static final int FEATURE_EDIT = 4;

	public enum Kind {
		LIST((byte) 1),
		SAVE((byte) 2),
		GO_BACK((byte) 3),
		SWITCH((byte) 4),
		RENAME((byte) 5),
		DELETE((byte) 6),
		CAPABILITY((byte) 7),
		SAVE_SCREENSHOT((byte) 8),
		THUMBNAILS((byte) 9),
		EDIT((byte) 10);

		private final byte id;

		Kind(byte id) {
			this.id = id;
		}

		public byte id() {
			return id;
		}

		public static Kind fromId(byte id) {
			for (Kind kind : values()) {
				if (kind.id == id) {
					return kind;
				}
			}
			throw new IllegalArgumentException("Unknown kind.");
		}
	}

	public record Request(Kind kind, String argument, String secondArgument, byte[] screenshot) {
	}

	public record Thumbnail(String hash, byte[] png) {
	}

	public record Response(boolean ok, String error, Kind kind, List<Timeline> timelines,
			List<Checkpoint> checkpoints, String mainTopHash, String saveHash, int deletedCount, boolean emptied,
			boolean allowed, int features, String screenshotError, List<Thumbnail> thumbnails) {
		public static Response error(String error) {
			return new Response(false, error, null, List.of(), List.of(), null, null, 0, false, false, 0, null, List.of());
		}

		public static Response list(List<Timeline> timelines, List<Checkpoint> checkpoints, String mainTopHash) {
			return new Response(true, null, Kind.LIST, List.copyOf(timelines), List.copyOf(checkpoints),
					mainTopHash, null, 0, false, false, 0, null, List.of());
		}

		public static Response save(String saveHash) {
			return new Response(true, null, Kind.SAVE, List.of(), List.of(), null, saveHash, 0, false, false, 0, null, List.of());
		}

		public static Response scheduled(Kind kind) {
			if (kind != Kind.GO_BACK && kind != Kind.SWITCH) {
				throw new IllegalArgumentException("Not a scheduled action kind.");
			}
			return new Response(true, null, kind, List.of(), List.of(), null, null, 0, false, false, 0, null, List.of());
		}

		public static Response renamed() {
			return new Response(true, null, Kind.RENAME, List.of(), List.of(), null, null, 0, false, false, 0, null, List.of());
		}

		public static Response deleted(int count, boolean emptied) {
			if (count < 1) {
				throw new IllegalArgumentException("Invalid delete count.");
			}
			return new Response(true, null, Kind.DELETE, List.of(), List.of(), null, null, count, emptied,
					false, 0, null, List.of());
		}

		public static Response capability(boolean allowed, int features) {
			if (features < 0) {
				throw new IllegalArgumentException("Invalid capability features.");
			}
			return new Response(true, null, Kind.CAPABILITY, List.of(), List.of(), null, null, 0, false,
					allowed, features, null, List.of());
		}

		public static Response saveWithScreenshot(String saveHash, String screenshotError) {
			return new Response(true, null, Kind.SAVE_SCREENSHOT, List.of(), List.of(), null, saveHash,
					0, false, false, 0, screenshotError, List.of());
		}

		public static Response thumbnails(List<Thumbnail> thumbnails) {
			return new Response(true, null, Kind.THUMBNAILS, List.of(), List.of(), null, null,
					0, false, false, 0, null, List.copyOf(thumbnails));
		}

		public static Response edited(String screenshotError) {
			return new Response(true, null, Kind.EDIT, List.of(), List.of(), null, null,
					0, false, false, 0, screenshotError, List.of());
		}
	}

	public static class ResponseTooLargeException extends IllegalArgumentException {
		public ResponseTooLargeException(String message) {
			super(message);
		}
	}

	private RemoteProtocol() {
	}

	public static byte[] encodeRequest(Kind kind, String argument) {
		return encodeRequest(kind, argument, null, null);
	}

	public static byte[] encodeRequest(Kind kind, String argument, String secondArgument) {
		return encodeRequest(kind, argument, secondArgument, null);
	}

	public static byte[] encodeRequest(Kind kind, String argument, String secondArgument, byte[] screenshot) {
		if (kind == null) {
			throw new IllegalArgumentException("Missing request kind.");
		}
		if (argument == null) {
			throw new IllegalArgumentException("Missing request argument.");
		}
		boolean twoArguments = kind == Kind.RENAME || kind == Kind.DELETE || kind == Kind.EDIT;
		boolean screenshotRequired = kind == Kind.SAVE_SCREENSHOT;
		boolean screenshotAllowed = screenshotRequired || kind == Kind.EDIT;
		if (twoArguments && secondArgument == null) {
			throw new IllegalArgumentException("Missing request argument.");
		}
		if (!twoArguments && secondArgument != null) {
			throw new IllegalArgumentException("Unexpected request argument.");
		}
		if (kind == Kind.CAPABILITY && !argument.isEmpty()) {
			throw new IllegalArgumentException("Unexpected request argument.");
		}
		if (screenshotRequired && screenshot == null) {
			throw new IllegalArgumentException("Missing request argument.");
		}
		if (!screenshotAllowed && screenshot != null) {
			throw new IllegalArgumentException("Unexpected request argument.");
		}
		if (screenshot != null && screenshot.length == 0) {
			throw new IllegalArgumentException("Missing request argument.");
		}
		if (screenshot != null && screenshot.length > RemoteScreenshot.MAX_BYTES) {
			throw new IllegalArgumentException("Screenshot is too large.");
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(VERSION & 0xFF);
		out.write(kind.id() & 0xFF);
		writeString(out, argument, MAX_STRING_BYTES);
		if (twoArguments) {
			writeString(out, secondArgument, MAX_STRING_BYTES);
		}
		if (kind == Kind.EDIT) {
			out.write(screenshot != null ? 1 : 0);
		}
		if (screenshot != null) {
			writeBytes(out, screenshot);
		}
		byte[] bytes = out.toByteArray();
		int maxBytes = screenshot != null ? MAX_UPLOAD_REQUEST_BYTES : MAX_REQUEST_BYTES;
		if (bytes.length > maxBytes) {
			throw new IllegalArgumentException("Request is too large.");
		}
		return bytes;
	}

	public static Request decodeRequest(byte[] data) {
		if (data == null) {
			throw new IllegalArgumentException("Missing request data.");
		}
		if (data.length > MAX_UPLOAD_REQUEST_BYTES) {
			throw new IllegalArgumentException("Request is too large.");
		}
		Reader in = new Reader(data);
		byte version = (byte) in.readByte();
		if (version != VERSION) {
			throw new IllegalArgumentException("Unsupported protocol version.");
		}
		Kind kind = Kind.fromId((byte) in.readByte());
		if (kind != Kind.SAVE_SCREENSHOT && kind != Kind.EDIT && data.length > MAX_REQUEST_BYTES) {
			throw new IllegalArgumentException("Request is too large.");
		}
		String argument = in.readString(MAX_STRING_BYTES);
		if (kind == Kind.CAPABILITY && !argument.isEmpty()) {
			throw new IllegalArgumentException("Unexpected request argument.");
		}
		String secondArgument = (kind == Kind.RENAME || kind == Kind.DELETE || kind == Kind.EDIT)
				? in.readString(MAX_STRING_BYTES) : null;
		byte[] screenshot = null;
		if (kind == Kind.SAVE_SCREENSHOT) {
			int length = in.readInt();
			if (length < 1 || length > RemoteScreenshot.MAX_BYTES) {
				throw new IllegalArgumentException("Invalid screenshot length.");
			}
			screenshot = in.readBytes(length);
		} else if (false && kind == Kind.EDIT && in.readBoolean()) {
			int length = in.readInt();
			if (length < 1 || length > RemoteScreenshot.MAX_BYTES) {
				throw new IllegalArgumentException("Invalid screenshot length.");
			}
			screenshot = in.readBytes(length);
		}
		in.requireEnd();
		if (kind == Kind.EDIT && screenshot == null && data.length > MAX_REQUEST_BYTES) {
			throw new IllegalArgumentException("Request is too large.");
		}
		return new Request(kind, argument, secondArgument, screenshot);
	}

	public static byte[] encodeResponse(Response response) {
		if (response == null) {
			throw new IllegalArgumentException("Missing response.");
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(VERSION & 0xFF);
		if (!response.ok()) {
			out.write(0);
			writeString(out, response.error() == null ? "unknown error" : response.error(), MAX_STRING_BYTES);
		} else {
			if (response.kind() == null) {
				throw new IllegalArgumentException("Missing response kind.");
			}
			out.write(1);
			out.write(response.kind().id() & 0xFF);
			if (response.kind() == Kind.LIST) {
				List<Timeline> timelines = response.timelines() == null ? List.of() : response.timelines();
				List<Checkpoint> checkpoints = response.checkpoints() == null ? List.of() : response.checkpoints();
				if (timelines.size() > MAX_TIMELINES) {
					throw new ResponseTooLargeException("Too many timelines in the response.");
				}
				if (checkpoints.size() > MAX_CHECKPOINTS) {
					throw new ResponseTooLargeException("Too many checkpoints in the response.");
				}
				writeString(out, response.mainTopHash() == null ? "" : response.mainTopHash(), MAX_STRING_BYTES);
				writeInt(out, timelines.size());
				for (Timeline timeline : timelines) {
					writeString(out, timeline.id() == null ? "" : timeline.id(), MAX_STRING_BYTES);
					writeString(out, timeline.name() == null ? "" : timeline.name(), MAX_STRING_BYTES);
					out.write(timeline.current() ? 1 : 0);
				}
				writeInt(out, checkpoints.size());
				for (Checkpoint checkpoint : checkpoints) {
					writeString(out, checkpoint.hash() == null ? "" : checkpoint.hash(), MAX_STRING_BYTES);
					writeString(out, checkpoint.date() == null ? "" : checkpoint.date(), MAX_STRING_BYTES);
					writeString(out, checkpoint.message() == null ? "" : checkpoint.message(), MAX_STRING_BYTES);
				}
			} else if (response.kind() == Kind.SAVE) {
				writeString(out, response.saveHash() == null ? "" : response.saveHash(), MAX_STRING_BYTES);
			} else if (response.kind() == Kind.DELETE) {
				if (response.deletedCount() < 1) {
					throw new IllegalArgumentException("Invalid delete count.");
				}
				writeInt(out, response.deletedCount());
				out.write(response.emptied() ? 1 : 0);
			} else if (response.kind() == Kind.CAPABILITY) {
				if (response.features() < 0) {
					throw new IllegalArgumentException("Invalid capability features.");
				}
				out.write(response.allowed() ? 1 : 0);
				writeInt(out, response.features());
			} else if (response.kind() == Kind.SAVE_SCREENSHOT) {
				writeString(out, response.saveHash() == null ? "" : response.saveHash(), MAX_STRING_BYTES);
				writeString(out, response.screenshotError() == null ? "" : response.screenshotError(),
						MAX_STRING_BYTES);
			} else if (response.kind() == Kind.EDIT) {
				writeString(out, response.screenshotError() == null ? "" : response.screenshotError(),
						MAX_STRING_BYTES);
			} else if (response.kind() == Kind.THUMBNAILS) {
				List<Thumbnail> thumbnails = response.thumbnails() == null ? List.of() : response.thumbnails();
				if (thumbnails.size() > MAX_THUMBNAILS) {
					throw new ResponseTooLargeException("Too many thumbnails in the response.");
				}
				writeInt(out, thumbnails.size());
				for (Thumbnail thumbnail : thumbnails) {
					if (thumbnail == null) {
						throw new IllegalArgumentException("Invalid thumbnail.");
					}
					RemoteScreenshot.validate(thumbnail.png());
					writeString(out, thumbnail.hash() == null ? "" : thumbnail.hash(), MAX_STRING_BYTES);
					writeBytes(out, thumbnail.png());
				}
			} else if (response.kind() != Kind.GO_BACK && response.kind() != Kind.SWITCH
					&& response.kind() != Kind.RENAME) {
				throw new IllegalArgumentException("Unknown response kind.");
			}
		}
		byte[] bytes = out.toByteArray();
		if (bytes.length > MAX_RESPONSE_BYTES) {
			throw new ResponseTooLargeException("Response is too large.");
		}
		return bytes;
	}

	public static Response decodeResponse(byte[] data) {
		if (data == null) {
			throw new IllegalArgumentException("Missing response data.");
		}
		if (data.length > MAX_RESPONSE_BYTES) {
			throw new IllegalArgumentException("Response is too large.");
		}
		Reader in = new Reader(data);
		byte version = (byte) in.readByte();
		if (version != VERSION) {
			throw new IllegalArgumentException("Unsupported protocol version.");
		}
		int status = in.readByte();
		if (status == 0) {
			String error = sanitize(in.readString(MAX_STRING_BYTES), 180);
			if (error.isEmpty()) {
				error = CheckpointText.error(null);
			}
			in.requireEnd();
			return Response.error(error);
		}
		if (status != 1) {
			throw new IllegalArgumentException("Unknown response status.");
		}
		Kind kind = Kind.fromId((byte) in.readByte());
		if (kind == Kind.LIST) {
			String mainTopHash = sanitize(in.readString(MAX_STRING_BYTES), 128);
			if (mainTopHash.isEmpty()) {
				mainTopHash = null;
			}
			int timelineCount = in.readCount(MAX_TIMELINES);
			List<Timeline> timelines = new ArrayList<>(timelineCount);
			for (int i = 0; i < timelineCount; i++) {
				String id = sanitize(in.readString(MAX_STRING_BYTES), 64);
				String name = sanitize(in.readString(MAX_STRING_BYTES), 200);
				boolean current = in.readBoolean();
				timelines.add(new Timeline(id, name, current));
			}
			int checkpointCount = in.readCount(MAX_CHECKPOINTS);
			List<Checkpoint> checkpoints = new ArrayList<>(checkpointCount);
			for (int i = 0; i < checkpointCount; i++) {
				String hash = sanitize(in.readString(MAX_STRING_BYTES), 128);
				String date = sanitize(in.readString(MAX_STRING_BYTES), 64);
				String message = sanitize(in.readString(MAX_STRING_BYTES), 200);
				checkpoints.add(new Checkpoint(hash, date, message));
			}
			in.requireEnd();
			return new Response(true, null, Kind.LIST, List.copyOf(timelines), List.copyOf(checkpoints),
					mainTopHash, null, 0, false, false, 0, null, List.of());
		}
		if (kind == Kind.SAVE) {
			String saveHash = sanitize(in.readString(MAX_STRING_BYTES), 128);
			if (saveHash.isEmpty()) {
				saveHash = null;
			}
			in.requireEnd();
			return new Response(true, null, Kind.SAVE, List.of(), List.of(), null, saveHash, 0, false, false, 0, null, List.of());
		}
		if (kind == Kind.DELETE) {
			int deletedCount = in.readInt();
			if (deletedCount < 1) {
				throw new IllegalArgumentException("Invalid delete count.");
			}
			boolean emptied = in.readBoolean();
			in.requireEnd();
			return new Response(true, null, Kind.DELETE, List.of(), List.of(), null, null, deletedCount, emptied,
					false, 0, null, List.of());
		}
		if (kind == Kind.CAPABILITY) {
			boolean allowed = in.readBoolean();
			int features = in.readInt();
			if (features < 0) {
				throw new IllegalArgumentException("Invalid capability features.");
			}
			in.requireEnd();
			return new Response(true, null, Kind.CAPABILITY, List.of(), List.of(), null, null, 0, false,
					allowed, features, null, List.of());
		}
		if (kind == Kind.SAVE_SCREENSHOT) {
			String saveHash = sanitize(in.readString(MAX_STRING_BYTES), 128);
			if (saveHash.isEmpty()) {
				saveHash = null;
			}
			String screenshotError = sanitize(in.readString(MAX_STRING_BYTES), 180);
			if (screenshotError.isEmpty()) {
				screenshotError = null;
			}
			in.requireEnd();
			return Response.saveWithScreenshot(saveHash, screenshotError);
		}
		if (kind == Kind.EDIT) {
			String screenshotError = sanitize(in.readString(MAX_STRING_BYTES), 180);
			if (screenshotError.isEmpty()) {
				screenshotError = null;
			}
			in.requireEnd();
			return Response.edited(screenshotError);
		}
		if (kind == Kind.THUMBNAILS) {
			int count = in.readCount(MAX_THUMBNAILS);
			List<Thumbnail> thumbnails = new ArrayList<>(count);
			for (int i = 0; i < count; i++) {
				String hash = sanitize(in.readString(MAX_STRING_BYTES), 128);
				int length = in.readInt();
				if (length < 1 || length > RemoteScreenshot.MAX_BYTES) {
					throw new IllegalArgumentException("Invalid thumbnail length.");
				}
				byte[] png = in.readBytes(length);
				RemoteScreenshot.validate(png);
				thumbnails.add(new Thumbnail(hash, png));
			}
			in.requireEnd();
			return Response.thumbnails(thumbnails);
		}
		if (kind == Kind.GO_BACK || kind == Kind.SWITCH || kind == Kind.RENAME) {
			in.requireEnd();
			return new Response(true, null, kind, List.of(), List.of(), null, null, 0, false, false, 0, null, List.of());
		}
		throw new IllegalArgumentException("Unknown response kind.");
	}

	private static String sanitize(String value, int maxCodePoints) {
		if (value == null) {
			return "";
		}
		return CheckpointText.truncate(CheckpointText.cleanDisplay(value), maxCodePoints);
	}

	public static List<byte[]> splitUploadChunks(byte[] request) {
		if (request == null) {
			throw new IllegalArgumentException("Missing request data.");
		}
		if (request.length > MAX_UPLOAD_REQUEST_BYTES) {
			throw new IllegalArgumentException("Request is too large.");
		}
		int chunkCount = Math.max(1, (request.length + MAX_CHUNK_BYTES - 1) / MAX_CHUNK_BYTES);
		List<byte[]> chunks = new ArrayList<>(chunkCount);
		for (int i = 0; i < chunkCount; i++) {
			int start = i * MAX_CHUNK_BYTES;
			int end = Math.min(request.length, start + MAX_CHUNK_BYTES);
			chunks.add(Arrays.copyOfRange(request, start, end));
		}
		return List.copyOf(chunks);
	}

	public static List<byte[]> splitChunks(byte[] response) {
		if (response == null) {
			throw new IllegalArgumentException("Missing response data.");
		}
		if (response.length > MAX_RESPONSE_BYTES) {
			throw new ResponseTooLargeException("Response is too large.");
		}
		int chunkCount = Math.max(1, (response.length + MAX_CHUNK_BYTES - 1) / MAX_CHUNK_BYTES);
		List<byte[]> chunks = new ArrayList<>(chunkCount);
		for (int i = 0; i < chunkCount; i++) {
			int start = i * MAX_CHUNK_BYTES;
			int end = Math.min(response.length, start + MAX_CHUNK_BYTES);
			chunks.add(Arrays.copyOfRange(response, start, end));
		}
		return List.copyOf(chunks);
	}

	private static void writeInt(ByteArrayOutputStream out, int value) {
		out.write((value >>> 24) & 0xFF);
		out.write((value >>> 16) & 0xFF);
		out.write((value >>> 8) & 0xFF);
		out.write(value & 0xFF);
	}

	private static void writeBytes(ByteArrayOutputStream out, byte[] value) {
		writeInt(out, value.length);
		out.writeBytes(value);
	}

	private static void writeString(ByteArrayOutputStream out, String value, int maxBytes) {
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
		if (bytes.length > maxBytes) {
			throw new IllegalArgumentException("String is too long.");
		}
		writeInt(out, bytes.length);
		out.writeBytes(bytes);
	}

	private static final class Reader {
		private final byte[] data;
		private int pos;

		private Reader(byte[] data) {
			this.data = data;
		}

		private int readByte() {
			if (pos >= data.length) {
				throw new IllegalArgumentException("Truncated data.");
			}
			return data[pos++] & 0xFF;
		}

		private boolean readBoolean() {
			int value = readByte();
			if (value != 0 && value != 1) {
				throw new IllegalArgumentException("Invalid boolean.");
			}
			return value == 1;
		}

		private int readInt() {
			int value = 0;
			for (int i = 0; i < 4; i++) {
				value = (value << 8) | readByte();
			}
			return value;
		}

		private int readCount(int max) {
			int count = readInt();
			if (count < 0 || count > max) {
				throw new IllegalArgumentException("Invalid count.");
			}
			return count;
		}

		private byte[] readBytes(int length) {
			if (length < 0 || length > data.length - pos) {
				throw new IllegalArgumentException("Truncated data.");
			}
			byte[] bytes = Arrays.copyOfRange(data, pos, pos + length);
			pos += length;
			return bytes;
		}

		private String readString(int maxBytes) {
			int length = readInt();
			if (length < 0 || length > maxBytes) {
				throw new IllegalArgumentException("Invalid string length.");
			}
			return new String(readBytes(length), StandardCharsets.UTF_8);
		}

		private void requireEnd() {
			if (pos != data.length) {
				throw new IllegalArgumentException("Trailing data.");
			}
		}
	}
}
