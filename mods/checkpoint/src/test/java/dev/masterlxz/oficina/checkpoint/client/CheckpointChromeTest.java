package dev.masterlxz.oficina.checkpoint.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CheckpointChromeTest {
	@Test
	void footerPanelUsesHeightAndContentBottomBoundaries() {
		assertNull(CheckpointChrome.footerPanel(427, 120, 0));
		assertArrayEquals(new int[] {8, 66, 411, 51}, CheckpointChrome.footerPanel(427, 121, 65));
		assertNull(CheckpointChrome.footerPanel(427, 121, 66));
		assertArrayEquals(new int[] {8, 121, 411, 51}, CheckpointChrome.footerPanel(427, 176, 120));
		assertNull(CheckpointChrome.footerPanel(427, 175, 120));
		assertNull(CheckpointChrome.footerPanel(427, 229, 174));
		assertArrayEquals(new int[] {8, 175, 411, 51}, CheckpointChrome.footerPanel(427, 230, 174));
		assertArrayEquals(new int[] {8, 184, 411, 51}, CheckpointChrome.footerPanel(427, 239, 174));
		assertArrayEquals(new int[] {8, 185, 411, 51}, CheckpointChrome.footerPanel(427, 240, 174));
	}

	@Test
	void footerPanelRequiresPositivePanelWidth() {
		assertNull(CheckpointChrome.footerPanel(16, 240, 0));
		assertArrayEquals(new int[] {8, 185, 1, 51}, CheckpointChrome.footerPanel(17, 240, 0));
	}
}
