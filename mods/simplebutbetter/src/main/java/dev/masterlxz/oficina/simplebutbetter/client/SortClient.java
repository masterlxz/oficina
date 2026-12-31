package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.SortMode;

/** Adds the 20x20 sort buttons to vanilla storage container screens. */
public final class SortClient {
	static final int BUTTON_SIZE = 20;
	static final int GAP = 2;
	static final int MARGIN = 6;
	static final String ROWS_GLYPH = "";
	static final String COLUMNS_GLYPH = "";

	private SortClient() {
	}

	public static void register() {
	}

	static int[] buttonPositions(int left, int top, int imageWidth) {
		return new int[] {0, 0, 0, 0};
	}

	static void sendSort(SortMode mode) {
	}
}
