package dev.masterlxz.oficina.checkpoint.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Shared "oficina à noite" panels and accents drawn behind the vanilla checkpoint widgets. */
final class CheckpointChrome {
	static final int HEADER_X = 8;
	static final int HEADER_Y = 4;
	static final int HEADER_HEIGHT = 22;
	static final int NOTE_X = 16;
	static final int ACCENT_WIDTH = 3;
	static final int DASH_ON = 4;
	static final int DASH_PERIOD = 7;
	static final int FOOTER_HEIGHT = 51;
	static final int FOOTER_BOTTOM_OFFSET = 55;

	private CheckpointChrome() {
	}

	/** Translucent panel with a border and a colored left accent (site ticket/profile style). */
	static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int accentColor) {
		if (width <= 0 || height <= 0) {
			return;
		}
		graphics.fill(x, y, x + width, y + height, CheckpointColors.CARD);
		graphics.outline(x, y, width, height, CheckpointColors.CARD_BORDER);
		int accent = Math.min(ACCENT_WIDTH, width);
		graphics.fill(x, y, x + accent, y + height, accentColor);
	}

	static void header(GuiGraphicsExtractor graphics, int width) {
		panel(graphics, HEADER_X, HEADER_Y, width - 2 * HEADER_X, HEADER_HEIGHT, CheckpointColors.BRASS);
	}

	static void note(GuiGraphicsExtractor graphics, int width, int y, int height, int accentColor) {
		panel(graphics, HEADER_X, y, width - 2 * NOTE_X, height, accentColor);
	}

	/** Returns {x, y, width, height} for the footer panel, or null when there is no room for it. */
	static int[] footerPanel(int width, int height, int contentBottom) {
		int panelWidth = width - 2 * HEADER_X;
		if (height <= 120 || height - FOOTER_BOTTOM_OFFSET <= contentBottom || panelWidth <= 0) {
			return null;
		}
		return new int[] {HEADER_X, height - FOOTER_BOTTOM_OFFSET, panelWidth, FOOTER_HEIGHT};
	}

	static void footer(GuiGraphicsExtractor graphics, int width, int height, int contentBottom) {
		int[] bounds = footerPanel(width, height, contentBottom);
		if (bounds == null) {
			return;
		}
		panel(graphics, bounds[0], bounds[1], bounds[2], bounds[3], CheckpointColors.BRASS);
	}

	static void dashedLine(GuiGraphicsExtractor graphics, int x, int fromY, int toY, int color) {
		if (toY <= fromY) {
			return;
		}
		for (int y = fromY; y < toY; y += DASH_PERIOD) {
			int end = Math.min(y + DASH_ON, toY);
			graphics.fill(x - 1, y, x + 1, end, color);
		}
	}
}
