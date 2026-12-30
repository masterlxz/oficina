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
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;

/**
 * Vertical timeline of a world: newest checkpoint on top, one point per
 * checkpoint, click a point to select and (with the world closed) go back to it.
 */
public final class CheckpointTimelineScreen extends Screen {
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
	private int selected = -1;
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
		page = TimelineLayout.clampPage(page, checkpoints.size());
		if (selected >= checkpoints.size()) {
			selected = -1;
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
			addRenderableWidget(Button.builder(Component.literal("Go back"), button -> confirmRestore(confirming))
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
		if (checkpoints.size() > TimelineLayout.PER_PAGE) {
			addRenderableWidget(Button.builder(Component.literal("Previous"), button -> {
						if (page > 0) {
							page--;
							selected = -1;
							rebuildWidgets();
						}
					})
					.bounds(width / 2 - 90, height - 52, 80, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Next"), button -> {
						if (page + 1 < TimelineLayout.totalPages(checkpoints.size())) {
							page++;
							selected = -1;
							rebuildWidgets();
						}
					})
					.bounds(width / 2 + 10, height - 52, 80, 20)
					.build());
		}
		boolean canGoBack = worldClosed && selected >= 0 && selected < checkpoints.size();
		if (canGoBack) {
			int gap = 6;
			int available = Math.max(200, width - 24);
			int saveWidth = Math.min(120, available / 4);
			int closeWidth = Math.min(100, available / 4);
			int restoreWidth = available - saveWidth - closeWidth - 2 * gap;
			int total = saveWidth + restoreWidth + closeWidth + 2 * gap;
			int x = Math.max(4, (width - total) / 2);
			String saveLabel = CheckpointText.fit("Save checkpoint", saveWidth - 8, this.font::width);
			String restoreLabel = CheckpointText.fit("Go back to this checkpoint", restoreWidth - 8, this.font::width);
			String closeLabel = CheckpointText.fit("Close", closeWidth - 8, this.font::width);
			addRenderableWidget(Button.builder(Component.literal(saveLabel), button -> openSave())
					.bounds(x, height - 28, saveWidth, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal(restoreLabel), button -> {
						confirming = checkpoints.get(selected);
						rebuildWidgets();
					})
					.bounds(x + saveWidth + gap, height - 28, restoreWidth, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal(closeLabel), button -> onClose())
					.bounds(x + saveWidth + restoreWidth + 2 * gap, height - 28, closeWidth, 20)
					.build());
		} else {
			addRenderableWidget(Button.builder(Component.literal("Save checkpoint"), button -> openSave())
					.bounds(width / 2 - 160, height - 28, 150, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Close"), button -> onClose())
					.bounds(width / 2 + 10, height - 28, 150, 20)
					.build());
		}
	}

	private void openSave() {
		this.minecraft.setScreenAndShow(new SaveCheckpointScreen(this, parent, worldDir, worldClosed));
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (busy || !loaded || loadError != null || confirming != null || !event.isLeftMouse()) {
			return false;
		}
		int hit = TimelineLayout.hitTest(width, checkpoints.size(), page, event.x(), event.y());
		if (hit >= 0) {
			selected = hit;
			rebuildWidgets();
			return true;
		}
		return false;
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
						result = "The world is at checkpoint \"" + shownName + "\".";
					} else if (restored.savedTimelineName().isPresent()) {
						result = "World is back at \"" + shownName + "\". The previous Main timeline was kept as \""
								+ CheckpointText.truncate(restored.savedTimelineName().get(), 60) + "\".";
					} else {
						result = "World is back at \"" + shownName + "\".";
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

	private String fitTwoLines(String text) {
		int twoLines = Math.max(40, (width - 48) * 3 / 2);
		return CheckpointText.fit(text, twoLines, this.font::width);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		String titleText = "Checkpoints — " + worldName;
		if (loaded && checkpoints.size() > TimelineLayout.PER_PAGE) {
			titleText += " — page " + (page + 1) + " of " + TimelineLayout.totalPages(checkpoints.size());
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
		} else if (loaded && !checkpoints.isEmpty()) {
			graphics.textWithWordWrap(this.font,
					Component.literal(fitTwoLines(
							"Each point is a saved moment of this world. Newest is at the top. Click a point or card to select it; going back to an older checkpoint keeps the current Main timeline as a side timeline. Unsaved changes are discarded.")),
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
		int start = TimelineLayout.pageStart(page, checkpoints.size());
		int end = TimelineLayout.pageEnd(page, checkpoints.size());
		int firstNodeY = TimelineLayout.nodeY(0);
		int lastNodeY = TimelineLayout.nodeY(end - start - 1);
		int lineX = TimelineLayout.LINE_X;
		if (end - start > 1) {
			graphics.fill(lineX - 1, firstNodeY, lineX + 1, lastNodeY + 1, CheckpointColors.TIMELINE_LINE);
		}
		int mouseX = graphics.mouseX();
		int mouseY = graphics.mouseY();
		int cardLeft = TimelineLayout.CARD_LEFT;
		int cardRight = TimelineLayout.cardRight(width);
		for (int i = start; i < end; i++) {
			int row = i - start;
			int y = TimelineLayout.rowY(row);
			Checkpoint checkpoint = checkpoints.get(i);
			boolean isSelected = i == selected;
			boolean hovered = !busy && confirming == null && TimelineLayout.hitX(width, mouseX)
					&& mouseY >= y && mouseY < y + TimelineLayout.CARD_HEIGHT;
			int cardColor = isSelected ? CheckpointColors.CARD_SELECTED
					: hovered ? CheckpointColors.CARD_HOVER : CheckpointColors.CARD;
			graphics.fill(cardLeft, y, cardRight, y + TimelineLayout.CARD_HEIGHT, cardColor);
			graphics.outline(cardLeft, y, cardRight - cardLeft, TimelineLayout.CARD_HEIGHT,
					isSelected ? CheckpointColors.CARD_BORDER_SELECTED : CheckpointColors.CARD_BORDER);
			int nodeX = TimelineLayout.LINE_X;
			int nodeY = TimelineLayout.nodeY(row);
			int nodeColor = i == 0 ? CheckpointColors.NODE_CURRENT
					: isSelected ? CheckpointColors.NODE_SELECTED : CheckpointColors.NODE;
			graphics.fill(nodeX - 3, nodeY - 3, nodeX + 4, nodeY + 4, nodeColor);
			int textLeft = cardLeft + 8;
			int textMaxWidth = Math.max(20, cardRight - textLeft - 8);
			String name = CheckpointText.fit(checkpoint.message(), textMaxWidth, this.font::width);
			graphics.text(this.font, Component.literal(name), textLeft, y + 3, CheckpointColors.WHITE);
			String subtitle = CheckpointText.subtitle(checkpoint, i == 0);
			String fittedSubtitle = CheckpointText.fit(subtitle, textMaxWidth, this.font::width);
			graphics.text(this.font, Component.literal(fittedSubtitle), textLeft, y + 13,
					i == 0 ? CheckpointColors.GREEN : CheckpointColors.GRAY);
		}
		if (confirming != null && !busy) {
			String prompt = "Go back to checkpoint \"" + CheckpointText.truncate(confirming.message(), 50)
					+ "\"? Unsaved changes will be discarded.";
			if (checkpoints.indexOf(confirming) > 0) {
				prompt += " The current Main timeline will be kept as a side timeline.";
			}
			graphics.textWithWordWrap(this.font, Component.literal(fitTwoLines(prompt)),
					24, height - 56, width - 48, CheckpointColors.YELLOW);
		}
	}
}
