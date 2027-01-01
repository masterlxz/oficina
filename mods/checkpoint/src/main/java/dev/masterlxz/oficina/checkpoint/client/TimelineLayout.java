package dev.masterlxz.oficina.checkpoint.client;

/** Layout and hit-testing of the checkpoint timeline (pure math, no Minecraft types). */
public final class TimelineLayout {
	public static final int PER_PAGE = 3;
	public static final int ROW_START = 84;
	public static final int ROW_HEIGHT = 28;
	public static final int CARD_HEIGHT = 24;
	public static final int LINE_X = 44;
	public static final int HIT_LEFT = LINE_X - 4;
	public static final int CARD_LEFT = 56;
	public static final int CARD_RIGHT_MARGIN = 16;
	public static final int TABS_PER_PAGE = 4;
	public static final int TAB_LEFT = 24;
	public static final int TAB_Y = 56;
	public static final int TAB_HEIGHT = 16;
	public static final int TAB_GAP = 4;
	public static final int TAB_MAX_WIDTH = 120;
	public static final int ACTION_BUTTON_HEIGHT = 20;
	public static final int ACTION_BUTTON_BOTTOM_OFFSET = 28;
	public static final int CONFIRM_BUTTON_BOTTOM_OFFSET = 52;
	public static final int SECONDARY_ROW_BOTTOM_OFFSET = 52;
	public static final int SECONDARY_ROW_GAP = 10;
	public static final int SECONDARY_BUTTON_MIN_WIDTH = 40;
	public static final int SECONDARY_BUTTON_MAX_WIDTH = 80;
	public static final int EDIT_BUTTON_MAX_WIDTH = 160;
	public static final int THUMB_WIDTH = 32;
	public static final int THUMB_HEIGHT = 18;
	public static final int THUMB_RIGHT_MARGIN = 4;
	public static final int THUMB_GAP = 4;
	public static final int TEXT_LEFT_PADDING = 8;
	public static final int TEXT_RIGHT_PADDING = 8;
	public static final int MIN_TEXT_WIDTH = 20;

	private TimelineLayout() {
	}

	public static int totalTabPages(int count) {
		return Math.max(1, (count + TABS_PER_PAGE - 1) / TABS_PER_PAGE);
	}

	public static int clampTabPage(int page, int count) {
		int max = totalTabPages(count) - 1;
		if (page < 0) {
			return 0;
		}
		return Math.min(page, max);
	}

	public static int tabStart(int page, int count) {
		return clampTabPage(page, count) * TABS_PER_PAGE;
	}

	public static int tabEnd(int page, int count) {
		return Math.min(count, tabStart(page, count) + TABS_PER_PAGE);
	}

	public static int tabWidth(int screenWidth, int count) {
		int visible = Math.min(TABS_PER_PAGE, Math.max(0, count));
		int available = screenWidth - 2 * TAB_LEFT - TAB_GAP * Math.max(0, visible - 1);
		if (visible == 0 || available <= 0) {
			return 0;
		}
		return Math.min(TAB_MAX_WIDTH, available / visible);
	}

	public static int tabX(int screenWidth, int count, int position) {
		return TAB_LEFT + position * (tabWidth(screenWidth, count) + TAB_GAP);
	}

	public static int tabHitTest(int screenWidth, int count, int tabPage, double mouseX, double mouseY) {
		if (count <= 0 || mouseY < TAB_Y || mouseY >= TAB_Y + TAB_HEIGHT) {
			return -1;
		}
		int clamped = clampTabPage(tabPage, count);
		int start = tabStart(clamped, count);
		int end = tabEnd(clamped, count);
		int width = tabWidth(screenWidth, count);
		for (int i = start; i < end; i++) {
			int x = tabX(screenWidth, count, i - start);
			if (mouseX >= x && mouseX < x + width) {
				return i;
			}
		}
		return -1;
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

	public static int secondaryRowButtonCount(boolean paginated, boolean remote, boolean canEdit) {
		if (!paginated) {
			return 1;
		}
		return !remote && canEdit ? 3 : 2;
	}

	public static int secondaryRowButtonWidth(int screenWidth, int count) {
		int available = Math.max(count * SECONDARY_BUTTON_MIN_WIDTH + (count - 1) * SECONDARY_ROW_GAP,
				screenWidth - 8 - (count - 1) * SECONDARY_ROW_GAP);
		int width = available / count;
		int max = count == 1 ? EDIT_BUTTON_MAX_WIDTH : SECONDARY_BUTTON_MAX_WIDTH;
		return Math.min(max, Math.max(SECONDARY_BUTTON_MIN_WIDTH, width));
	}

	public static int secondaryRowStart(int screenWidth, int count, int buttonWidth) {
		int total = count * buttonWidth + (count - 1) * SECONDARY_ROW_GAP;
		return Math.max(4, (screenWidth - total) / 2);
	}

	public static int secondaryRowButtonX(int screenWidth, int count, int index, int buttonWidth) {
		return secondaryRowStart(screenWidth, count, buttonWidth) + index * (buttonWidth + SECONDARY_ROW_GAP);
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

	public static boolean fitsThumbnail(int screenWidth) {
		return thumbnailX(screenWidth) - THUMB_GAP >= CARD_LEFT + TEXT_LEFT_PADDING + MIN_TEXT_WIDTH;
	}

	public static int thumbnailX(int screenWidth) {
		return cardRight(screenWidth) - THUMB_RIGHT_MARGIN - THUMB_WIDTH;
	}

	public static int thumbnailY(int row) {
		return rowY(row) + (CARD_HEIGHT - THUMB_HEIGHT) / 2;
	}

	public static int textMaxWidth(int screenWidth, boolean hasThumbnail) {
		int right = hasThumbnail && fitsThumbnail(screenWidth)
				? thumbnailX(screenWidth) - THUMB_GAP : cardRight(screenWidth);
		return Math.max(MIN_TEXT_WIDTH, right - (CARD_LEFT + TEXT_LEFT_PADDING) - TEXT_RIGHT_PADDING);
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
			if (mouseY >= y && mouseY < y + CARD_HEIGHT) {
				return i;
			}
		}
		return -1;
	}
}
