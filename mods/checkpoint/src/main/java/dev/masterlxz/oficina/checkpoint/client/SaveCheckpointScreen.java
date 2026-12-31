package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointSaveFlow;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.ScreenshotCaptureState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.Optional;

/** Asks for the checkpoint name and saves it with git; with the world open, saves the world first on a server thread. */
public final class SaveCheckpointScreen extends Screen {
	private final Screen returnScreen;
	private final Screen listParent;
	private final Path worldDir;
	private final boolean worldClosed;
	private EditBox nameField;
	private String status;
	private boolean statusError;
	private boolean busy;
	private String pendingName;
	private boolean takeScreenshot = true;
	private final ScreenshotCaptureState captureState = new ScreenshotCaptureState();
	private int captureGeneration;
	private boolean saveStarted;

	public SaveCheckpointScreen(Screen returnScreen, Screen listParent, Path worldDir, boolean worldClosed) {
		super(Component.literal("Save checkpoint"));
		this.returnScreen = returnScreen;
		this.listParent = listParent;
		this.worldDir = worldDir;
		this.worldClosed = worldClosed;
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
			this.minecraft.setScreenAndShow(returnScreen);
		}
	}

	@Override
	public void tick() {
		if (captureState.tick()) {
			CheckpointScreenshotCapture.cancel();
			if (this.minecraft != null) {
				save(this.minecraft, pendingName, null, new IllegalStateException("The screenshot timed out."));
			}
		}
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
							button -> this.minecraft.setScreenAndShow(returnScreen))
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
		if (!worldClosed && takeScreenshot) {
			captureState.begin();
			boolean requested = CheckpointScreenshotCapture.request((png, error) -> {
				try {
					client.execute(() -> {
						if (client.gui.screen() == this && generation == captureGeneration && !saveStarted) {
							captureState.clear();
							save(client, name, png, error);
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
			save(client, name, null, new IllegalStateException("A screenshot is already being taken."));
			return;
		}
		save(client, name, null, null);
	}

	private void save(Minecraft client, String name, byte[] screenshot, Throwable screenshotError) {
		if (saveStarted) {
			return;
		}
		saveStarted = true;
		captureState.clear();
		if (worldClosed) {
			try {
				Thread.ofVirtual().start(() -> saveOnVirtualThread(client, name, screenshot, screenshotError));
			} catch (Throwable e) {
				CheckpointMod.LOGGER.error("Could not start the thread to save the checkpoint", e);
				busy = false;
				status = "Could not start: " + CheckpointText.error(e);
				statusError = true;
				rebuildWidgets();
			}
			return;
		}

		var server = client.getSingleplayerServer();
		if (server == null) {
			busy = false;
			status = "Could not find the open world. Leave the world and open Checkpoints from the title screen.";
			statusError = true;
			rebuildWidgets();
			return;
		}
		try {
			WaitingScreen waiting = new WaitingScreen("Saving checkpoint...", returnScreen);
			client.setScreenAndShow(waiting);
			server.execute(() -> {
				String result;
				boolean error = false;
				try {
					server.saveEverything(false, true, true);
					CheckpointStore store = new CheckpointStore(worldDir);
					Optional<String> hash = store.saveCheckpoint(name);
					result = CheckpointSaveFlow.finishSave(store, name, hash, screenshot, screenshotError);
				} catch (Throwable t) {
					CheckpointMod.LOGGER.error("Failed to save checkpoint of {}", worldDir, t);
					error = true;
					result = "Could not save the checkpoint: " + CheckpointText.error(t);
				}
				String finalResult = result;
				boolean finalError = error;
				post(client, () -> {
					if (client.gui.screen() == waiting) {
						client.setScreenAndShow(
								new CheckpointTimelineScreen(listParent, worldDir, false, finalResult, finalError));
					}
				});
			});
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start saving the checkpoint", t);
			client.setScreenAndShow(new CheckpointTimelineScreen(listParent, worldDir, false,
					"Could not start saving the checkpoint: " + CheckpointText.error(t), true));
		}
	}

	private void saveOnVirtualThread(Minecraft client, String name, byte[] screenshot, Throwable screenshotError) {
		String result;
		boolean error = false;
		try {
			CheckpointStore store = new CheckpointStore(worldDir);
			Optional<String> hash = store.saveCheckpointWithWorldClosed(name);
			result = CheckpointSaveFlow.finishSave(store, name, hash, screenshot, screenshotError);
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Failed to save checkpoint of {}", worldDir, t);
			error = true;
			result = "Could not save the checkpoint: " + CheckpointText.error(t);
		}
		String finalResult = result;
		boolean finalError = error;
		post(client, () -> client.setScreenAndShow(
				new CheckpointTimelineScreen(listParent, worldDir, true, finalResult, finalError)));
	}

	private static void post(Minecraft client, Runnable action) {
		try {
			client.execute(action);
		} catch (Throwable e) {
			CheckpointMod.LOGGER.warn("Game closing; checkpoint notice discarded", e);
		}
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
