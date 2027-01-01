package dev.masterlxz.oficina.checkpoint.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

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

	@Test
	void footerDrawsPanelInBoundsWithBrassAccent() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.footer(graphics, 427, 240, 174);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(8, 185, 419, 236, CheckpointColors.CARD);
		order.verify(graphics).outline(8, 185, 411, 51, CheckpointColors.CARD_BORDER);
		order.verify(graphics).fill(8, 185, 11, 236, CheckpointColors.BRASS);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void footerDrawsNothingWithoutRoom() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.footer(graphics, 427, 120, 0);
		CheckpointChrome.footer(graphics, 427, 121, 66);
		CheckpointChrome.footer(graphics, 16, 240, 0);

		verifyNoInteractions(graphics);
	}

	@Test
	void footerDrawsAtMinimumHeightBoundary() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.footer(graphics, 427, 121, 65);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(8, 66, 419, 117, CheckpointColors.CARD);
		order.verify(graphics).outline(8, 66, 411, 51, CheckpointColors.CARD_BORDER);
		order.verify(graphics).fill(8, 66, 11, 117, CheckpointColors.BRASS);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void footerClampsAccentToNarrowPanel() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.footer(graphics, 17, 240, 0);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(8, 185, 9, 236, CheckpointColors.CARD);
		order.verify(graphics).outline(8, 185, 1, 51, CheckpointColors.CARD_BORDER);
		order.verify(graphics).fill(8, 185, 9, 236, CheckpointColors.BRASS);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void panelDrawsFillOutlineAndAccent() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.panel(graphics, 10, 20, 100, 40, CheckpointColors.YELLOW);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(10, 20, 110, 60, CheckpointColors.CARD);
		order.verify(graphics).outline(10, 20, 100, 40, CheckpointColors.CARD_BORDER);
		order.verify(graphics).fill(10, 20, 13, 60, CheckpointColors.YELLOW);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void panelClampsAccentToNarrowWidth() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.panel(graphics, 5, 7, 2, 9, CheckpointColors.RED);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(5, 7, 7, 16, CheckpointColors.CARD);
		order.verify(graphics).outline(5, 7, 2, 9, CheckpointColors.CARD_BORDER);
		order.verify(graphics).fill(5, 7, 7, 16, CheckpointColors.RED);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void panelDrawsNothingForNonPositiveSize() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.panel(graphics, 1, 2, 0, 10, CheckpointColors.BRASS);
		CheckpointChrome.panel(graphics, 1, 2, -1, 10, CheckpointColors.BRASS);
		CheckpointChrome.panel(graphics, 1, 2, 10, 0, CheckpointColors.BRASS);
		CheckpointChrome.panel(graphics, 1, 2, 10, -5, CheckpointColors.BRASS);

		verifyNoInteractions(graphics);
	}

	@Test
	void headerDrawsPanelWithHeaderGeometry() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.header(graphics, 500);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(8, 4, 492, 26, CheckpointColors.CARD);
		order.verify(graphics).outline(8, 4, 484, 22, CheckpointColors.CARD_BORDER);
		order.verify(graphics).fill(8, 4, 11, 26, CheckpointColors.BRASS);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void noteDrawsPanelAtRequestedYWithRequestedAccent() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.note(graphics, 500, 31, 19, CheckpointColors.RED);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(16, 31, 484, 50, CheckpointColors.CARD);
		order.verify(graphics).outline(16, 31, 468, 19, CheckpointColors.CARD_BORDER);
		order.verify(graphics).fill(16, 31, 19, 50, CheckpointColors.RED);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void dashedLineDrawsDashesAndClipsLastDash() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.dashedLine(graphics, 10, 100, 116, CheckpointColors.YELLOW);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(9, 100, 11, 104, CheckpointColors.YELLOW);
		order.verify(graphics).fill(9, 107, 11, 111, CheckpointColors.YELLOW);
		order.verify(graphics).fill(9, 114, 11, 116, CheckpointColors.YELLOW);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void dashedLineDrawsNothingForEmptyOrReversedRange() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.dashedLine(graphics, 10, 100, 100, CheckpointColors.YELLOW);
		CheckpointChrome.dashedLine(graphics, 10, 100, 99, CheckpointColors.YELLOW);

		verifyNoInteractions(graphics);
	}

	@Test
	void dashedLineStopsAtExactPeriodBoundary() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.dashedLine(graphics, 10, 100, 114, CheckpointColors.YELLOW);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(9, 100, 11, 104, CheckpointColors.YELLOW);
		order.verify(graphics).fill(9, 107, 11, 111, CheckpointColors.YELLOW);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void dashedLineClipsDashShorterThanDashOn() {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		CheckpointChrome.dashedLine(graphics, 10, 100, 102, CheckpointColors.YELLOW);

		InOrder order = inOrder(graphics);
		order.verify(graphics).fill(9, 100, 11, 102, CheckpointColors.YELLOW);
		verifyNoMoreInteractions(graphics);
	}
}
