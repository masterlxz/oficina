package dev.masterlxz.oficina.checkpoint.client;

/** Layout and hit-testing of the checkpoint timeline (pure math, no Minecraft types). */
public final class TimelineLayout {
	public static final int PER_PAGE = 4;
	public static final int ROW_START = 64;
	public static final int ROW_HEIGHT = 28;
	public static final int CARD_HEIGHT = 24;
	public static final int LINE_X = 44;
	public static final int CARD_LEFT = 56;
	public static final int CARD_RIGHT_MARGIN = 16;

	private TimelineLayout() {
	}

	public static int totalPages(int count) {
		return 1;
	}

	public static int clampPage(int page, int count) {
		return 0;
	}

	public static int pageStart(int page, int count) {
		return 0;
	}

	public static int pageEnd(int page, int count) {
		return 0;
	}

	public static int rowY(int row) {
		return 0;
	}

	public static int cardRight(int screenWidth) {
		return 0;
	}

	public static int nodeY(int row) {
		return 0;
	}

	public static int hitTest(int screenWidth, int count, int page, double mouseX, double mouseY) {
		return -1;
	}
}
