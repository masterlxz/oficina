package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointText;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;

/** Waiting or error screen shown after leaving a world to apply a checkpoint action. */
public final class TimelineActionScreen extends Screen {
	private final String message;
	private final Path worldDir;

	private TimelineActionScreen(String title, String message, Path worldDir) {
		super(Component.literal(title));
		this.message = message;
		this.worldDir = worldDir;
	}

	public static TimelineActionScreen waiting(String message) {
		return new TimelineActionScreen("World checkpoints", message, null);
	}

	public static TimelineActionScreen error(String message, Path worldDir) {
		return new TimelineActionScreen("World checkpoints", message, worldDir);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return worldDir != null;
	}

	@Override
	public void onClose() {
		if (worldDir == null) {
			return;
		}
		CheckpointClient.clearNotice();
		this.minecraft.setScreenAndShow(new TitleScreen());
	}

	@Override
	protected void init() {
		if (worldDir == null) {
			return;
		}
		int buttonWidth = Math.min(140, (width - 24) / 2);
		addRenderableWidget(Button.builder(Component.literal("Open world"),
						button -> InWorldTimelineFlow.openWorld(this.minecraft, worldDir))
				.bounds(width / 2 - buttonWidth - 4, height / 2 + 24, buttonWidth, 20)
				.build());
		addRenderableWidget(Button.builder(Component.literal("Back to title"), button -> onClose())
				.bounds(width / 2 + 4, height / 2 + 24, buttonWidth, 20)
				.build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(this.font, Component.literal("Checkpoints"), width / 2, 14, CheckpointColors.WHITE);
		int color = worldDir == null ? CheckpointColors.GRAY : CheckpointColors.RED;
		graphics.textWithWordWrap(this.font,
				Component.literal(CheckpointText.fit(CheckpointText.truncate(message, 220),
						Math.max(40, (width - 48) * 2), this.font::width)),
				24, 40, width - 48, color);
	}
}
