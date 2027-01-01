package dev.masterlxz.oficina.checkpoint;

import dev.masterlxz.oficina.checkpoint.client.TimelineLayout;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimelineLayoutTest {
	@Test
	void pagesHoldThreeCheckpointsAndClampToTheValidRange() {
		assertEquals(1, TimelineLayout.totalPages(0));
		assertEquals(1, TimelineLayout.totalPages(1));
		assertEquals(1, TimelineLayout.totalPages(3));
		assertEquals(2, TimelineLayout.totalPages(4));
		assertEquals(2, TimelineLayout.totalPages(6));
		assertEquals(3, TimelineLayout.totalPages(7));
		assertEquals(0, TimelineLayout.clampPage(-2, 7));
		assertEquals(1, TimelineLayout.clampPage(1, 7));
		assertEquals(2, TimelineLayout.clampPage(7, 7));
		assertEquals(0, TimelineLayout.clampPage(3, 0));
	}

	@Test
	void pageRangesUseThreeItemsPerPage() {
		assertEquals(0, TimelineLayout.pageStart(0, 7));
		assertEquals(3, TimelineLayout.pageEnd(0, 7));
		assertEquals(3, TimelineLayout.pageStart(1, 7));
		assertEquals(6, TimelineLayout.pageEnd(1, 7));
		assertEquals(6, TimelineLayout.pageStart(2, 7));
		assertEquals(7, TimelineLayout.pageEnd(2, 7));
		assertEquals(3, TimelineLayout.pageStart(5, 5));
		assertEquals(5, TimelineLayout.pageEnd(5, 5));
		assertEquals(0, TimelineLayout.pageEnd(0, 0));
	}

	@Test
	void rowsAreStackedNewestOnTopWithGapAndCardBounds() {
		assertEquals(3, TimelineLayout.PER_PAGE);
		assertEquals(84, TimelineLayout.ROW_START);
		assertEquals(84, TimelineLayout.rowY(0));
		assertEquals(112, TimelineLayout.rowY(1));
		assertEquals(140, TimelineLayout.rowY(2));
		assertEquals(96, TimelineLayout.nodeY(0));
		assertEquals(124, TimelineLayout.nodeY(1));
		assertEquals(411, TimelineLayout.cardRight(427));
		assertEquals(40, TimelineLayout.HIT_LEFT);
	}

	@Test
	void hitTestMapsPointsToCheckpointIndicesOnTheCurrentPage() {
		int width = 427;
		int count = 7;

		assertEquals(0, TimelineLayout.hitTest(width, count, 0, TimelineLayout.LINE_X, 84));
		assertEquals(0, TimelineLayout.hitTest(width, count, 0, TimelineLayout.CARD_LEFT - 5, 84));
		assertEquals(0, TimelineLayout.hitTest(width, count, 0, TimelineLayout.CARD_LEFT, 84));
		assertEquals(0, TimelineLayout.hitTest(width, count, 0, TimelineLayout.cardRight(width) - 1, 84 + TimelineLayout.CARD_HEIGHT - 1));
		assertEquals(1, TimelineLayout.hitTest(width, count, 0, 100, 112));
		assertEquals(2, TimelineLayout.hitTest(width, count, 0, 100, 140));
		assertEquals(3, TimelineLayout.hitTest(width, count, 1, 100, 84));
		assertEquals(6, TimelineLayout.hitTest(width, count, 2, 100, 84));
	}

	@Test
	void hitTestIgnoresOutsideCardGapsAndEmptyPages() {
		int width = 427;
		int count = 7;

		assertEquals(-1, TimelineLayout.hitTest(width, count, 0, TimelineLayout.LINE_X - 5, 90));
		assertEquals(-1, TimelineLayout.hitTest(width, count, 0, TimelineLayout.cardRight(width), 90));
		assertEquals(-1, TimelineLayout.hitTest(width, count, 0, 100, 110));
		assertEquals(-1, TimelineLayout.hitTest(width, count, 0, 100, 83));
		assertEquals(-1, TimelineLayout.hitTest(width, 0, 0, 100, 90));
		assertEquals(-1, TimelineLayout.hitTest(width, 4, 1, 100, 112));
	}

	@Test
	void timelineTabsHoldFourPerPageAndClamp() {
		assertEquals(1, TimelineLayout.totalTabPages(0));
		assertEquals(1, TimelineLayout.totalTabPages(1));
		assertEquals(1, TimelineLayout.totalTabPages(4));
		assertEquals(2, TimelineLayout.totalTabPages(5));
		assertEquals(2, TimelineLayout.totalTabPages(8));
		assertEquals(3, TimelineLayout.totalTabPages(9));
		assertEquals(0, TimelineLayout.clampTabPage(-1, 9));
		assertEquals(1, TimelineLayout.clampTabPage(1, 9));
		assertEquals(2, TimelineLayout.clampTabPage(8, 9));
		assertEquals(0, TimelineLayout.clampTabPage(2, 0));
	}

	@Test
	void timelineTabRangesUseFourPerPage() {
		assertEquals(0, TimelineLayout.tabStart(0, 9));
		assertEquals(4, TimelineLayout.tabEnd(0, 9));
		assertEquals(4, TimelineLayout.tabStart(1, 9));
		assertEquals(8, TimelineLayout.tabEnd(1, 9));
		assertEquals(8, TimelineLayout.tabStart(2, 9));
		assertEquals(9, TimelineLayout.tabEnd(2, 9));
		assertEquals(4, TimelineLayout.tabStart(5, 5));
		assertEquals(5, TimelineLayout.tabEnd(5, 5));
		assertEquals(0, TimelineLayout.tabEnd(0, 0));
	}

	@Test
	void timelineTabBoxesFitTheRowAndCapWidth() {
		assertEquals(56, TimelineLayout.TAB_Y);
		assertEquals(16, TimelineLayout.TAB_HEIGHT);
		assertEquals(91, TimelineLayout.tabWidth(427, 4));
		assertEquals(120, TimelineLayout.tabWidth(427, 2));
		assertEquals(120, TimelineLayout.tabWidth(427, 1));
		assertEquals(0, TimelineLayout.tabWidth(427, 0));
		assertEquals(0, TimelineLayout.tabWidth(10, 4));
		assertEquals(24, TimelineLayout.tabX(427, 4, 0));
		assertEquals(119, TimelineLayout.tabX(427, 4, 1));
	}

	@Test
	void timelineTabHitTestMapsTabsOnTheCurrentPage() {
		int width = 427;
		int count = 9;

		assertEquals(0, TimelineLayout.tabHitTest(width, count, 0, 24, 56));
		assertEquals(0, TimelineLayout.tabHitTest(width, count, 0, 114, 71));
		assertEquals(1, TimelineLayout.tabHitTest(width, count, 0, 119, 56));
		assertEquals(3, TimelineLayout.tabHitTest(width, count, 0, 24 + 3 * 95, 60));
		assertEquals(4, TimelineLayout.tabHitTest(width, count, 1, 24, 60));
		assertEquals(8, TimelineLayout.tabHitTest(width, count, 2, 24, 60));
		assertEquals(-1, TimelineLayout.tabHitTest(width, count, 0, 23, 60));
		assertEquals(-1, TimelineLayout.tabHitTest(width, count, 0, 115, 60));
		assertEquals(-1, TimelineLayout.tabHitTest(width, count, 0, 24, 72));
		assertEquals(-1, TimelineLayout.tabHitTest(width, count, 0, 24, 55));
		assertEquals(-1, TimelineLayout.tabHitTest(width, 0, 0, 24, 60));
		assertEquals(-1, TimelineLayout.tabHitTest(width, 5, 1, 119, 60));
		assertEquals(0, TimelineLayout.tabHitTest(width, count, -5, 24, 60));
		assertEquals(8, TimelineLayout.tabHitTest(width, count, 99, 24, 60));
	}

	@Test
	void thumbnailFitsInsideCardAndShortensTextArea() {
		assertEquals(32, TimelineLayout.THUMB_WIDTH);
		assertEquals(18, TimelineLayout.THUMB_HEIGHT);
		assertEquals(375, TimelineLayout.thumbnailX(427));
		assertTrue(TimelineLayout.fitsThumbnail(427));
		assertFalse(TimelineLayout.fitsThumbnail(40));
		assertFalse(TimelineLayout.fitsThumbnail(139));
		assertTrue(TimelineLayout.fitsThumbnail(140));
		assertTrue(TimelineLayout.CARD_LEFT + TimelineLayout.TEXT_LEFT_PADDING
				+ TimelineLayout.textMaxWidth(140, true)
				<= TimelineLayout.thumbnailX(140) - TimelineLayout.THUMB_GAP);
		assertEquals(87, TimelineLayout.thumbnailY(0));
		assertEquals(115, TimelineLayout.thumbnailY(1));
		assertEquals(339, TimelineLayout.textMaxWidth(427, false));
		assertEquals(299, TimelineLayout.textMaxWidth(427, true));
		assertEquals(20, TimelineLayout.textMaxWidth(40, true));
	}

	@Test
	void confirmButtonsDoNotOverlapTheActionButtonRow() {
		assertTrue(TimelineLayout.CONFIRM_BUTTON_BOTTOM_OFFSET - TimelineLayout.ACTION_BUTTON_BOTTOM_OFFSET
				>= TimelineLayout.ACTION_BUTTON_HEIGHT);
	}

	@Test
	void editButtonRowDoesNotOverlapTheActionButtonRow() {
		assertTrue(TimelineLayout.SECONDARY_ROW_BOTTOM_OFFSET - TimelineLayout.ACTION_BUTTON_BOTTOM_OFFSET
				>= TimelineLayout.ACTION_BUTTON_HEIGHT);
	}

	@Test
	void secondaryRowButtonCountIncludesEditOnlyWhenLocalAndEditable() {
		assertEquals(3, TimelineLayout.secondaryRowButtonCount(true, false, true));
		assertEquals(2, TimelineLayout.secondaryRowButtonCount(true, true, true));
		assertEquals(2, TimelineLayout.secondaryRowButtonCount(true, false, false));
		assertEquals(1, TimelineLayout.secondaryRowButtonCount(false, false, true));
		assertEquals(1, TimelineLayout.secondaryRowButtonCount(false, true, false));
	}

	@Test
	void secondaryRowButtonsDoNotOverlapAndStayInsideTheScreen() {
		assertEquals(133, TimelineLayout.secondaryRowButtonX(427, 1, 0,
				TimelineLayout.secondaryRowButtonWidth(427, 1)));
		for (int screenWidth : List.of(160, 200, 280, 320, 427, 500)) {
			for (int count : List.of(2, 3)) {
				int buttonWidth = TimelineLayout.secondaryRowButtonWidth(screenWidth, count);
				int first = TimelineLayout.secondaryRowButtonX(screenWidth, count, 0, buttonWidth);
				int last = TimelineLayout.secondaryRowButtonX(screenWidth, count, count - 1, buttonWidth);
				assertTrue(first >= 4, "screen=" + screenWidth + " count=" + count);
				assertTrue(last + buttonWidth <= screenWidth, "screen=" + screenWidth + " count=" + count);
				for (int i = 1; i < count; i++) {
					int previousEnd = TimelineLayout.secondaryRowButtonX(screenWidth, count, i - 1, buttonWidth)
							+ buttonWidth;
					int nextStart = TimelineLayout.secondaryRowButtonX(screenWidth, count, i, buttonWidth);
					assertTrue(nextStart >= previousEnd + TimelineLayout.SECONDARY_ROW_GAP,
							"overlap at screen=" + screenWidth + " count=" + count + " index=" + i);
				}
			}
		}
		assertEquals(83, TimelineLayout.secondaryRowButtonX(427, 3, 0, 80));
		assertEquals(173, TimelineLayout.secondaryRowButtonX(427, 3, 1, 80));
		assertEquals(263, TimelineLayout.secondaryRowButtonX(427, 3, 2, 80));
	}
}
