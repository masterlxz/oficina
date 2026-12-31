package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Optional;

/** Asks for the checkpoint name and saves it on the server (no local screenshot). */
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
	public void removed() {
		RemoteCheckpointClient.cancel(remoteRequestId);
		remoteRequestId = -1;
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
		busy = true;
		status = "Saving checkpoint...";
		statusError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		remoteRequestId = RemoteCheckpointClient.save(name, (response, error) -> {
			if (client.gui.screen() != this) {
				return;
			}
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
				String hash = response.saveHash();
				result = CheckpointText.saveResult(name,
						hash == null || hash.isEmpty() ? Optional.empty() : Optional.of(hash));
			}
			client.setScreenAndShow(new CheckpointTimelineScreen(listParent, serverName, result, resultError));
		});
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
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
