package dev.masterlxz.oficina.checkpoint.client;

/** Pure geometry helpers for fitting a screenshot into the timeline thumbnail. */
public final class ScreenshotGeometry {
	public record Crop(int x, int y, int width, int height) {
	}

	private ScreenshotGeometry() {
	}

	/** Center-crops an image to the target aspect ratio. */
	public static Crop centerCrop(int imageWidth, int imageHeight, int targetWidth, int targetHeight) {
		// Skeleton: implemented after the red test round.
		return new Crop(0, 0, 0, 0);
	}
}
