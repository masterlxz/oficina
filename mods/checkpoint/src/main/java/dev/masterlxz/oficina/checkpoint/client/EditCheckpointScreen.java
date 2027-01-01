package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.EditCheckpointFlow;
import dev.masterlxz.oficina.checkpoint.ScreenshotCaptureState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;

/** Edits the displayed name of a checkpoint and optionally replaces its screenshot. */
public final class EditCheckpointScreen extends Screen {
	private final Screen parent;
	private final Screen listParent;
	private final Path worldDir;
	private final boolean worldClosed;
	private final String timelineId;
	private final String targetHash;
	private final String currentName;
	private EditBox nameField;
	private String status;
	private boolean statusError;
	private boolean busy;
	private String pendingName;
	private boolean pendingTakePhoto;
	private boolean takeScreenshot;
	private final ScreenshotCaptureState captureState = new ScreenshotCaptureState();
	private int captureGeneration;
	private boolean editStarted;

	public EditCheckpointScreen(Screen parent, Screen listParent, Path worldDir, boolean worldClosed,
			String timelineId, String targetHash, String currentName) {
		super(Component.literal("Edit checkpoint"));
		this.parent = parent;
		this.listParent = listParent;
		this.worldDir = worldDir;
		this.worldClosed = worldClosed;
		this.timelineId = timelineId;
		this.targetHash = targetHash;
		this.currentName = currentName == null ? "" : currentName;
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
		if (!busy) {
			this.minecraft.setScreenAndShow(parent);
		}
	}

	@Override
	public void removed() {
		captureGeneration++;
		if (captureState.pending()) {
			CheckpointScreenshotCapture.cancel();
			captureState.clear();
		}
		super.removed();
	}

	@Override
	public void tick() {
		if (captureState.tick() && pendingName != null && !editStarted) {
			CheckpointScreenshotCapture.cancel();
			if (this.minecraft != null) {
				performEdit(this.minecraft, pendingName, pendingTakePhoto, null,
						new IllegalStateException("The screenshot timed out."));
			}
		}
	}

	@Override
	protected void init() {
		nameField = new EditBox(this.font, width / 2 - 120, 68, 240, 20, Component.literal("Checkpoint name"));
		nameField.setMaxLength(CheckpointStore.MAX_NAME_LENGTH);
		nameField.setHint(Component.literal("e.g. before the house"));
		nameField.setValue(pendingName != null ? pendingName : currentName);
		nameField.setEditable(!busy);
		addRenderableWidget(nameField);
		if (!busy) {
			if (!worldClosed) {
				addRenderableWidget(Checkbox.builder(Component.literal("Take screenshot"), this.font)
						.pos(width / 2 - 120, 94)
						.selected(takeScreenshot)
						.onValueChange((checkbox, value) -> takeScreenshot = value)
						.build());
			}
			addRenderableWidget(Button.builder(Component.literal("Save"), button -> submit())
					.bounds(width / 2 - 124, 120, 120, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Cancel"),
							button -> this.minecraft.setScreenAndShow(parent))
					.bounds(width / 2 + 4, 120, 120, 20)
					.build());
			setInitialFocus(nameField);
		}
	}

	private void submit() {
		if (busy || nameField == null) {
			return;
		}
		String raw = nameField.getValue();
		String name;
		try {
			name = CheckpointStore.validateName(raw == null ? "" : raw);
		} catch (IllegalArgumentException e) {
			pendingName = raw == null ? "" : raw;
			status = e.getMessage();
			statusError = true;
			rebuildWidgets();
			return;
		}
		boolean nameChanged = !name.equals(currentName);
		boolean takePhoto = takeScreenshot && !worldClosed;
		if (!nameChanged && !takePhoto) {
			this.minecraft.setScreenAndShow(parent);
			return;
		}
		pendingName = name;
		pendingTakePhoto = takePhoto;
		editStarted = false;
		captureState.clear();
		int generation = ++captureGeneration;
		busy = true;
		status = "Saving changes...";
		statusError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		if (takePhoto) {
			captureState.begin();
			boolean requested = CheckpointScreenshotCapture.request((png, error) -> {
				try {
					client.execute(() -> {
						if (client.gui.screen() == this && generation == captureGeneration && !editStarted) {
							captureState.clear();
							performEdit(client, name, true, png, error);
						}
					});
				} catch (Throwable e) {
					CheckpointMod.LOGGER.warn("Game closing; checkpoint edit screenshot discarded", e);
				}
			});
			if (requested) {
				return;
			}
			captureState.clear();
			CheckpointScreenshotCapture.cancel();
			performEdit(client, name, true, null, new IllegalStateException("A screenshot is already being taken."));
			return;
		}
		performEdit(client, name, false, null, null);
	}

	private void performEdit(Minecraft client, String name, boolean takePhoto, byte[] screenshot,
			Throwable screenshotError) {
		if (editStarted) {
			return;
		}
		editStarted = true;
		captureState.clear();
		try {
			Thread.ofVirtual().start(() -> runEdit(client, name, takePhoto, screenshot, screenshotError));
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start editing checkpoint {}", targetHash, t);
			busy = false;
			status = "Could not edit the checkpoint: " + CheckpointText.error(t);
			statusError = true;
			rebuildWidgets();
		}
	}

	private void runEdit(Minecraft client, String name, boolean takePhoto, byte[] screenshot,
			Throwable screenshotError) {
		EditCheckpointFlow.Result result;
		try {
			result = EditCheckpointFlow.apply(new CheckpointStore(worldDir), targetHash, currentName, name,
					takePhoto, screenshot, screenshotError);
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Failed to start editing checkpoint {} of {}", targetHash, worldDir, t);
			result = new EditCheckpointFlow.Result(
					"Could not edit the checkpoint: " + CheckpointText.error(t), true);
		}
		EditCheckpointFlow.Result finalResult = result;
		try {
			client.execute(() -> {
				if (client.gui.screen() != this) {
					return;
				}
				if (finalResult.message() == null) {
					client.setScreenAndShow(parent);
				} else if (finalResult.error()) {
					busy = false;
					status = finalResult.message();
					statusError = true;
					rebuildWidgets();
				} else {
					client.setScreenAndShow(new CheckpointTimelineScreen(listParent, worldDir, worldClosed,
							finalResult.message(), false, timelineId));
				}
			});
		} catch (Throwable e) {
			CheckpointMod.LOGGER.warn("Edit screen closed before the edit finished", e);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		CheckpointChrome.header(graphics, width);
		if (!busy) {
			CheckpointChrome.panel(graphics, width / 2 - 132, 66, 264, 82, CheckpointColors.BRASS);
		}
		super.extractRenderState(graphics);
		graphics.centeredText(this.font,
				Component.literal(CheckpointText.fit("Edit checkpoint", Math.max(40, width - 20), this.font::width)),
				width / 2, 16, CheckpointColors.WHITE);
		if (status != null) {
			String shown = CheckpointText.fit(CheckpointText.truncate(status, 160),
					Math.max(40, (width - 48) * 2), this.font::width);
			graphics.textWithWordWrap(this.font, Component.literal(shown),
					24, 156, width - 48, statusError ? CheckpointColors.RED : CheckpointColors.YELLOW);
		}
	}
}
