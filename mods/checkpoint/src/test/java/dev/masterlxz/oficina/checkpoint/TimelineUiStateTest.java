package dev.masterlxz.oficina.checkpoint;

import dev.masterlxz.oficina.checkpoint.client.TimelineUiState;
import dev.masterlxz.oficina.checkpoint.client.TimelineUiState.Confirm;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimelineUiStateTest {
	@Test
	void startsOnMainWithNothingSelected() {
		TimelineUiState state = new TimelineUiState();

		assertEquals(Timeline.MAIN_ID, state.timelineId());
		assertTrue(state.viewingMain());
		assertEquals(0, state.page());
		assertEquals(0, state.tabPage());
		assertEquals(-1, state.selected());
		assertEquals(Confirm.NONE, state.confirm());
	}

	@Test
	void viewTimelineResetsPageSelectionAndConfirmation() {
		TimelineUiState state = new TimelineUiState();
		assertTrue(state.changePage(1, 6));
		assertTrue(state.select(0, 1));
		assertTrue(state.beginConfirm(Confirm.RESTORE));

		state.viewTimeline("t1");
		assertFalse(state.viewingMain());
		assertEquals("t1", state.timelineId());
		assertEquals(0, state.page());
		assertEquals(-1, state.selected());
		assertEquals(Confirm.NONE, state.confirm());

		state.viewTimeline(null);
		assertTrue(state.viewingMain());
		assertEquals(Timeline.MAIN_ID, state.timelineId());

		state.viewTimeline("   ");
		assertTrue(state.viewingMain());
	}

	@Test
	void selectAcceptsOnlyValidIndexesAndIsBlockedWhileConfirming() {
		TimelineUiState state = new TimelineUiState();
		assertFalse(state.select(-1, 3));
		assertFalse(state.select(3, 3));
		assertFalse(state.select(0, 0));
		assertEquals(-1, state.selected());

		assertTrue(state.select(2, 3));
		assertEquals(2, state.selected());
		assertTrue(state.beginConfirm(Confirm.DELETE));
		assertFalse(state.select(1, 3));
		assertEquals(2, state.selected());
	}

	@Test
	void changePageClampsClearsSelectionAndIsIgnoredWhileConfirming() {
		TimelineUiState state = new TimelineUiState();
		assertFalse(state.changePage(-1, 6));
		assertTrue(state.changePage(5, 6));
		assertEquals(1, state.page());
		assertFalse(state.changePage(1, 6));

		assertTrue(state.select(4, 6));
		assertTrue(state.changePage(-1, 6));
		assertEquals(0, state.page());
		assertEquals(-1, state.selected());
		assertFalse(state.changePage(-1, 6));

		assertTrue(state.select(0, 6));
		assertTrue(state.beginConfirm(Confirm.RESTORE));
		assertFalse(state.changePage(1, 6));
		assertEquals(0, state.page());
		assertEquals(0, state.selected());
		assertEquals(Confirm.RESTORE, state.confirm());
	}

	@Test
	void changeTabPageClampsAndOnlyReportsRealChanges() {
		TimelineUiState state = new TimelineUiState();
		assertFalse(state.changeTabPage(-1, 9));
		assertTrue(state.changeTabPage(1, 9));
		assertEquals(1, state.tabPage());
		assertTrue(state.changeTabPage(5, 9));
		assertEquals(2, state.tabPage());
		assertFalse(state.changeTabPage(1, 9));
		assertTrue(state.changeTabPage(-1, 9));
		assertEquals(1, state.tabPage());
		assertTrue(state.changeTabPage(1, 4));
		assertEquals(0, state.tabPage());
		assertFalse(state.changeTabPage(1, 4));
	}

	@Test
	void revealTimelineShowsTheTabPageOfTheViewedTimeline() {
		TimelineUiState state = new TimelineUiState();
		state.revealTimeline(0);
		assertEquals(0, state.tabPage());
		state.revealTimeline(3);
		assertEquals(0, state.tabPage());
		state.revealTimeline(4);
		assertEquals(1, state.tabPage());
		state.revealTimeline(8);
		assertEquals(2, state.tabPage());
		state.revealTimeline(-1);
		assertEquals(0, state.tabPage());
	}

	@Test
	void clampKeepsPagesAndSelectionInsideTheLists() {
		TimelineUiState state = new TimelineUiState();
		assertTrue(state.changeTabPage(9, 12));
		assertEquals(2, state.tabPage());
		assertTrue(state.select(8, 9));
		state.clamp(9, 5);
		assertEquals(2, state.tabPage());
		assertEquals(-1, state.selected());

		assertTrue(state.changePage(1, 9));
		state.clamp(4, 1);
		assertEquals(0, state.tabPage());
		assertEquals(0, state.page());

		assertTrue(state.select(1, 3));
		assertTrue(state.beginConfirm(Confirm.RESTORE));
		state.clamp(1, 1);
		assertEquals(-1, state.selected());
		assertEquals(Confirm.NONE, state.confirm());

		assertTrue(state.select(0, 1));
		assertTrue(state.beginConfirm(Confirm.DELETE));
		state.clamp(1, 0);
		assertEquals(-1, state.selected());
		assertEquals(Confirm.NONE, state.confirm());
	}

	@Test
	void clampKeepsSwitchConfirmationWhichDoesNotDependOnSelection() {
		TimelineUiState state = new TimelineUiState();
		state.viewTimeline("t1");
		assertTrue(state.beginConfirm(Confirm.SWITCH));
		state.clamp(2, 0);
		assertEquals(Confirm.SWITCH, state.confirm());
		assertEquals("t1", state.timelineId());
	}

	@Test
	void beginConfirmValidatesKindAndPreconditions() {
		TimelineUiState state = new TimelineUiState();
		assertFalse(state.beginConfirm(null));
		assertFalse(state.beginConfirm(Confirm.NONE));
		assertFalse(state.beginConfirm(Confirm.RESTORE));
		assertFalse(state.beginConfirm(Confirm.DELETE));
		assertFalse(state.beginConfirm(Confirm.SWITCH));

		assertTrue(state.select(0, 2));
		assertTrue(state.beginConfirm(Confirm.RESTORE));
		assertEquals(Confirm.RESTORE, state.confirm());
		assertFalse(state.beginConfirm(Confirm.DELETE));
		assertEquals(Confirm.RESTORE, state.confirm());
		state.cancelConfirm();
		assertEquals(Confirm.NONE, state.confirm());
		assertEquals(0, state.selected());
		assertTrue(state.beginConfirm(Confirm.DELETE));
		state.cancelConfirm();

		state.viewTimeline("t1");
		assertTrue(state.select(0, 2));
		assertFalse(state.beginConfirm(Confirm.DELETE));
		assertFalse(state.beginConfirm(Confirm.RESTORE));
		assertTrue(state.beginConfirm(Confirm.SWITCH));
		assertEquals(Confirm.SWITCH, state.confirm());
		assertFalse(state.changeTabPage(1, 12));
		assertEquals(0, state.tabPage());
		state.cancelConfirm();
	}

	@Test
	void actionFlagsFollowViewSelectionAndConfirmation() {
		TimelineUiState state = new TimelineUiState();
		assertTrue(state.canSave());
		assertFalse(state.canGoBack());
		assertFalse(state.canDelete());
		assertFalse(state.canSwitch());
		assertFalse(state.canRename());

		assertTrue(state.select(0, 1));
		assertTrue(state.canSave());
		assertTrue(state.canGoBack());
		assertTrue(state.canDelete());
		assertFalse(state.canSwitch());
		assertFalse(state.canRename());

		assertTrue(state.beginConfirm(Confirm.RESTORE));
		assertFalse(state.canSave());
		assertFalse(state.canGoBack());
		assertFalse(state.canDelete());
		assertFalse(state.canSwitch());
		assertFalse(state.canRename());
		state.cancelConfirm();

		state.viewTimeline("t1");
		assertFalse(state.canSave());
		assertFalse(state.canGoBack());
		assertFalse(state.canDelete());
		assertTrue(state.canSwitch());
		assertTrue(state.canRename());

		assertTrue(state.beginConfirm(Confirm.SWITCH));
		assertFalse(state.canSwitch());
		assertFalse(state.canRename());
		assertFalse(state.canSave());
	}

	@Test
	void canEditFollowsSelectionInMainAndSideWithoutConfirmation() {
		TimelineUiState state = new TimelineUiState();
		assertFalse(state.canEdit());
		assertTrue(state.select(0, 2));
		assertTrue(state.canEdit());
		assertTrue(state.beginConfirm(Confirm.RESTORE));
		assertFalse(state.canEdit());
		state.cancelConfirm();
		assertTrue(state.canEdit());

		state.viewTimeline("t1");
		assertFalse(state.canEdit());
		assertTrue(state.select(1, 2));
		assertTrue(state.canEdit());
		assertTrue(state.beginConfirm(Confirm.SWITCH));
		assertFalse(state.canEdit());
		state.cancelConfirm();
		assertTrue(state.canEdit());
	}
}
