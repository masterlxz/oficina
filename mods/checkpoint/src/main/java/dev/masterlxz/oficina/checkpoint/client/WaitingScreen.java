package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointText;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Simple waiting screen that does not pause the integrated server, so save+commit can run. */
public final class WaitingScreen extends Screen {
	private final Screen returnScreen;

	public WaitingScreen(String message, Screen returnScreen) {
		super(Component.literal(message));
		this.returnScreen = returnScreen;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return true;
	}

	@Override
	public void onClose() {
		this.minecraft.setScreenAndShow(returnScreen);
	}

	@Override
	protected void init() {
		int buttonWidth = Math.min(260, width - 20);
		String label = CheckpointText.fit("Back (the checkpoint is still being saved)",
				Math.max(40, buttonWidth - 8), this.font::width);
		addRenderableWidget(Button.builder(Component.literal(label), button -> onClose())
				.bounds(width / 2 - buttonWidth / 2, height - 34,
						buttonWidth, 20)
				.build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		int panelWidth = Math.min(320, width - 16);
		int panelY = height / 2 - 22;
		if (panelWidth > 0 && panelY >= 0) {
			CheckpointChrome.panel(graphics, (width - panelWidth) / 2, panelY, panelWidth, 44,
					CheckpointColors.BRASS);
		}
		super.extractRenderState(graphics);
		graphics.centeredText(this.font,
				Component.literal(CheckpointText.fit(this.title.getString(), Math.max(40, width - 20), this.font::width)),
				width / 2, height / 2 - 12, CheckpointColors.WHITE);
		String subtitle = CheckpointText.fit("This can take a few seconds (or longer in big worlds)...",
				Math.max(40, width - 20), this.font::width);
		graphics.centeredText(this.font, Component.literal(subtitle),
				width / 2, height / 2 + 4, CheckpointColors.GRAY);
	}
}
