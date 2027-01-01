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
		timelineId = id == null || id.isBlank() ? Timeline.MAIN_ID : id;
		page = 0;
		selected = -1;
		confirm = Confirm.NONE;
	}

	public void clamp(int timelineCount, int checkpointCount) {
		tabPage = TimelineLayout.clampTabPage(tabPage, timelineCount);
		page = TimelineLayout.clampPage(page, checkpointCount);
		if (selected >= checkpointCount) {
			selected = -1;
			if (confirm == Confirm.RESTORE || confirm == Confirm.DELETE) {
				confirm = Confirm.NONE;
			}
		}
	}

	public boolean select(int index, int count) {
		if (confirm != Confirm.NONE || index < 0 || index >= count) {
			return false;
		}
		selected = index;
		return true;
	}

	public boolean changePage(int delta, int count) {
		if (confirm != Confirm.NONE) {
			return false;
		}
		int next = TimelineLayout.clampPage(page + delta, count);
		if (next == page) {
			return false;
		}
		page = next;
		selected = -1;
		return true;
	}

	public boolean changeTabPage(int delta, int timelineCount) {
		if (confirm != Confirm.NONE) {
			return false;
		}
		int next = TimelineLayout.clampTabPage(tabPage + delta, timelineCount);
		if (next == tabPage) {
			return false;
		}
		tabPage = next;
		return true;
	}

	public void revealTimeline(int index) {
		if (index < 0) {
			tabPage = 0;
			return;
		}
		tabPage = index / TimelineLayout.TABS_PER_PAGE;
	}

	public boolean beginConfirm(Confirm kind) {
		if (confirm != Confirm.NONE || kind == null || kind == Confirm.NONE) {
			return false;
		}
		if (kind == Confirm.SWITCH) {
			if (viewingMain()) {
				return false;
			}
		} else if (!viewingMain() || selected < 0) {
			return false;
		}
		confirm = kind;
		return true;
	}

	public void cancelConfirm() {
		confirm = Confirm.NONE;
	}

	public boolean canSave() {
		return viewingMain() && confirm == Confirm.NONE;
	}

	public boolean canGoBack() {
		return viewingMain() && selected >= 0 && confirm == Confirm.NONE;
	}

	public boolean canDelete() {
		return viewingMain() && selected >= 0 && confirm == Confirm.NONE;
	}

	public boolean canSwitch() {
		return !viewingMain() && confirm == Confirm.NONE;
	}

	public boolean canRename() {
		return !viewingMain() && confirm == Confirm.NONE;
	}

	public boolean canEdit() {
		return selected >= 0 && confirm == Confirm.NONE;
	}
}
