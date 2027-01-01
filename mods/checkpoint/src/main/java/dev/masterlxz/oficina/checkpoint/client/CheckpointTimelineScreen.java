package dev.masterlxz.oficina.checkpoint.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.EditCheckpointFlow;
import dev.masterlxz.oficina.checkpoint.RestoreResult;
import dev.masterlxz.oficina.checkpoint.Timeline;
import dev.masterlxz.oficina.checkpoint.remote.RemoteProtocol;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Checkpoint screen: tabs for Main and side timelines, a vertical timeline of
 * the chosen timeline (newest on top) and actions for saving, going back,
 * switching timelines, renaming side timelines, editing checkpoints and deleting commits.
 */
public final class CheckpointTimelineScreen extends Screen {
	private static final int CONFIRM_PANEL_TOP = 80;
	private static final int CONFIRM_PANEL_BOTTOM = 174;
	private final Screen parent;
	private final Path worldDir;
	private final boolean remote;
	private final boolean worldClosed;
	private final String worldName;
	private final TimelineUiState state;
	private String message;
	private boolean messageError;
	private List<Timeline> timelines = List.of();
	private List<Checkpoint> checkpoints = List.of();
	private String mainTopHash;
	private String loadError;
	private boolean loaded;
	private boolean loading;
	private boolean busy;
	private int loadToken;
	private int remoteRequestId = -1;
	private int thumbnailRequestId = -1;
	private volatile int screenshotToken;
	private int textureSerial;
	private boolean screenshotsLoaded;
	private boolean screenshotLoading;
	private Map<String, ScreenshotTexture> screenshotTextures = Map.of();

	private record ScreenshotTexture(Identifier id, TextureResources resources) {
	}

	public CheckpointTimelineScreen(Screen parent, Path worldDir, boolean worldClosed, String message, boolean messageError) {
		this(parent, worldDir, worldClosed, message, messageError, Timeline.MAIN_ID);
	}

	public CheckpointTimelineScreen(Screen parent, Path worldDir, boolean worldClosed, String message,
			boolean messageError, String timelineId) {
		this(parent, worldDir, worldClosed, null, false, message, messageError, timelineId);
	}

	public CheckpointTimelineScreen(Screen parent, String remoteName, String message, boolean messageError) {
		this(parent, null, false, remoteName, true, message, messageError, Timeline.MAIN_ID);
	}

	public CheckpointTimelineScreen(Screen parent, String remoteName, String message, boolean messageError,
			String timelineId) {
		this(parent, null, false, remoteName, true, message, messageError, timelineId);
	}

	private CheckpointTimelineScreen(Screen parent, Path worldDir, boolean worldClosed, String remoteName,
			boolean remote, String message, boolean messageError, String timelineId) {
		super(Component.literal("World checkpoints"));
		this.parent = parent;
		this.worldDir = worldDir;
		this.remote = remote;
		this.worldClosed = worldClosed;
		this.worldName = remote
				? (remoteName == null || remoteName.isBlank() ? "Server" : remoteName)
				: (worldDir.getFileName() == null ? "world" : worldDir.getFileName().toString());
		this.message = message;
		this.messageError = messageError;
		this.state = new TimelineUiState();
		this.state.viewTimeline(timelineId);
	}

	@Override
	public boolean isPauseScreen() {
		return true;
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return !busy;
	}

	@Override
	public void onClose() {
		if (busy) {
			return;
		}
		if (state.confirm() != TimelineUiState.Confirm.NONE) {
			state.cancelConfirm();
			rebuildWidgets();
			return;
		}
		this.minecraft.setScreenAndShow(parent);
	}

	@Override
	public void removed() {
		RemoteCheckpointClient.cancel(remoteRequestId);
		remoteRequestId = -1;
		RemoteCheckpointClient.cancel(thumbnailRequestId);
		thumbnailRequestId = -1;
		screenshotToken++;
		screenshotsLoaded = false;
		screenshotLoading = false;
		releaseScreenshotTextures();
		super.removed();
	}

	@Override
	protected void init() {
		if (!loaded && !loading) {
			startLoading();
		}
		if (busy) {
			return;
		}
		if (!loaded || loadError != null) {
			addBackButton();
			return;
		}
		state.clamp(timelines.size(), checkpoints.size());
		if (!screenshotsLoaded && !screenshotLoading) {
			startScreenshotLoading();
		}
		if (state.confirm() != TimelineUiState.Confirm.NONE) {
			addConfirmButtons();
			return;
		}
		addTimelineTabButtons();
		if (checkpoints.size() > TimelineLayout.PER_PAGE) {
			addCheckpointPageButtons();
		}
		addActionButtons();
	}

	private void addBackButton() {
		addRenderableWidget(Button.builder(Component.literal("Back"), button -> onClose())
				.bounds(width / 2 - 75, height - 28, 150, 20)
				.build());
	}

	private void addConfirmButtons() {
		String confirmLabel = switch (state.confirm()) {
			case RESTORE -> "Go back";
			case DELETE -> "Delete";
			case SWITCH -> "Switch";
			case NONE -> "Back";
		};
		int y = height - TimelineLayout.CONFIRM_BUTTON_BOTTOM_OFFSET;
		addRenderableWidget(Button.builder(Component.literal(confirmLabel), button -> confirmPending())
				.bounds(width / 2 - 160, y, 150, TimelineLayout.ACTION_BUTTON_HEIGHT)
				.build());
		addRenderableWidget(Button.builder(Component.literal("Cancel"), button -> {
					state.cancelConfirm();
					rebuildWidgets();
				})
				.bounds(width / 2 + 10, y, 150, TimelineLayout.ACTION_BUTTON_HEIGHT)
				.build());
	}

	private void addTimelineTabButtons() {
		if (TimelineLayout.totalTabPages(timelines.size()) <= 1) {
			return;
		}
		if (state.tabPage() > 0) {
			addRenderableWidget(Button.builder(Component.literal("<"), button -> {
						if (state.changeTabPage(-1, timelines.size())) {
							rebuildWidgets();
						}
					})
					.bounds(4, TimelineLayout.TAB_Y, 16, TimelineLayout.TAB_HEIGHT)
					.build());
		}
		if (state.tabPage() + 1 < TimelineLayout.totalTabPages(timelines.size())) {
			addRenderableWidget(Button.builder(Component.literal(">"), button -> {
						if (state.changeTabPage(1, timelines.size())) {
							rebuildWidgets();
						}
					})
					.bounds(width - 20, TimelineLayout.TAB_Y, 16, TimelineLayout.TAB_HEIGHT)
					.build());
		}
	}

	private void addCheckpointPageButtons() {
		boolean withEdit = editVisible();
		int count = TimelineLayout.secondaryRowButtonCount(true, withEdit);
		int buttonWidth = TimelineLayout.secondaryRowButtonWidth(width, count);
		int previousX = TimelineLayout.secondaryRowButtonX(width, count, 0, buttonWidth);
		int nextX = TimelineLayout.secondaryRowButtonX(width, count, withEdit ? 2 : 1, buttonWidth);
		addRenderableWidget(Button.builder(Component.literal("Previous"), button -> {
					if (state.changePage(-1, checkpoints.size())) {
						startScreenshotLoading();
						rebuildWidgets();
					}
				})
				.bounds(previousX, height - TimelineLayout.SECONDARY_ROW_BOTTOM_OFFSET, buttonWidth,
						TimelineLayout.ACTION_BUTTON_HEIGHT)
				.build());
		addRenderableWidget(Button.builder(Component.literal("Next"), button -> {
					if (state.changePage(1, checkpoints.size())) {
						startScreenshotLoading();
						rebuildWidgets();
					}
				})
				.bounds(nextX, height - TimelineLayout.SECONDARY_ROW_BOTTOM_OFFSET, buttonWidth,
						TimelineLayout.ACTION_BUTTON_HEIGHT)
				.build());
	}

	private void addActionButtons() {
		if (remote) {
			if (state.viewingMain()) {
				if (!state.canSave()) {
					return;
				}
				if (state.canGoBack() && state.canDelete()) {
					addButtonRow(
							new String[] {"Save checkpoint", "Go back to this checkpoint", "Delete commits", "Close"},
							new Runnable[] {this::openSave,
									() -> requestConfirm(TimelineUiState.Confirm.RESTORE),
									() -> requestConfirm(TimelineUiState.Confirm.DELETE), this::onClose},
							new int[] {26, 36, 24, 14});
				} else {
					addButtonRow(new String[] {"Save checkpoint", "Close"},
							new Runnable[] {this::openSave, this::onClose}, new int[] {50, 50});
				}
			} else {
				if (!state.canRename()) {
					return;
				}
				if (state.canSwitch()) {
					addButtonRow(
							new String[] {"Switch to this timeline", "Rename", "Close"},
							new Runnable[] {() -> requestConfirm(TimelineUiState.Confirm.SWITCH), this::openRename,
									this::onClose},
							new int[] {54, 26, 20});
				} else {
					addButtonRow(new String[] {"Rename", "Close"},
							new Runnable[] {this::openRename, this::onClose}, new int[] {60, 40});
				}
			}
			if (editVisible()) {
				addEditButton();
			}
			return;
		}
		if (state.viewingMain()) {
			if (!state.canSave()) {
				return;
			}
			boolean canGoBack = state.canGoBack();
			boolean canDelete = state.canDelete();
			if (canGoBack && canDelete) {
				addButtonRow(
						new String[] {"Save checkpoint", "Go back to this checkpoint", "Delete commits", "Close"},
						new Runnable[] {this::openSave, () -> requestConfirm(TimelineUiState.Confirm.RESTORE),
								() -> requestConfirm(TimelineUiState.Confirm.DELETE), this::onClose},
						new int[] {26, 36, 24, 14});
			} else if (canDelete) {
				addButtonRow(
						new String[] {"Save checkpoint", "Delete commits", "Close"},
						new Runnable[] {this::openSave, () -> requestConfirm(TimelineUiState.Confirm.DELETE), this::onClose},
						new int[] {40, 40, 20});
			} else {
				addButtonRow(
						new String[] {"Save checkpoint", "Close"},
						new Runnable[] {this::openSave, this::onClose},
						new int[] {50, 50});
			}
		} else {
			if (!state.canRename()) {
				return;
			}
			if (state.canSwitch()) {
				addButtonRow(
						new String[] {"Switch to this timeline", "Rename", "Close"},
						new Runnable[] {() -> requestConfirm(TimelineUiState.Confirm.SWITCH), this::openRename, this::onClose},
						new int[] {54, 26, 20});
			} else {
				addButtonRow(
						new String[] {"Rename", "Close"},
						new Runnable[] {this::openRename, this::onClose},
						new int[] {60, 40});
			}
		}
		if (editVisible()) {
			addEditButton();
		}
	}

	private boolean editVisible() {
		return EditCheckpointFlow.remoteEditVisible(remote, state.canEdit(),
				RemoteCheckpointClient.hasFeature(RemoteProtocol.FEATURE_EDIT));
	}

	private void addEditButton() {
		boolean paginated = checkpoints.size() > TimelineLayout.PER_PAGE;
		int count = TimelineLayout.secondaryRowButtonCount(paginated, true);
		int index = count == 3 ? 1 : 0;
		int buttonWidth = TimelineLayout.secondaryRowButtonWidth(width, count);
		int x = TimelineLayout.secondaryRowButtonX(width, count, index, buttonWidth);
		addRenderableWidget(Button.builder(Component.literal("Edit"), button -> openEdit())
				.bounds(x, height - TimelineLayout.SECONDARY_ROW_BOTTOM_OFFSET, buttonWidth,
						TimelineLayout.ACTION_BUTTON_HEIGHT)
				.build());
	}

	private void addButtonRow(String[] labels, Runnable[] actions, int[] weights) {
		int gap = 6;
		int available = Math.max(220, width - 24);
		int usable = available - gap * (labels.length - 1);
		int totalWeight = 0;
		for (int weight : weights) {
			totalWeight += weight;
		}
		int[] widths = new int[labels.length];
		int used = 0;
		for (int i = 0; i < labels.length - 1; i++) {
			widths[i] = usable * weights[i] / totalWeight;
			used += widths[i];
		}
		widths[labels.length - 1] = usable - used;
		int total = usable + gap * (labels.length - 1);
		int x = Math.max(4, (width - total) / 2);
		for (int i = 0; i < labels.length; i++) {
			String label = CheckpointText.fit(labels[i], Math.max(10, widths[i] - 8), this.font::width);
			Runnable action = actions[i];
			addRenderableWidget(Button.builder(Component.literal(label), button -> action.run())
					.bounds(x, height - TimelineLayout.ACTION_BUTTON_BOTTOM_OFFSET, widths[i],
							TimelineLayout.ACTION_BUTTON_HEIGHT)
					.build());
			x += widths[i] + gap;
		}
	}

	private void requestConfirm(TimelineUiState.Confirm kind) {
		if (busy) {
			return;
		}
		if (state.beginConfirm(kind)) {
			rebuildWidgets();
		}
	}

	private void openSave() {
		if (remote) {
			this.minecraft.setScreenAndShow(new RemoteSaveCheckpointScreen(this, parent, worldName));
			return;
		}
		this.minecraft.setScreenAndShow(new SaveCheckpointScreen(this, parent, worldDir, worldClosed));
	}

	private void openRename() {
		Timeline viewed = viewedTimeline();
		if (busy || viewed == null || viewed.current()) {
			return;
		}
		if (remote) {
			this.minecraft.setScreenAndShow(new RenameTimelineScreen(
					this, parent, worldName, viewed.id(), viewed.name()));
			return;
		}
		this.minecraft.setScreenAndShow(new RenameTimelineScreen(
				this, parent, worldDir, worldClosed, viewed.id(), viewed.name()));
	}

	private void openEdit() {
		Checkpoint target = selectedCheckpoint();
		if (busy || target == null || !editVisible()) {
			return;
		}
		if (remote) {
			this.minecraft.setScreenAndShow(new EditCheckpointScreen(
					this, parent, worldName, state.timelineId(), target.hash(), target.message()));
			return;
		}
		this.minecraft.setScreenAndShow(new EditCheckpointScreen(
				this, parent, worldDir, worldClosed, state.timelineId(), target.hash(), target.message()));
	}

	private void confirmPending() {
		TimelineUiState.Confirm kind = state.confirm();
		if (busy || kind == null || kind == TimelineUiState.Confirm.NONE) {
			return;
		}
		if (remote) {
			if (kind == TimelineUiState.Confirm.RESTORE) {
				Checkpoint target = selectedCheckpoint();
				if (target != null) {
					confirmRemoteGoBack(target);
				}
			} else if (kind == TimelineUiState.Confirm.DELETE) {
				Checkpoint target = selectedCheckpoint();
				if (target != null) {
					confirmRemoteDelete(target);
				}
			} else if (kind == TimelineUiState.Confirm.SWITCH) {
				Timeline viewed = viewedTimeline();
				if (viewed != null && !viewed.current()) {
					confirmRemoteSwitch(viewed);
				}
			}
			return;
		}
		if (kind == TimelineUiState.Confirm.RESTORE) {
			Checkpoint target = selectedCheckpoint();
			if (target != null) {
				confirmRestore(target);
			}
		} else if (kind == TimelineUiState.Confirm.DELETE) {
			Checkpoint target = selectedCheckpoint();
			if (target != null) {
				confirmDelete(target);
			}
		} else if (kind == TimelineUiState.Confirm.SWITCH) {
			Timeline viewed = viewedTimeline();
			if (viewed != null && !viewed.current()) {
				confirmSwitch(viewed);
			}
		}
	}

	private Checkpoint selectedCheckpoint() {
		int index = state.selected();
		if (index < 0 || index >= checkpoints.size()) {
			return null;
		}
		return checkpoints.get(index);
	}

	private Timeline viewedTimeline() {
		for (Timeline timeline : timelines) {
			if (timeline.id().equals(state.timelineId())) {
				return timeline;
			}
		}
		return null;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (busy || !loaded || loadError != null || loading || state.confirm() != TimelineUiState.Confirm.NONE
				|| !event.isLeftMouse()) {
			return false;
		}
		int tab = TimelineLayout.tabHitTest(width, timelines.size(), state.tabPage(), event.x(), event.y());
		if (tab >= 0 && tab < timelines.size()) {
			selectTimeline(timelines.get(tab));
			return true;
		}
		int hit = TimelineLayout.hitTest(width, checkpoints.size(), state.page(), event.x(), event.y());
		if (hit >= 0) {
			if (state.select(hit, checkpoints.size())) {
				rebuildWidgets();
			}
			return true;
		}
		return false;
	}

	private void selectTimeline(Timeline timeline) {
		if (busy || timeline == null || timeline.id().equals(state.timelineId())) {
			return;
		}
		state.viewTimeline(timeline.id());
		loaded = false;
		loading = false;
		checkpoints = List.of();
		message = null;
		messageError = false;
		screenshotToken++;
		screenshotsLoaded = false;
		screenshotLoading = false;
		releaseScreenshotTextures();
		rebuildWidgets();
	}

	private void startLoading() {
		if (remote) {
			startRemoteLoading();
			return;
		}
		loading = true;
		int token = ++loadToken;
		String requestedTimeline = state.timelineId();
		Minecraft client = this.minecraft;
		try {
			Thread.ofVirtual().start(() -> {
				List<Timeline> loadedTimelines = List.of();
				List<Checkpoint> loadedCheckpoints = List.of();
				String loadedMainTopHash = null;
				String error = null;
				String effectiveTimeline = requestedTimeline;
				try {
					CheckpointStore store = new CheckpointStore(worldDir);
					loadedTimelines = store.listTimelines();
					boolean found = false;
					for (Timeline timeline : loadedTimelines) {
						if (timeline.id().equals(requestedTimeline)) {
							found = true;
							break;
						}
					}
					if (!found) {
						effectiveTimeline = Timeline.MAIN_ID;
					}
					loadedCheckpoints = store.listCheckpoints(effectiveTimeline);
					List<Checkpoint> mainCheckpoints = Timeline.MAIN_ID.equals(effectiveTimeline)
							? loadedCheckpoints : store.listCheckpoints(Timeline.MAIN_ID);
					loadedMainTopHash = mainCheckpoints.isEmpty() ? null : mainCheckpoints.get(0).hash();
				} catch (Throwable t) {
					CheckpointMod.LOGGER.error("Failed to list checkpoints of {}", worldDir, t);
					error = CheckpointText.error(t);
				}
				List<Timeline> finalTimelines = loadedTimelines;
				List<Checkpoint> finalCheckpoints = loadedCheckpoints;
				String finalMainTopHash = loadedMainTopHash;
				String finalError = error;
				String finalTimeline = effectiveTimeline;
				try {
					client.execute(() -> {
						if (client.gui.screen() == this && token == loadToken) {
							timelines = finalTimelines;
							checkpoints = finalCheckpoints;
							mainTopHash = finalMainTopHash;
							loadError = finalError;
							loaded = true;
							loading = false;
							if (loadError == null) {
								if (!state.timelineId().equals(finalTimeline)) {
									state.viewTimeline(finalTimeline);
								}
								for (int i = 0; i < timelines.size(); i++) {
									if (timelines.get(i).id().equals(state.timelineId())) {
										state.revealTimeline(i);
										break;
									}
								}
								state.clamp(timelines.size(), checkpoints.size());
							}
							rebuildWidgets();
							if (loadError != null) {
								releaseScreenshotTextures();
								screenshotsLoaded = true;
								screenshotLoading = false;
							}
						}
					});
				} catch (Throwable e) {
					CheckpointMod.LOGGER.warn("Checkpoints screen closed before loading", e);
				}
			});
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start reading checkpoints", t);
			loading = false;
			loaded = true;
			loadError = CheckpointText.error(t);
		}
	}

	private void startRemoteLoading() {
		RemoteCheckpointClient.cancel(remoteRequestId);
		remoteRequestId = -1;
		loading = true;
		int token = ++loadToken;
		String requestedTimeline = state.timelineId();
		remoteRequestId = RemoteCheckpointClient.list(requestedTimeline, (response, error) -> {
			if (this.minecraft == null || this.minecraft.gui.screen() != this || token != loadToken) {
				return;
			}
			remoteRequestId = -1;
			if (error != null) {
				loadError = error;
				loaded = true;
				loading = false;
				rebuildWidgets();
				return;
			}
			if (response == null) {
				loadError = "unknown error";
				loaded = true;
				loading = false;
				rebuildWidgets();
				return;
			}
			if (!response.ok()) {
				loadError = response.error() == null ? "unknown error" : response.error();
				loaded = true;
				loading = false;
				rebuildWidgets();
				return;
			}
			timelines = response.timelines();
			checkpoints = response.checkpoints();
			mainTopHash = response.mainTopHash();
			loadError = null;
			loaded = true;
			loading = false;
			String effectiveTimeline = requestedTimeline;
			boolean found = false;
			for (Timeline timeline : timelines) {
				if (timeline.id().equals(requestedTimeline)) {
					found = true;
					break;
				}
			}
			if (!found) {
				effectiveTimeline = Timeline.MAIN_ID;
			}
			if (!state.timelineId().equals(effectiveTimeline)) {
				state.viewTimeline(effectiveTimeline);
			}
			for (int i = 0; i < timelines.size(); i++) {
				if (timelines.get(i).id().equals(state.timelineId())) {
					state.revealTimeline(i);
					break;
				}
			}
			state.clamp(timelines.size(), checkpoints.size());
			rebuildWidgets();
		});
	}

	private void startScreenshotLoading() {
		if (remote) {
			if (!RemoteCheckpointClient.hasFeature(RemoteProtocol.FEATURE_THUMBNAILS)) {
				screenshotsLoaded = true;
				screenshotLoading = false;
				return;
			}
			startRemoteThumbnailLoading();
			return;
		}
		int token = ++screenshotToken;
		screenshotLoading = true;
		screenshotsLoaded = false;
		releaseScreenshotTextures();
		if (checkpoints.isEmpty()) {
			screenshotsLoaded = true;
			screenshotLoading = false;
			return;
		}
		int start = TimelineLayout.pageStart(state.page(), checkpoints.size());
		int end = TimelineLayout.pageEnd(state.page(), checkpoints.size());
		List<Checkpoint> visible = List.copyOf(checkpoints.subList(start, end));
		Minecraft client = this.minecraft;
		Path dir = worldDir;
		try {
			Thread.ofVirtual().start(() -> {
				Map<String, NativeImage> loaded = new HashMap<>();
				try {
					if (token != screenshotToken) {
						return;
					}
					CheckpointStore store = new CheckpointStore(dir);
					List<String> hashes = visible.stream().map(Checkpoint::hash).toList();
					CheckpointStore.ScreenshotBatch batch = store.readScreenshots(hashes);
					for (Map.Entry<String, Throwable> error : batch.errors().entrySet()) {
						CheckpointMod.LOGGER.warn("Could not read screenshot of checkpoint {}",
								error.getKey(), error.getValue());
					}
					Map<String, byte[]> screenshots = batch.screenshots();
					for (Checkpoint checkpoint : visible) {
						if (token != screenshotToken) {
							closeScreenshotThumbnails(loaded);
							return;
						}
						byte[] bytes = screenshots.get(checkpoint.hash());
						if (bytes == null) {
							continue;
						}
						try {
							loaded.put(checkpoint.hash(), decodeScreenshotThumbnail(bytes));
						} catch (Throwable t) {
							CheckpointMod.LOGGER.warn("Could not decode screenshot of checkpoint {}",
									checkpoint.hash(), t);
						}
					}
					if (token != screenshotToken) {
						closeScreenshotThumbnails(loaded);
						return;
					}
					try {
						client.execute(() -> {
							if (client.gui.screen() == this && token == screenshotToken) {
								registerScreenshotTextures(loaded);
							} else {
								closeScreenshotThumbnails(loaded);
							}
						});
					} catch (Throwable e) {
						CheckpointMod.LOGGER.warn("Checkpoints screen closed before screenshots", e);
						closeScreenshotThumbnails(loaded);
						finishScreenshotLoadingFailure(client, token);
					}
				} catch (Throwable t) {
					CheckpointMod.LOGGER.warn("Could not load checkpoint screenshots", t);
					closeScreenshotThumbnails(loaded);
					finishScreenshotLoadingFailure(client, token);
				}
			});
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start reading checkpoint screenshots", t);
			releaseScreenshotTextures();
			screenshotsLoaded = true;
			screenshotLoading = false;
		}
	}

	private void startRemoteThumbnailLoading() {
		RemoteCheckpointClient.cancel(thumbnailRequestId);
		thumbnailRequestId = -1;
		int token = ++screenshotToken;
		screenshotLoading = true;
		screenshotsLoaded = false;
		releaseScreenshotTextures();
		int start = TimelineLayout.pageStart(state.page(), checkpoints.size());
		int end = TimelineLayout.pageEnd(state.page(), checkpoints.size());
		List<String> visibleHashes = checkpoints.subList(start, end).stream().map(Checkpoint::hash).toList();
		if (visibleHashes.isEmpty()) {
			screenshotsLoaded = true;
			screenshotLoading = false;
			return;
		}
		Minecraft client = this.minecraft;
		thumbnailRequestId = RemoteCheckpointClient.thumbnails(visibleHashes, (response, error) -> {
			if (client.gui.screen() != this || token != screenshotToken) {
				return;
			}
			thumbnailRequestId = -1;
			if (error != null || response == null || !response.ok()) {
				String reason = error != null ? error
						: response == null ? "unknown error"
						: response.error() == null ? "unknown error" : response.error();
				CheckpointMod.LOGGER.warn("Could not load remote checkpoint thumbnails: {}", reason);
				screenshotsLoaded = true;
				screenshotLoading = false;
				return;
			}
			Map<String, byte[]> pngs = new LinkedHashMap<>();
			for (RemoteProtocol.Thumbnail thumbnail : response.thumbnails()) {
				if (visibleHashes.contains(thumbnail.hash())) {
					pngs.put(thumbnail.hash(), thumbnail.png());
				}
			}
			if (pngs.isEmpty()) {
				screenshotsLoaded = true;
				screenshotLoading = false;
				return;
			}
			try {
				Thread.ofVirtual().start(() -> {
					Map<String, NativeImage> loaded = new HashMap<>();
					try {
						for (Map.Entry<String, byte[]> entry : pngs.entrySet()) {
							if (token != screenshotToken) {
								closeScreenshotThumbnails(loaded);
								return;
							}
							try {
								loaded.put(entry.getKey(), decodeScreenshotThumbnail(entry.getValue()));
							} catch (Throwable t) {
								CheckpointMod.LOGGER.warn("Could not decode remote screenshot of checkpoint {}",
										entry.getKey(), t);
							}
						}
						if (token != screenshotToken) {
							closeScreenshotThumbnails(loaded);
							return;
						}
						try {
							client.execute(() -> {
								if (client.gui.screen() == this && token == screenshotToken) {
									registerScreenshotTextures(loaded);
								} else {
									closeScreenshotThumbnails(loaded);
								}
							});
						} catch (Throwable e) {
							CheckpointMod.LOGGER.warn("Checkpoints screen closed before screenshots", e);
							closeScreenshotThumbnails(loaded);
						}
					} catch (Throwable t) {
						CheckpointMod.LOGGER.warn("Could not load remote checkpoint screenshots", t);
						closeScreenshotThumbnails(loaded);
					}
				});
			} catch (Throwable t) {
				CheckpointMod.LOGGER.error("Could not start reading remote checkpoint screenshots", t);
				screenshotsLoaded = true;
				screenshotLoading = false;
			}
		});
	}

	private void finishScreenshotLoadingFailure(Minecraft client, int token) {
		try {
			client.execute(() -> {
				if (client.gui.screen() == this && token == screenshotToken) {
					releaseScreenshotTextures();
					screenshotsLoaded = true;
					screenshotLoading = false;
				}
			});
		} catch (Throwable e) {
			CheckpointMod.LOGGER.warn("Game closing; checkpoint screenshot state discarded", e);
		}
	}

	private static NativeImage decodeScreenshotThumbnail(byte[] bytes) throws IOException {
		try (NativeImage full = NativeImage.read(bytes)) {
			ScreenshotGeometry.Crop crop = ScreenshotGeometry.centerCrop(full.getWidth(), full.getHeight(),
					TimelineLayout.THUMB_WIDTH, TimelineLayout.THUMB_HEIGHT);
			NativeImage thumb = new NativeImage(TimelineLayout.THUMB_WIDTH, TimelineLayout.THUMB_HEIGHT, false);
			try {
				full.resizeSubRectTo(crop.x(), crop.y(), crop.width(), crop.height(), thumb);
				return thumb;
			} catch (Throwable t) {
				thumb.close();
				throw t;
			}
		}
	}

	private static void closeScreenshotThumbnails(Map<String, NativeImage> thumbnails) {
		for (NativeImage image : thumbnails.values()) {
			try {
				image.close();
			} catch (Throwable ignored) {
			}
		}
		thumbnails.clear();
	}

	private void registerScreenshotTextures(Map<String, NativeImage> loaded) {
		releaseScreenshotTextures();
		Map<String, ScreenshotTexture> next = new HashMap<>();
		for (Map.Entry<String, NativeImage> entry : loaded.entrySet()) {
			NativeImage thumb = entry.getValue();
			try {
				Identifier id = Identifier.fromNamespaceAndPath(CheckpointMod.MOD_ID,
						"screenshot/" + (++textureSerial));
				TextureResources resources = TextureResources.from2dImage(() -> "Checkpoint screenshot", thumb);
				try {
					this.minecraft.getTextureManager().registerProvider(id, new ExternalTextureProvider(resources));
				} catch (Throwable t) {
					try {
						resources.close();
					} catch (Throwable closeError) {
						t.addSuppressed(closeError);
					}
					throw t;
				}
				next.put(entry.getKey(), new ScreenshotTexture(id, resources));
			} catch (Throwable t) {
				CheckpointMod.LOGGER.warn("Could not register screenshot of checkpoint {}", entry.getKey(), t);
			} finally {
				thumb.close();
			}
		}
		loaded.clear();
		screenshotTextures = next;
		screenshotsLoaded = true;
		screenshotLoading = false;
	}

	private void releaseScreenshotTextures() {
		if (screenshotTextures.isEmpty()) {
			return;
		}
		for (ScreenshotTexture texture : screenshotTextures.values()) {
			if (this.minecraft != null) {
				try {
					this.minecraft.getTextureManager().release(texture.id());
				} catch (Throwable t) {
					CheckpointMod.LOGGER.warn("Could not release checkpoint screenshot texture {}", texture.id(), t);
				}
			}
			try {
				texture.resources().close();
			} catch (Throwable t) {
				CheckpointMod.LOGGER.warn("Could not close checkpoint screenshot resources {}", texture.id(), t);
			}
		}
		screenshotTextures = Map.of();
	}

	private void confirmRemoteGoBack(Checkpoint target) {
		if (busy || target == null) {
			return;
		}
		state.cancelConfirm();
		busy = true;
		message = CheckpointText.goingBack(target.message());
		messageError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		remoteRequestId = RemoteCheckpointClient.goBack(target.hash(), (response, error) -> {
			if (client.gui.screen() != this) {
				return;
			}
			remoteRequestId = -1;
			String result;
			boolean resultError = false;
			if (error != null) {
				result = "Could not go back: " + error;
				resultError = true;
			} else if (response == null || !response.ok()) {
				String serverError = response == null || response.error() == null
						? "unknown error" : response.error();
				result = "Could not go back: " + serverError;
				resultError = true;
			} else {
				result = CheckpointText.restoreScheduled(target.message());
			}
			client.setScreenAndShow(new CheckpointTimelineScreen(parent, worldName, result, resultError));
		});
	}

	private void confirmRemoteSwitch(Timeline timeline) {
		if (busy || timeline == null || timeline.current()) {
			return;
		}
		state.cancelConfirm();
		busy = true;
		message = CheckpointText.switchingTo(timeline.name());
		messageError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		remoteRequestId = RemoteCheckpointClient.switchTimeline(timeline.id(), (response, error) -> {
			if (client.gui.screen() != this) {
				return;
			}
			remoteRequestId = -1;
			String result;
			boolean resultError = false;
			if (error != null) {
				result = "Could not switch timeline: " + error;
				resultError = true;
			} else if (response == null || !response.ok()) {
				String serverError = response == null || response.error() == null
						? "unknown error" : response.error();
				result = "Could not switch timeline: " + serverError;
				resultError = true;
			} else {
				result = CheckpointText.switchScheduled(timeline.name());
			}
			client.setScreenAndShow(new CheckpointTimelineScreen(parent, worldName, result, resultError));
		});
	}

	private void confirmRemoteDelete(Checkpoint target) {
		if (busy || target == null) {
			return;
		}
		state.cancelConfirm();
		busy = true;
		message = "Deleting checkpoints...";
		messageError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		String expectedMainTop = mainTopHash == null ? "" : mainTopHash;
		remoteRequestId = RemoteCheckpointClient.delete(target.hash(), expectedMainTop, (response, error) -> {
			if (client.gui.screen() != this) {
				return;
			}
			remoteRequestId = -1;
			String result;
			boolean resultError = false;
			if (error != null) {
				result = "Could not delete checkpoints: " + error;
				resultError = true;
			} else if (response == null || !response.ok()) {
				String serverError = response == null || response.error() == null
						? "unknown error" : response.error();
				result = "Could not delete checkpoints: " + serverError;
				resultError = true;
			} else {
				result = CheckpointText.deleteResult(response.deletedCount(), response.emptied());
			}
			client.setScreenAndShow(new CheckpointTimelineScreen(parent, worldName, result, resultError));
		});
	}

	private void confirmRestore(Checkpoint target) {
		if (remote || busy || target == null) {
			return;
		}
		state.cancelConfirm();
		busy = true;
		message = CheckpointText.goingBack(target.message());
		messageError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		if (!worldClosed) {
			startInWorldAction(client, message,
					() -> CheckpointText.restoreResult(target.message(),
							new CheckpointStore(worldDir).restoreCheckpoint(target.hash())),
					"Could not go back: ");
			return;
		}
		try {
			Thread.ofVirtual().start(() -> {
				String result;
				boolean error = false;
				try {
					RestoreResult restored = new CheckpointStore(worldDir).restoreCheckpoint(target.hash());
					result = CheckpointText.restoreResult(target.message(), restored);
				} catch (Throwable t) {
					CheckpointMod.LOGGER.error("Failed to go back the world to checkpoint {}", target.hash(), t);
					error = true;
					result = "Could not go back: " + CheckpointText.error(t);
				}
				String finalResult = result;
				boolean finalError = error;
				try {
					client.execute(() -> {
						if (client.gui.screen() == this) {
							client.setScreenAndShow(new CheckpointTimelineScreen(parent, worldDir, worldClosed, finalResult, finalError));
						}
					});
				} catch (Throwable e) {
					CheckpointMod.LOGGER.warn("Game closing; restore result discarded", e);
				}
			});
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start going back to checkpoint {}", target.hash(), t);
			busy = false;
			message = "Could not start going back: " + CheckpointText.error(t);
			messageError = true;
			rebuildWidgets();
		}
	}

	private void confirmSwitch(Timeline timeline) {
		if (remote || busy || timeline == null || timeline.current()) {
			return;
		}
		state.cancelConfirm();
		busy = true;
		message = CheckpointText.switchingTo(timeline.name());
		messageError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		if (!worldClosed) {
			startInWorldAction(client, message,
					() -> CheckpointText.switchResult(timeline.name(),
							new CheckpointStore(worldDir).switchTimeline(timeline.id()).savedTimelineName()),
					"Could not switch timeline: ");
			return;
		}
		try {
			Thread.ofVirtual().start(() -> {
				String result;
				boolean error = false;
				try {
					RestoreResult switched = new CheckpointStore(worldDir).switchTimeline(timeline.id());
					result = CheckpointText.switchResult(timeline.name(), switched.savedTimelineName());
				} catch (Throwable t) {
					CheckpointMod.LOGGER.error("Failed to switch to timeline {} of {}", timeline.id(), worldDir, t);
					error = true;
					result = "Could not switch timeline: " + CheckpointText.error(t);
				}
				String finalResult = result;
				boolean finalError = error;
				try {
					client.execute(() -> {
						if (client.gui.screen() == this) {
							client.setScreenAndShow(new CheckpointTimelineScreen(parent, worldDir, worldClosed, finalResult, finalError));
						}
					});
				} catch (Throwable e) {
					CheckpointMod.LOGGER.warn("Game closing; switch result discarded", e);
				}
			});
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start switching to timeline {}", timeline.id(), t);
			busy = false;
			message = "Could not start switching timeline: " + CheckpointText.error(t);
			messageError = true;
			rebuildWidgets();
		}
	}

	private void startInWorldAction(Minecraft client, String waitingMessage,
			Callable<String> action, String errorPrefix) {
		boolean leftWorld = false;
		try {
			client.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
			leftWorld = true;
			InWorldTimelineFlow.runAfterLeaving(client, worldDir, waitingMessage, action, errorPrefix);
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not leave the world in {}", worldDir, t);
			String error = errorPrefix + CheckpointText.error(t);
			if (leftWorld) {
				InWorldTimelineFlow.showError(client, worldDir, error);
			} else if (client.getSingleplayerServer() == null) {
				InWorldTimelineFlow.showError(client, null, error);
			} else {
				busy = false;
				message = error;
				messageError = true;
				rebuildWidgets();
			}
		}
	}

	private void confirmDelete(Checkpoint target) {
		if (remote || busy || target == null) {
			return;
		}
		state.cancelConfirm();
		busy = true;
		message = "Deleting checkpoints...";
		messageError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		try {
			Thread.ofVirtual().start(() -> {
				String result;
				boolean error = false;
				try {
					CheckpointStore store = new CheckpointStore(worldDir);
					int removed = store.deleteCheckpoint(target.hash());
					boolean emptied = false;
					try {
						emptied = store.listCheckpoints().isEmpty();
					} catch (Throwable rereadError) {
						CheckpointMod.LOGGER.warn("Could not reread checkpoints after delete of {}", worldDir, rereadError);
					}
					result = CheckpointText.deleteResult(removed, emptied);
				} catch (Throwable t) {
					CheckpointMod.LOGGER.error("Failed to delete checkpoint {} of {}", target.hash(), worldDir, t);
					error = true;
					result = "Could not delete checkpoints: " + CheckpointText.error(t);
				}
				String finalResult = result;
				boolean finalError = error;
				try {
					client.execute(() -> {
						if (client.gui.screen() == this) {
							client.setScreenAndShow(new CheckpointTimelineScreen(parent, worldDir, worldClosed, finalResult, finalError));
						}
					});
				} catch (Throwable e) {
					CheckpointMod.LOGGER.warn("Game closing; delete result discarded", e);
				}
			});
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start deleting checkpoint {}", target.hash(), t);
			busy = false;
			message = "Could not start deleting checkpoints: " + CheckpointText.error(t);
			messageError = true;
			rebuildWidgets();
		}
	}

	private void drawWrapped(GuiGraphicsExtractor graphics, String text, int x, int y, int maxWidth, int maxLines, int color) {
		List<String> lines = CheckpointText.wrap(text, maxWidth, this.font::width);
		int shown = Math.min(lines.size(), maxLines);
		for (int i = 0; i < shown; i++) {
			String line = lines.get(i);
			if (i == shown - 1 && lines.size() > maxLines) {
				line = CheckpointText.fit(line + "…", maxWidth, this.font::width);
			}
			graphics.text(this.font, Component.literal(line), x, y + i * 10, color);
		}
	}

	private String confirmPrompt(TimelineUiState.Confirm confirm, Timeline viewed) {
		Checkpoint selectedCheckpoint = selectedCheckpoint();
		if (confirm == TimelineUiState.Confirm.RESTORE && selectedCheckpoint != null) {
			return remote
					? CheckpointText.restoreConfirmRemote(selectedCheckpoint.message(), state.selected() > 0)
					: CheckpointText.restoreConfirm(selectedCheckpoint.message(), state.selected() > 0, !worldClosed);
		}
		if (confirm == TimelineUiState.Confirm.DELETE && selectedCheckpoint != null) {
			return CheckpointText.deleteConfirm(selectedCheckpoint.message(), state.selected() + 1, checkpoints.size());
		}
		if (confirm == TimelineUiState.Confirm.SWITCH && viewed != null) {
			String sideTop = checkpoints.isEmpty() ? null : checkpoints.get(0).hash();
			boolean sameTop = mainTopHash != null && mainTopHash.equals(sideTop);
			return remote
					? CheckpointText.switchConfirmRemote(viewed.name(), mainTopHash != null, sameTop)
					: CheckpointText.switchConfirm(viewed.name(), mainTopHash != null, sameTop, !worldClosed);
		}
		return null;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		boolean hasNote = loadError != null || message != null || (!remote && loaded && !checkpoints.isEmpty());
		int noteAccent = loadError != null || messageError ? CheckpointColors.RED : CheckpointColors.BRASS;
		CheckpointChrome.header(graphics, width);
		if (hasNote) {
			CheckpointChrome.note(graphics, width, 28, 26, noteAccent);
		}
		if (!busy) {
			CheckpointChrome.footer(graphics, width, height, CONFIRM_PANEL_BOTTOM);
		}
		super.extractRenderState(graphics);
		String titleText = "Checkpoints — " + worldName;
		if (loaded && checkpoints.size() > TimelineLayout.PER_PAGE) {
			titleText += " — page " + (state.page() + 1) + " of " + TimelineLayout.totalPages(checkpoints.size());
		}
		graphics.centeredText(this.font,
				Component.literal(CheckpointText.fit(titleText, Math.max(40, width - 20), this.font::width)),
				width / 2, 12, CheckpointColors.WHITE);
		if (loadError != null) {
			drawWrapped(graphics, "Could not read checkpoints: " + loadError, 24, 30, width - 48, 2,
					CheckpointColors.RED);
			return;
		}
		Timeline viewed = viewedTimeline();
		if (message != null) {
			drawWrapped(graphics, message, 24, 30, width - 48, 2,
					messageError ? CheckpointColors.RED : CheckpointColors.GRAY);
		} else if (!remote && loaded && !checkpoints.isEmpty()) {
			String hint = state.viewingMain()
					? "Newest checkpoint of Main is on top. Going back keeps the old top as a side timeline and discards unsaved changes."
					: "Side timeline \"" + CheckpointText.truncate(viewed == null ? "" : viewed.name(), 24)
							+ "\": use Switch to this timeline to play it; switching discards unsaved changes.";
			drawWrapped(graphics, hint, 24, 30, width - 48, 2, CheckpointColors.GRAY);
		}
		if (!loaded) {
			graphics.centeredText(this.font, Component.literal("Loading checkpoints..."), width / 2, 96,
					CheckpointColors.GRAY);
			return;
		}
		int mouseX = graphics.mouseX();
		int mouseY = graphics.mouseY();
		int tabStart = TimelineLayout.tabStart(state.tabPage(), timelines.size());
		int tabEnd = TimelineLayout.tabEnd(state.tabPage(), timelines.size());
		int tabWidth = TimelineLayout.tabWidth(width, timelines.size());
		for (int i = tabStart; i < tabEnd; i++) {
			Timeline timeline = timelines.get(i);
			int x = TimelineLayout.tabX(width, timelines.size(), i - tabStart);
			int y = TimelineLayout.TAB_Y;
			boolean selectedTab = timeline.id().equals(state.timelineId());
			boolean hoveredTab = !busy && state.confirm() == TimelineUiState.Confirm.NONE
					&& mouseX >= x && mouseX < x + tabWidth
					&& mouseY >= y && mouseY < y + TimelineLayout.TAB_HEIGHT;
			int fillColor = selectedTab ? CheckpointColors.CARD_SELECTED
					: hoveredTab ? CheckpointColors.CARD_HOVER : CheckpointColors.CARD;
			graphics.fill(x, y, x + tabWidth, y + TimelineLayout.TAB_HEIGHT, fillColor);
			graphics.outline(x, y, tabWidth, TimelineLayout.TAB_HEIGHT,
					selectedTab ? CheckpointColors.CARD_BORDER_SELECTED : CheckpointColors.CARD_BORDER);
			String tabLabel = CheckpointText.fit(timeline.name(), Math.max(10, tabWidth - 8), this.font::width);
			graphics.text(this.font, Component.literal(tabLabel), x + 4, y + 4, CheckpointColors.WHITE);
		}
		TimelineUiState.Confirm confirm = state.confirm();
		if (confirm != TimelineUiState.Confirm.NONE && !busy) {
			String prompt = confirmPrompt(confirm, viewed);
			if (prompt != null) {
				CheckpointChrome.panel(graphics, 16, CONFIRM_PANEL_TOP, width - 32,
						CONFIRM_PANEL_BOTTOM - CONFIRM_PANEL_TOP, CheckpointColors.BRASS);
				graphics.outline(16, CONFIRM_PANEL_TOP, width - 32, CONFIRM_PANEL_BOTTOM - CONFIRM_PANEL_TOP,
						CheckpointColors.CARD_BORDER_SELECTED);
				drawWrapped(graphics, prompt, 24, CONFIRM_PANEL_TOP + 8, width - 48, 7, CheckpointColors.YELLOW);
			}
			return;
		}
		if (checkpoints.isEmpty()) {
			graphics.centeredText(this.font, Component.literal("No checkpoints yet."),
					width / 2, 108, CheckpointColors.GRAY);
			if (state.viewingMain()) {
				graphics.centeredText(this.font, Component.literal("Use Save checkpoint to create the first one."),
						width / 2, 124, CheckpointColors.DARK_GRAY);
			}
			return;
		}
		int start = TimelineLayout.pageStart(state.page(), checkpoints.size());
		int end = TimelineLayout.pageEnd(state.page(), checkpoints.size());
		int firstNodeY = TimelineLayout.nodeY(0);
		int lastNodeY = TimelineLayout.nodeY(end - start - 1);
		int lineX = TimelineLayout.LINE_X;
		if (end - start > 1) {
			CheckpointChrome.dashedLine(graphics, lineX, firstNodeY, lastNodeY + 1,
					CheckpointColors.TIMELINE_LINE);
		}
		int cardLeft = TimelineLayout.CARD_LEFT;
		int cardRight = TimelineLayout.cardRight(width);
		for (int i = start; i < end; i++) {
			int row = i - start;
			int y = TimelineLayout.rowY(row);
			Checkpoint checkpoint = checkpoints.get(i);
			boolean isCurrent = state.viewingMain() && i == 0;
			boolean isSelected = i == state.selected();
			boolean hovered = !busy && state.confirm() == TimelineUiState.Confirm.NONE
					&& TimelineLayout.hitX(width, mouseX) && mouseY >= y && mouseY < y + TimelineLayout.CARD_HEIGHT;
			int cardColor = isSelected ? CheckpointColors.CARD_SELECTED
					: hovered ? CheckpointColors.CARD_HOVER : CheckpointColors.CARD;
			graphics.fill(cardLeft, y, cardRight, y + TimelineLayout.CARD_HEIGHT, cardColor);
			graphics.outline(cardLeft, y, cardRight - cardLeft, TimelineLayout.CARD_HEIGHT,
					isCurrent ? CheckpointColors.CARD_BORDER_CURRENT
							: isSelected ? CheckpointColors.CARD_BORDER_SELECTED : CheckpointColors.CARD_BORDER);
			int nodeX = TimelineLayout.LINE_X;
			int nodeY = TimelineLayout.nodeY(row);
			int nodeColor = isCurrent ? CheckpointColors.NODE_CURRENT
					: isSelected ? CheckpointColors.NODE_SELECTED : CheckpointColors.NODE;
			graphics.fill(nodeX - 3, nodeY - 3, nodeX + 4, nodeY + 4, nodeColor);
			ScreenshotTexture screenshot = screenshotTextures.get(checkpoint.hash());
			Identifier thumbnail = screenshot != null && TimelineLayout.fitsThumbnail(width)
					? screenshot.id() : null;
			int textLeft = cardLeft + TimelineLayout.TEXT_LEFT_PADDING;
			int textMaxWidth = TimelineLayout.textMaxWidth(width, thumbnail != null);
			if (thumbnail != null) {
				graphics.blit(GuiPipeline.TEXTURED, thumbnail,
						TimelineLayout.thumbnailX(width), TimelineLayout.thumbnailY(row),
						0.0F, 0.0F, TimelineLayout.THUMB_WIDTH, TimelineLayout.THUMB_HEIGHT,
						TimelineLayout.THUMB_WIDTH, TimelineLayout.THUMB_HEIGHT);
			}
			String name = CheckpointText.fit(checkpoint.message(), textMaxWidth, this.font::width);
			graphics.text(this.font, Component.literal(name), textLeft, y + 3, CheckpointColors.WHITE);
			String subtitle = CheckpointText.subtitle(checkpoint, isCurrent);
			String fittedSubtitle = CheckpointText.fit(subtitle, textMaxWidth, this.font::width);
			graphics.text(this.font, Component.literal(fittedSubtitle), textLeft, y + 13,
					isCurrent ? CheckpointColors.GREEN : CheckpointColors.GRAY);
		}
	}
}
