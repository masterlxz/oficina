package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.ScreenshotCaptureState;
import dev.masterlxz.oficina.checkpoint.remote.RemoteProtocol;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Optional;

/** Asks for the checkpoint name and saves it on the server (with an optional preview screenshot). */
public final class RemoteSaveCheckpointScreen extends Screen {
	private final Screen returnScreen;
	private final Screen listParent;
	private final String serverName;
	private EditBox nameField;
	private String status;
	private boolean statusError;
	private boolean busy;
	private String pendingName;
	private int remoteRequestId = -1;
	private boolean takeScreenshot = true;
	private final ScreenshotCaptureState captureState = new ScreenshotCaptureState();
	private int captureGeneration;
	private boolean saveStarted;

	public RemoteSaveCheckpointScreen(Screen returnScreen, Screen listParent, String serverName) {
		super(Component.literal("Save checkpoint"));
		this.returnScreen = returnScreen;
		this.listParent = listParent;
		this.serverName = serverName;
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
		this.minecraft.setScreenAndShow(returnScreen);
	}

	@Override
	public void tick() {
		if (captureState.tick()) {
			CheckpointScreenshotCapture.cancel();
			if (this.minecraft != null && pendingName != null) {
				saveRemote(this.minecraft, pendingName, null, new IllegalStateException("The screenshot timed out."));
			}
		}
	}

	@Override
	public void removed() {
		RemoteCheckpointClient.cancel(remoteRequestId);
		remoteRequestId = -1;
		captureGeneration++;
		if (captureState.pending()) {
			CheckpointScreenshotCapture.cancel();
			captureState.clear();
		}
		super.removed();
	}

	@Override
	protected void init() {
		nameField = new EditBox(this.font, width / 2 - 120, 68, 240, 20, Component.literal("Checkpoint name"));
		nameField.setMaxLength(CheckpointStore.MAX_NAME_LENGTH);
		nameField.setHint(Component.literal("e.g. before the house"));
		if (pendingName != null) {
			nameField.setValue(pendingName);
		}
		nameField.setEditable(!busy);
		addRenderableWidget(nameField);
		if (!busy) {
			if (RemoteCheckpointClient.hasFeature(RemoteProtocol.FEATURE_SCREENSHOT)) {
				addRenderableWidget(Checkbox.builder(Component.literal("Take screenshot"), this.font)
						.pos(width / 2 - 120, 94)
						.selected(takeScreenshot)
						.onValueChange((checkbox, value) -> takeScreenshot = value)
						.build());
			}
			addRenderableWidget(Button.builder(Component.literal("Save"), button -> submit())
					.bounds(width / 2 - 124, 120, 120, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Cancel"), button -> onClose())
					.bounds(width / 2 + 4, 120, 120, 20)
					.build());
			setInitialFocus(nameField);
		} else {
			int buttonWidth = Math.min(260, width - 20);
			String label = CheckpointText.fit("Back (the checkpoint is still being saved)",
					Math.max(40, buttonWidth - 8), this.font::width);
			addRenderableWidget(Button.builder(Component.literal(label), button -> closeWhileSaving())
					.bounds(width / 2 - buttonWidth / 2, height - 34, buttonWidth, 20)
					.build());
		}
	}

	private void closeWhileSaving() {
		RemoteCheckpointClient.cancel(remoteRequestId);
		remoteRequestId = -1;
		captureGeneration++;
		if (captureState.pending()) {
			CheckpointScreenshotCapture.cancel();
			captureState.clear();
		}
		busy = false;
		this.minecraft.setScreenAndShow(returnScreen);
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
		pendingName = name;
		saveStarted = false;
		captureState.clear();
		int generation = ++captureGeneration;
		busy = true;
		status = "Saving checkpoint...";
		statusError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		if (RemoteCheckpointClient.hasFeature(RemoteProtocol.FEATURE_SCREENSHOT) && takeScreenshot) {
			captureState.begin();
			boolean requested = CheckpointScreenshotCapture.request((png, error) -> {
				byte[] prepared = null;
				Throwable shotError = error;
				if (shotError == null) {
					try {
						prepared = CheckpointScreenshotCapture.prepareRemoteScreenshot(png);
					} catch (Throwable t) {
						shotError = t;
					}
				}
				byte[] finalShot = prepared;
				Throwable finalError = shotError;
				try {
					client.execute(() -> {
						if (client.gui.screen() == this && generation == captureGeneration && !saveStarted) {
							captureState.clear();
							saveRemote(client, name, finalShot, finalError);
						}
					});
				} catch (Throwable e) {
					CheckpointMod.LOGGER.warn("Game closing; checkpoint screenshot discarded", e);
				}
			});
			if (requested) {
				return;
			}
			captureState.clear();
			CheckpointScreenshotCapture.cancel();
			saveRemote(client, name, null, new IllegalStateException("A screenshot is already being taken."));
			return;
		}
		saveRemote(client, name, null, null);
	}

	private void saveRemote(Minecraft client, String name, byte[] screenshot, Throwable screenshotError) {
		if (saveStarted) {
			return;
		}
		saveStarted = true;
		captureState.clear();
		if (screenshot != null) {
			remoteRequestId = RemoteCheckpointClient.saveWithScreenshot(name, screenshot,
					(response, error) -> {
						if (client.gui.screen() != this) {
							return;
						}
						handleSaveResult(client, name, screenshotError, response, error);
					});
		} else {
			remoteRequestId = RemoteCheckpointClient.save(name, (response, error) -> {
				if (client.gui.screen() != this) {
					return;
				}
				handleSaveResult(client, name, screenshotError, response, error);
			});
		}
	}

	private void handleSaveResult(Minecraft client, String name, Throwable screenshotError,
			RemoteProtocol.Response response, String error) {
		remoteRequestId = -1;
		String result;
		boolean resultError = false;
		if (error != null) {
			result = "Could not save the checkpoint: " + error;
			resultError = true;
		} else if (response == null || !response.ok()) {
			String serverError = response == null || response.error() == null
					? "unknown error" : response.error();
			result = "Could not save the checkpoint: " + serverError;
			resultError = true;
		} else {
			Optional<String> hash = response.saveHash() == null || response.saveHash().isEmpty()
					? Optional.empty() : Optional.of(response.saveHash());
			if (hash.isPresent() && response.screenshotError() != null) {
				result = CheckpointText.screenshotFailed(response.screenshotError());
			} else if (hash.isPresent() && screenshotError != null) {
				result = CheckpointText.screenshotFailed(screenshotError);
			} else {
				result = CheckpointText.saveResult(name, hash);
			}
		}
		client.setScreenAndShow(new CheckpointTimelineScreen(listParent, serverName, result, resultError));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		CheckpointChrome.header(graphics, width);
		CheckpointChrome.note(graphics, width, 44, 20, CheckpointColors.BRASS);
		if (!busy) {
			CheckpointChrome.panel(graphics, width / 2 - 132, 66, 264, 82, CheckpointColors.BRASS);
		}
		super.extractRenderState(graphics);
		graphics.centeredText(this.font,
				Component.literal(CheckpointText.fit("Save checkpoint", Math.max(40, width - 20), this.font::width)),
				width / 2, 16, CheckpointColors.WHITE);
		graphics.centeredText(this.font,
				Component.literal(CheckpointText.fit("Give this moment of the world a name:",
						Math.max(40, width - 20), this.font::width)),
				width / 2, 52, CheckpointColors.GRAY);
		if (status != null) {
			String shown = CheckpointText.fit(CheckpointText.truncate(status, 160),
					Math.max(40, (width - 48) * 2), this.font::width);
			graphics.textWithWordWrap(this.font, Component.literal(shown),
					24, 156, width - 48, statusError ? CheckpointColors.RED : CheckpointColors.YELLOW);
		}
	}
}
