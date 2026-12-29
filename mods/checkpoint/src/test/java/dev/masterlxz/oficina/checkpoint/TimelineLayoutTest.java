package dev.masterlxz.oficina.checkpoint;

import dev.masterlxz.oficina.checkpoint.client.TimelineLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TimelineLayoutTest {
	@Test
	void pagesHoldFourCheckpointsAndClampToTheValidRange() {
		assertEquals(1, TimelineLayout.totalPages(0));
		assertEquals(1, TimelineLayout.totalPages(1));
		assertEquals(1, TimelineLayout.totalPages(4));
		assertEquals(2, TimelineLayout.totalPages(5));
		assertEquals(2, TimelineLayout.totalPages(8));
		assertEquals(3, TimelineLayout.totalPages(9));
		assertEquals(0, TimelineLayout.clampPage(-2, 9));
		assertEquals(1, TimelineLayout.clampPage(1, 9));
		assertEquals(2, TimelineLayout.clampPage(7, 9));
		assertEquals(0, TimelineLayout.clampPage(3, 0));
	}

	@Test
	void pageRangesUseFourItemsPerPage() {
		assertEquals(0, TimelineLayout.pageStart(0, 9));
		assertEquals(4, TimelineLayout.pageEnd(0, 9));
		assertEquals(4, TimelineLayout.pageStart(1, 9));
		assertEquals(8, TimelineLayout.pageEnd(1, 9));
		assertEquals(8, TimelineLayout.pageStart(2, 9));
		assertEquals(9, TimelineLayout.pageEnd(2, 9));
		assertEquals(4, TimelineLayout.pageStart(5, 5));
		assertEquals(5, TimelineLayout.pageEnd(5, 5));
		assertEquals(0, TimelineLayout.pageEnd(0, 0));
	}

	@Test
	void rowsAreStackedNewestOnTopWithGapAndCardBounds() {
		assertEquals(64, TimelineLayout.rowY(0));
		assertEquals(92, TimelineLayout.rowY(1));
		assertEquals(120, TimelineLayout.rowY(2));
		assertEquals(148, TimelineLayout.rowY(3));
		assertEquals(76, TimelineLayout.nodeY(0));
		assertEquals(104, TimelineLayout.nodeY(1));
		assertEquals(411, TimelineLayout.cardRight(427));
		assertEquals(40, TimelineLayout.HIT_LEFT);
	}

	@Test
	void hitTestMapsPointsToCheckpointIndicesOnTheCurrentPage() {
		int width = 427;
		int count = 9;

		assertEquals(0, TimelineLayout.hitTest(width, count, 0, TimelineLayout.LINE_X, 64));
		assertEquals(0, TimelineLayout.hitTest(width, count, 0, TimelineLayout.CARD_LEFT - 5, 64));
		assertEquals(0, TimelineLayout.hitTest(width, count, 0, TimelineLayout.CARD_LEFT, 64));
		assertEquals(0, TimelineLayout.hitTest(width, count, 0, TimelineLayout.cardRight(width) - 1, 64 + TimelineLayout.CARD_HEIGHT - 1));
		assertEquals(1, TimelineLayout.hitTest(width, count, 0, 100, 92));
		assertEquals(3, TimelineLayout.hitTest(width, count, 0, 100, 148));
		assertEquals(4, TimelineLayout.hitTest(width, count, 1, 100, 64));
		assertEquals(8, TimelineLayout.hitTest(width, count, 2, 100, 64));
	}

	@Test
	void hitTestIgnoresOutsideCardGapsAndEmptyPages() {
		int width = 427;
		int count = 9;

		assertEquals(-1, TimelineLayout.hitTest(width, count, 0, TimelineLayout.LINE_X - 5, 70));
		assertEquals(-1, TimelineLayout.hitTest(width, count, 0, TimelineLayout.cardRight(width), 70));
		assertEquals(-1, TimelineLayout.hitTest(width, count, 0, 100, 88));
		assertEquals(-1, TimelineLayout.hitTest(width, count, 0, 100, 63));
		assertEquals(-1, TimelineLayout.hitTest(width, 0, 0, 100, 70));
		assertEquals(-1, TimelineLayout.hitTest(width, 5, 1, 100, 92));
	}
}
