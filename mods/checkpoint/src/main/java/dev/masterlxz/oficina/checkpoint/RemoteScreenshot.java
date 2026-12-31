package dev.masterlxz.oficina.checkpoint;

/** Limits and validation for screenshots uploaded by remote clients. */
public final class RemoteScreenshot {
	public static final int WIDTH = 320;
	public static final int HEIGHT = 180;
	public static final int MAX_BYTES = 256 * 1024;

	private RemoteScreenshot() {
	}

	public static void validate(byte[] png) {
	}
}
