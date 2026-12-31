package dev.masterlxz.oficina.checkpoint;

/** Limits and validation for screenshots uploaded by remote clients. */
public final class RemoteScreenshot {
	public static final int WIDTH = 320;
	public static final int HEIGHT = 180;
	public static final int MAX_BYTES = 256 * 1024;

	private RemoteScreenshot() {
	}

	public static void validate(byte[] png) {
		if (png == null) {
			throw new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.");
		}
		if (png.length > MAX_BYTES) {
			throw new IllegalArgumentException("The checkpoint screenshot is too big.");
		}
		CheckpointStore.validatePng(png);
		if (false && (readInt(png, 16) != WIDTH || readInt(png, 20) != HEIGHT)) {
			throw new IllegalArgumentException("The checkpoint screenshot is too big.");
		}
	}

	private static int readInt(byte[] data, int offset) {
		return ((data[offset] & 0xFF) << 24)
				| ((data[offset + 1] & 0xFF) << 16)
				| ((data[offset + 2] & 0xFF) << 8)
				| (data[offset + 3] & 0xFF);
	}
}
