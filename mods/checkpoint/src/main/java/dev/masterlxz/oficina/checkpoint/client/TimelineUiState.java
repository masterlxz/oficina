package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.Timeline;

/** Pure selection, paging and confirmation state of the checkpoint timeline screen. */
public final class TimelineUiState {
	public enum Confirm { NONE, RESTORE, DELETE, SWITCH }

	private String timelineId = Timeline.MAIN_ID;
	private int tabPage;
	private int page;
	private int selected = -1;
	private Confirm confirm = Confirm.NONE;

	public String timelineId() {
		return timelineId;
	}

	public int tabPage() {
		return tabPage;
	}

	public int page() {
		return page;
	}

	public int selected() {
		return selected;
	}

	public Confirm confirm() {
		return confirm;
	}

	public boolean viewingMain() {
		return Timeline.MAIN_ID.equals(timelineId);
	}

	public void viewTimeline(String id) {
	}

	public void clamp(int timelineCount, int checkpointCount) {
	}

	public boolean select(int index, int count) {
		return false;
	}

	public boolean changePage(int delta, int count) {
		return false;
	}

	public boolean changeTabPage(int delta, int timelineCount) {
		return false;
	}

	public boolean beginConfirm(Confirm kind) {
		return false;
	}

	public void cancelConfirm() {
	}

	public boolean canSave() {
		return false;
	}

	public boolean canGoBack(boolean worldClosed) {
		return false;
	}

	public boolean canDelete() {
		return false;
	}

	public boolean canSwitch(boolean worldClosed) {
		return false;
	}

	public boolean canRename() {
		return false;
	}
}
