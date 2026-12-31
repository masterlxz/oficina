package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.WorldFolders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;

/** Lists the worlds in the saves folder so one can be chosen to open its checkpoint timeline. */
public final class CheckpointWorldsScreen extends Screen {
	private static final int PER_PAGE = 5;
	private static final int ROW_START = 64;
	private static final int ROW_HEIGHT = 24;
	private final Screen parent;
	private final Path savesDir;
	private List<WorldFolders.World> worlds = List.of();
	private String loadError;
	private boolean loaded;
	private boolean loading;
	private int page;
	private int totalPages = 1;

	public CheckpointWorldsScreen(Screen parent, Path savesDir) {
		super(Component.literal("World checkpoints"));
		this.parent = parent;
		this.savesDir = savesDir;
	}

	@Override
	public boolean isPauseScreen() {
		return true;
	}

	@Override
	protected void init() {
		if (!loaded && !loading) {
			startLoading();
		}
		totalPages = Math.max(1, (worlds.size() + PER_PAGE - 1) / PER_PAGE);
		if (page >= totalPages) {
			page = totalPages - 1;
		}
		if (page < 0) {
			page = 0;
		}
		if (loaded && loadError == null) {
			int start = page * PER_PAGE;
			int end = Math.min(worlds.size(), start + PER_PAGE);
			for (int i = start; i < end; i++) {
				WorldFolders.World world = worlds.get(i);
				String label = CheckpointText.fit(world.name(), 220, this.font::width);
				addRenderableWidget(Button.builder(Component.literal(label),
								button -> this.minecraft.setScreenAndShow(
										new CheckpointTimelineScreen(this, world.path(), true, null, false)))
						.bounds(width / 2 - 120, ROW_START + (i - start) * ROW_HEIGHT, 240, 20)
						.build());
			}
			if (worlds.size() > PER_PAGE) {
				addRenderableWidget(Button.builder(Component.literal("Previous"), button -> {
							if (page > 0) {
								page--;
								rebuildWidgets();
							}
						})
						.bounds(width / 2 - 90, height - 52, 80, 20)
						.build());
				addRenderableWidget(Button.builder(Component.literal("Next"), button -> {
							if (page + 1 < totalPages) {
								page++;
								rebuildWidgets();
							}
						})
						.bounds(width / 2 + 10, height - 52, 80, 20)
						.build());
			}
		}
		addRenderableWidget(Button.builder(Component.literal("Back"), button -> onClose())
				.bounds(width / 2 - 75, height - 28, 150, 20)
				.build());
	}

	private void startLoading() {
		loading = true;
		Minecraft client = this.minecraft;
		try {
			Thread.ofVirtual().start(() -> {
				List<WorldFolders.World> result = List.of();
				String error = null;
				try {
					result = WorldFolders.list(savesDir);
				} catch (Throwable t) {
					CheckpointMod.LOGGER.error("Failed to list worlds in {}", savesDir, t);
					error = CheckpointText.error(t);
				}
				List<WorldFolders.World> finalResult = result;
				String finalError = error;
				try {
					client.execute(() -> {
						if (client.gui.screen() == this) {
							worlds = finalResult;
							loadError = finalError;
							loaded = true;
							loading = false;
							rebuildWidgets();
						}
					});
				} catch (Throwable e) {
					CheckpointMod.LOGGER.warn("Worlds screen closed before loading", e);
				}
			});
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start reading the worlds", t);
			loading = false;
			loaded = true;
			loadError = CheckpointText.error(t);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.setScreenAndShow(parent);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		boolean hasNote = loadError != null || (loaded && !worlds.isEmpty());
		int noteAccent = loadError != null ? CheckpointColors.RED : CheckpointColors.BRASS;
		CheckpointChrome.header(graphics, width);
		if (hasNote) {
			CheckpointChrome.note(graphics, width, 28, 26, noteAccent);
		}
		int contentBottom = 0;
		if (loaded && loadError == null && !worlds.isEmpty()) {
			int start = page * PER_PAGE;
			int end = Math.min(worlds.size(), start + PER_PAGE);
			int visible = end - start;
			CheckpointChrome.panel(graphics, width / 2 - 128, ROW_START - 4, 256, visible * ROW_HEIGHT + 4,
					CheckpointColors.BRASS);
			contentBottom = ROW_START - 4 + visible * ROW_HEIGHT + 4;
		}
		CheckpointChrome.footer(graphics, width, height, contentBottom);
		super.extractRenderState(graphics);
		String titleText = worlds.size() > PER_PAGE
				? "World checkpoints — page " + (page + 1) + " of " + totalPages
				: "World checkpoints";
		graphics.centeredText(this.font, Component.literal(titleText), width / 2, 14, CheckpointColors.WHITE);
		if (loadError != null) {
			String shown = CheckpointText.fit(CheckpointText.truncate("Could not read the worlds: " + loadError, 160),
					Math.max(40, (width - 48) * 2), this.font::width);
			graphics.textWithWordWrap(this.font, Component.literal(shown),
					24, 34, width - 48, CheckpointColors.RED);
			return;
		}
		if (!loaded) {
			graphics.centeredText(this.font, Component.literal("Loading worlds..."), width / 2, 90, CheckpointColors.GRAY);
			return;
		}
		if (worlds.isEmpty()) {
			graphics.centeredText(this.font, Component.literal("No worlds found in the saves folder."),
					width / 2, 90, CheckpointColors.GRAY);
			return;
		}
		graphics.centeredText(this.font, Component.literal("Choose a world to see and save checkpoints."),
				width / 2, 34, CheckpointColors.GRAY);
	}
}
