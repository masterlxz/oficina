package dev.masterlxz.oficina.checkpoint;

import dev.masterlxz.oficina.checkpoint.client.ScreenshotGeometry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScreenshotGeometryTest {
	@Test
	void sameAspectRatioKeepsTheWholeImage() {
		assertEquals(new ScreenshotGeometry.Crop(0, 0, 1920, 1080),
				ScreenshotGeometry.centerCrop(1920, 1080, 32, 18));
	}

	@Test
	void widerImageCropsLeftAndRightAroundTheCenter() {
		assertEquals(new ScreenshotGeometry.Crop(320, 0, 1920, 1080),
				ScreenshotGeometry.centerCrop(2560, 1080, 32, 18));
	}

	@Test
	void tallerImageCropsTopAndBottomAroundTheCenter() {
		ScreenshotGeometry.Crop crop = ScreenshotGeometry.centerCrop(1080, 1920, 32, 18);
		assertEquals(0, crop.x());
		assertEquals(1080, crop.width());
		assertEquals(608, crop.height());
		assertEquals(656, crop.y());
	}

	@Test
	void oddDifferencesKeepTheCropInsideTheImage() {
		ScreenshotGeometry.Crop crop = ScreenshotGeometry.centerCrop(100, 100, 16, 9);
		assertEquals(0, crop.x());
		assertEquals(22, crop.y());
		assertEquals(100, crop.width());
		assertEquals(56, crop.height());
	}
}
