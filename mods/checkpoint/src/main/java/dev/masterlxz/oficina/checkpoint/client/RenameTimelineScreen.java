package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;

/** Asks for a new name for a side timeline and renames it in the metadata. */
public final class RenameTimelineScreen extends Screen {
	private final Screen parent;
	private final Screen listParent;
	private final Path worldDir;
	private final boolean worldClosed;
	private final boolean remote;
	private final String remoteName;
	private final String timelineId;
	private final String timelineName;
	private int remoteRequestId = -1;
	private EditBox nameField;
	private String status;
	private boolean statusError;
	private boolean busy;
	private String pendingName;

	public RenameTimelineScreen(Screen parent, Screen listParent, Path worldDir, boolean worldClosed,
			String timelineId, String timelineName) {
		this(parent, listParent, worldDir, worldClosed, false, null, timelineId, timelineName);
	}

	public RenameTimelineScreen(Screen parent, Screen listParent, String remoteName,
			String timelineId, String timelineName) {
		this(parent, listParent, null, false, true, remoteName, timelineId, timelineName);
	}

	private RenameTimelineScreen(Screen parent, Screen listParent, Path worldDir, boolean worldClosed,
			boolean remote, String remoteName, String timelineId, String timelineName) {
		super(Component.literal("Rename timeline"));
		this.parent = parent;
		this.listParent = listParent;
		this.worldDir = worldDir;
		this.worldClosed = worldClosed;
		this.remote = remote;
		this.remoteName = remoteName;
		this.timelineId = timelineId;
		this.timelineName = timelineName;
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
		if (remoteRequestId >= 0) {
			RemoteCheckpointClient.cancel(remoteRequestId);
			remoteRequestId = -1;
		}
		super.removed();
	}

	@Override
	protected void init() {
		nameField = new EditBox(this.font, width / 2 - 120, 76, 240, 20, Component.literal("Timeline name"));
		nameField.setMaxLength(CheckpointStore.MAX_NAME_LENGTH);
		nameField.setHint(Component.literal("e.g. before the house"));
		nameField.setValue(pendingName != null ? pendingName : timelineName);
		nameField.setEditable(!busy);
		addRenderableWidget(nameField);
		if (!busy) {
			addRenderableWidget(Button.builder(Component.literal("Save"), button -> submit())
					.bounds(width / 2 - 124, 108, 120, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Cancel"),
							button -> this.minecraft.setScreenAndShow(parent))
					.bounds(width / 2 + 4, 108, 120, 20)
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
			name = CheckpointStore.validateTimelineName(raw);
		} catch (IllegalArgumentException e) {
			pendingName = raw;
			status = e.getMessage();
			statusError = true;
			rebuildWidgets();
			return;
		}
		pendingName = name;
		busy = true;
		status = "Renaming timeline...";
		statusError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		if (remote) {
			submitRemote(client, name);
			return;
		}
		try {
			Thread.ofVirtual().start(() -> {
				String error = null;
				try {
					new CheckpointStore(worldDir).renameTimeline(timelineId, name);
				} catch (Throwable t) {
					CheckpointMod.LOGGER.error("Failed to rename timeline {} of {}", timelineId, worldDir, t);
					error = CheckpointText.error(t);
				}
				String finalError = error;
				try {
					client.execute(() -> {
						if (client.gui.screen() != this) {
							return;
						}
						if (finalError == null) {
							client.setScreenAndShow(
									new CheckpointTimelineScreen(listParent, worldDir, worldClosed,
											CheckpointText.renameResult(name), false, timelineId));
						} else {
							busy = false;
							status = "Could not rename the timeline: " + finalError;
							statusError = true;
							rebuildWidgets();
						}
					});
				} catch (Throwable e) {
					CheckpointMod.LOGGER.warn("Rename screen closed before the rename finished", e);
				}
			});
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start renaming timeline {}", timelineId, t);
			busy = false;
			status = "Could not start: " + CheckpointText.error(t);
			statusError = true;
			rebuildWidgets();
		}
	}

	private void submitRemote(Minecraft client, String name) {
		remoteRequestId = RemoteCheckpointClient.rename(timelineId, name, (response, error) -> {
			if (client.gui.screen() != this) {
				return;
			}
			remoteRequestId = -1;
			String resultError = null;
			if (error != null) {
				resultError = error;
			} else if (response == null || !response.ok()) {
				resultError = response == null || response.error() == null
						? "unknown error" : response.error();
			}
			if (resultError == null) {
				client.setScreenAndShow(new CheckpointTimelineScreen(
						listParent, remoteName, CheckpointText.renameResult(name), false, timelineId));
			} else {
				busy = false;
				status = "Could not rename the timeline: " + resultError;
				statusError = true;
				rebuildWidgets();
			}
		});
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		CheckpointChrome.header(graphics, width);
		CheckpointChrome.note(graphics, width, 44, 20, CheckpointColors.BRASS);
		if (!busy) {
			CheckpointChrome.panel(graphics, width / 2 - 132, 70, 264, 64, CheckpointColors.BRASS);
		}
		super.extractRenderState(graphics);
		graphics.centeredText(this.font,
				Component.literal(CheckpointText.fit("Rename timeline", Math.max(40, width - 20), this.font::width)),
				width / 2, 16, CheckpointColors.WHITE);
		graphics.centeredText(this.font,
				Component.literal(CheckpointText.fit("Give this side timeline a new name:",
						Math.max(40, width - 20), this.font::width)),
				width / 2, 52, CheckpointColors.GRAY);
		if (status != null) {
			List<String> lines = CheckpointText.wrap(status, Math.max(40, width - 48), this.font::width);
			int shown = Math.min(lines.size(), 2);
			for (int i = 0; i < shown; i++) {
				String line = lines.get(i);
				if (i == shown - 1 && lines.size() > 2) {
					line = CheckpointText.fit(line + "…", Math.max(40, width - 48), this.font::width);
				}
				graphics.text(this.font, Component.literal(line), 24, 142 + i * 10,
						statusError ? CheckpointColors.RED : CheckpointColors.YELLOW);
			}
		}
	}
}
