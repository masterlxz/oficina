package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.Checkpoint;
import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.RestoreResult;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;

/** Timeline of a world: lists checkpoints, saves a new one and (with the world closed) goes back to an old one. */
public final class CheckpointTimelineScreen extends Screen {
	private static final int PER_PAGE = 5;
	private static final int ROW_START = 64;
	private static final int ROW_HEIGHT = 24;
	private static final int ROW_BUTTON_WIDTH = 120;
	private final Screen parent;
	private final Path worldDir;
	private final boolean worldClosed;
	private final String worldName;
	private String message;
	private boolean messageError;
	private List<Checkpoint> checkpoints = List.of();
	private String loadError;
	private boolean loaded;
	private boolean loading;
	private int page;
	private Checkpoint confirming;
	private boolean busy;

	public CheckpointTimelineScreen(Screen parent, Path worldDir, boolean worldClosed, String message, boolean messageError) {
		super(Component.literal("World checkpoints"));
		this.parent = parent;
		this.worldDir = worldDir;
		this.worldClosed = worldClosed;
		this.worldName = worldDir.getFileName() == null ? "world" : worldDir.getFileName().toString();
		this.message = message;
		this.messageError = messageError;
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
	protected void init() {
		if (!loaded && !loading) {
			startLoading();
		}
		int totalPages = totalPages();
		if (page >= totalPages) {
			page = totalPages - 1;
		}
		if (page < 0) {
			page = 0;
		}
		if (busy) {
			return;
		}
		if (!loaded || loadError != null) {
			addRenderableWidget(Button.builder(Component.literal("Back"), button -> onClose())
					.bounds(width / 2 - 75, height - 28, 150, 20)
					.build());
			return;
		}
		if (confirming != null) {
			addRenderableWidget(Button.builder(Component.literal("Go back to this checkpoint"), button -> confirmRestore(confirming))
					.bounds(width / 2 - 160, height - 28, 150, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Cancel"), button -> {
						confirming = null;
						rebuildWidgets();
					})
					.bounds(width / 2 + 10, height - 28, 150, 20)
					.build());
			return;
		}
		if (worldClosed) {
			int start = page * PER_PAGE;
			int end = Math.min(checkpoints.size(), start + PER_PAGE);
			for (int i = start; i < end; i++) {
				Checkpoint checkpoint = checkpoints.get(i);
				int y = ROW_START + (i - start) * ROW_HEIGHT;
				addRenderableWidget(Button.builder(Component.literal("Go back to this checkpoint"), button -> {
							confirming = checkpoint;
							rebuildWidgets();
						})
						.bounds(rowButtonX(), y, ROW_BUTTON_WIDTH, 20)
						.build());
			}
		}
		if (checkpoints.size() > PER_PAGE) {
			addRenderableWidget(Button.builder(Component.literal("Previous"), button -> {
						if (page > 0) {
							page--;
							rebuildWidgets();
						}
					})
					.bounds(width / 2 - 90, height - 52, 80, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Next"), button -> {
						if (page + 1 < totalPages()) {
							page++;
							rebuildWidgets();
						}
					})
					.bounds(width / 2 + 10, height - 52, 80, 20)
					.build());
		}
		addRenderableWidget(Button.builder(Component.literal("Save checkpoint"), button ->
						this.minecraft.setScreenAndShow(new SaveCheckpointScreen(this, parent, worldDir, worldClosed)))
				.bounds(width / 2 - 160, height - 28, 150, 20)
				.build());
		addRenderableWidget(Button.builder(Component.literal("Close"), button -> onClose())
				.bounds(width / 2 + 10, height - 28, 150, 20)
				.build());
	}

	private int rowButtonX() {
		return Math.min(width - ROW_BUTTON_WIDTH - 10, width / 2 + 60);
	}

	private void startLoading() {
		loading = true;
		Minecraft client = this.minecraft;
		try {
			Thread.ofVirtual().start(() -> {
				List<Checkpoint> result = List.of();
				String error = null;
				try {
					result = new CheckpointStore(worldDir).listCheckpoints();
				} catch (Throwable t) {
					CheckpointMod.LOGGER.error("Failed to list checkpoints of {}", worldDir, t);
					error = CheckpointText.error(t);
				}
				List<Checkpoint> finalResult = result;
				String finalError = error;
				try {
					client.execute(() -> {
						if (client.gui.screen() == this) {
							checkpoints = finalResult;
							loadError = finalError;
							loaded = true;
							loading = false;
							rebuildWidgets();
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

	private int totalPages() {
		return Math.max(1, (checkpoints.size() + PER_PAGE - 1) / PER_PAGE);
	}

	private void confirmRestore(Checkpoint target) {
		if (busy || target == null) {
			return;
		}
		confirming = null;
		busy = true;
		message = "Going back to \"" + CheckpointText.truncate(target.message(), 50) + "\"...";
		messageError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		try {
			Thread.ofVirtual().start(() -> {
				String result;
				boolean error = false;
				try {
					RestoreResult restored = new CheckpointStore(worldDir).restoreCheckpoint(target.hash());
					String shownName = CheckpointText.truncate(target.message(), 60);
					if (restored.alreadyAtTarget()) {
						result = "The world already matches checkpoint \"" + shownName + "\".";
					} else if (restored.backupHash().isPresent()) {
						result = "World is back at \"" + shownName + "\". The previous state was saved as checkpoint \""
								+ CheckpointText.truncate(restored.backupName(), 60) + "\".";
					} else {
						result = "World is back at \"" + shownName
								+ "\". The previous state was already saved in the timeline.";
					}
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

	private String fitRow(String text) {
		int maxWidth = Math.max(40, rowButtonX() - 20 - 8);
		return CheckpointText.fit(text, maxWidth, this.font::width);
	}

	private String fitTwoLines(String text) {
		int twoLines = Math.max(40, (width - 48) * 3 / 2);
		return CheckpointText.fit(text, twoLines, this.font::width);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		String titleText = "Checkpoints — " + worldName;
		if (loaded && checkpoints.size() > PER_PAGE) {
			titleText += " — page " + (page + 1) + " of " + totalPages();
		}
		graphics.centeredText(this.font,
				Component.literal(CheckpointText.fit(titleText, Math.max(40, width - 20), this.font::width)),
				width / 2, 12, CheckpointColors.WHITE);
		if (loadError != null) {
			graphics.textWithWordWrap(this.font,
					Component.literal(fitTwoLines("Could not read checkpoints: " + loadError)),
					24, 30, width - 48, CheckpointColors.RED);
			return;
		}
		if (message != null) {
			graphics.textWithWordWrap(this.font, Component.literal(fitTwoLines(CheckpointText.truncate(message, 160))),
					24, 30, width - 48, messageError ? CheckpointColors.RED : CheckpointColors.GRAY);
		} else if (!worldClosed) {
			graphics.textWithWordWrap(this.font,
					Component.literal(fitTwoLines(
							"To go back to a checkpoint, leave the world and open Checkpoints from the title screen.")),
					24, 30, width - 48, CheckpointColors.GRAY);
		}
		if (!loaded) {
			graphics.centeredText(this.font, Component.literal("Loading checkpoints..."), width / 2, 96, CheckpointColors.GRAY);
			return;
		}
		if (checkpoints.isEmpty()) {
			graphics.centeredText(this.font, Component.literal("No checkpoints yet."),
					width / 2, 96, CheckpointColors.GRAY);
			graphics.centeredText(this.font, Component.literal("Use Save checkpoint to create the first one."),
					width / 2, 112, CheckpointColors.DARK_GRAY);
			return;
		}
		int start = page * PER_PAGE;
		int end = Math.min(checkpoints.size(), start + PER_PAGE);
		for (int i = start; i < end; i++) {
			Checkpoint checkpoint = checkpoints.get(i);
			int y = ROW_START + (i - start) * ROW_HEIGHT;
			String text = fitRow(checkpoint.hash() + "  " + CheckpointText.date(checkpoint.date()) + "  " + checkpoint.message());
			graphics.text(this.font, Component.literal(text), 20, y + 6, CheckpointColors.WHITE);
		}
		if (confirming != null && !busy) {
			String prompt = "Go back the world to \"" + CheckpointText.truncate(confirming.message(), 50)
					+ "\"? Unsaved changes become a new checkpoint first.";
			graphics.textWithWordWrap(this.font, Component.literal(fitTwoLines(prompt)),
					24, height - 56, width - 48, CheckpointColors.YELLOW);
		}
	}
}
