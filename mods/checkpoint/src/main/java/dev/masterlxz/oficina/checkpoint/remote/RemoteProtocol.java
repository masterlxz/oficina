package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.Timeline;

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

	public enum Kind {
		LIST((byte) 1),
		SAVE((byte) 2);

		private final byte id;

		Kind(byte id) {
			this.id = id;
		}

		public byte id() {
			return id;
		}

		public static Kind fromId(byte id) {
			return LIST;
		}
	}

	public record Request(Kind kind, String argument) {
	}

	public record Response(boolean ok, String error, Kind kind, List<Timeline> timelines,
			List<Checkpoint> checkpoints, String mainTopHash, String saveHash) {
		public static Response error(String error) {
			return new Response(false, error, null, List.of(), List.of(), null, null);
		}

		public static Response list(List<Timeline> timelines, List<Checkpoint> checkpoints, String mainTopHash) {
			return new Response(true, null, Kind.LIST, List.copyOf(timelines), List.copyOf(checkpoints), mainTopHash, null);
		}

		public static Response save(String saveHash) {
			return new Response(true, null, Kind.SAVE, List.of(), List.of(), null, saveHash);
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
		return new byte[0];
	}

	public static Request decodeRequest(byte[] data) {
		return new Request(Kind.LIST, "");
	}

	public static byte[] encodeResponse(Response response) {
		return new byte[0];
	}

	public static Response decodeResponse(byte[] data) {
		return new Response(true, null, Kind.LIST, List.of(), List.of(), null, null);
	}

	public static List<byte[]> splitChunks(byte[] response) {
		return List.of();
	}
}
