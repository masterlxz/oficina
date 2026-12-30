package dev.masterlxz.oficina.checkpoint;

import dev.masterlxz.oficina.checkpoint.client.CheckpointColors;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckpointColorsTest {
	@Test
	void allTextColorsAreOpaque() {
		List<Integer> colors = List.of(
				CheckpointColors.WHITE, CheckpointColors.GRAY, CheckpointColors.DARK_GRAY,
				CheckpointColors.RED, CheckpointColors.YELLOW, CheckpointColors.GREEN);
		for (int color : colors) {
			assertEquals(0xFF, color >>> 24, "color without alpha would be invisible in GuiGraphicsExtractor: " + Integer.toHexString(color));
			assertTrue((color & 0xFFFFFF) != 0);
		}
	}

	@Test
	void timelineFillColorsHaveVisibleAlpha() {
		List<Integer> colors = List.of(
				CheckpointColors.CARD, CheckpointColors.CARD_HOVER, CheckpointColors.CARD_SELECTED,
				CheckpointColors.CARD_BORDER, CheckpointColors.CARD_BORDER_SELECTED, CheckpointColors.CARD_BORDER_CURRENT,
				CheckpointColors.TIMELINE_LINE, CheckpointColors.NODE,
				CheckpointColors.NODE_CURRENT, CheckpointColors.NODE_SELECTED);
		for (int color : colors) {
			assertTrue((color >>> 24) != 0, "fill color must have alpha: " + Integer.toHexString(color));
		}
	}

	@Test
	void currentBorderIsOpaqueAndDistinctFromOtherBorders() {
		assertEquals(0xFF, CheckpointColors.CARD_BORDER_CURRENT >>> 24);
		assertNotEquals(CheckpointColors.CARD_BORDER_CURRENT, CheckpointColors.CARD_BORDER);
		assertNotEquals(CheckpointColors.CARD_BORDER_CURRENT, CheckpointColors.CARD_BORDER_SELECTED);
	}
}
