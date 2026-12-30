package dev.masterlxz.oficina.checkpoint.client;

/** Pure geometry helpers for fitting a screenshot into the timeline thumbnail. */
public final class ScreenshotGeometry {
	public record Crop(int x, int y, int width, int height) {
	}

	private ScreenshotGeometry() {
	}

	/** Center-crops an image to the target aspect ratio. */
	public static Crop centerCrop(int imageWidth, int imageHeight, int targetWidth, int targetHeight) {
		if (imageWidth <= 0 || imageHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) {
			throw new IllegalArgumentException("Image and target sizes must be positive.");
		}
		long imageScaled = (long) imageWidth * targetHeight;
		long targetScaled = (long) imageHeight * targetWidth;
		int cropWidth = imageWidth;
		int cropHeight = imageHeight;
		if (imageScaled < targetScaled) {
			cropWidth = (int) Math.max(1, Math.min(imageWidth,
					Math.round((double) imageHeight * targetWidth / targetHeight)));
		} else if (imageScaled < targetScaled) {
			cropHeight = (int) Math.max(1, Math.min(imageHeight,
					Math.round((double) imageWidth * targetHeight / targetWidth)));
		}
		int x = (imageWidth - cropWidth) / 2;
		int y = (imageHeight - cropHeight) / 2;
		return new Crop(x, y, cropWidth, cropHeight);
	}
}
