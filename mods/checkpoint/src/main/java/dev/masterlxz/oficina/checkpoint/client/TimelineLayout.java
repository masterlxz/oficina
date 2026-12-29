package dev.masterlxz.oficina.checkpoint.client;

/** Layout and hit-testing of the checkpoint timeline (pure math, no Minecraft types). */
public final class TimelineLayout {
	public static final int PER_PAGE = 4;
	public static final int ROW_START = 64;
	public static final int ROW_HEIGHT = 28;
	public static final int CARD_HEIGHT = 24;
	public static final int LINE_X = 44;
	public static final int HIT_LEFT = LINE_X - 4;
	public static final int CARD_LEFT = 56;
	public static final int CARD_RIGHT_MARGIN = 16;

	private TimelineLayout() {
	}

	public static int totalPages(int count) {
		return Math.max(1, (count + PER_PAGE - 1) / PER_PAGE);
	}

	public static int clampPage(int page, int count) {
		int max = totalPages(count) - 1;
		if (page < 0) {
			return 0;
		}
		return Math.min(page, max);
	}

	public static int pageStart(int page, int count) {
		return clampPage(page, count) * PER_PAGE;
	}

	public static int pageEnd(int page, int count) {
		return Math.min(count, pageStart(page, count) + PER_PAGE);
	}

	public static int rowY(int row) {
		return ROW_START + row * ROW_HEIGHT;
	}

	public static int cardRight(int screenWidth) {
		return screenWidth - CARD_RIGHT_MARGIN;
	}

	public static int nodeY(int row) {
		return rowY(row) + CARD_HEIGHT / 2;
	}

	public static boolean hitX(int screenWidth, double mouseX) {
		return mouseX >= HIT_LEFT && mouseX < cardRight(screenWidth);
	}

	public static int hitTest(int screenWidth, int count, int page, double mouseX, double mouseY) {
		if (count <= 0 || !hitX(screenWidth, mouseX)) {
			return -1;
		}
		int clamped = clampPage(page, count);
		int start = pageStart(clamped, count);
		int end = pageEnd(clamped, count);
		for (int i = start; i < end; i++) {
			int y = rowY(i - start);
			if (mouseY >= y && mouseY <= y + CARD_HEIGHT) {
				return i;
			}
		}
		return -1;
	}
}
