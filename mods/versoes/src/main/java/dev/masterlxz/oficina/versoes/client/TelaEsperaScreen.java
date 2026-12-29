package dev.masterlxz.oficina.versoes.client;

import dev.masterlxz.oficina.versoes.VersionText;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Tela simples de espera que não pausa o servidor integrado, para o save+commit rodar. */
public final class TelaEsperaScreen extends Screen {
	private final Screen returnScreen;

	public TelaEsperaScreen(String message, Screen returnScreen) {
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
		String label = VersionText.fit("Voltar (a versão continua sendo guardada)",
				Math.max(40, Math.min(240, width - 30)), this.font::width);
		addRenderableWidget(Button.builder(Component.literal(label), button -> onClose())
				.bounds(width / 2 - Math.min(130, (width - 20) / 2), height - 34,
						Math.min(260, width - 20), 20)
				.build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(this.font,
				Component.literal(VersionText.fit(this.title.getString(), Math.max(40, width - 20), this.font::width)),
				width / 2, height / 2 - 12, VersoesColors.WHITE);
		String subtitle = VersionText.fit("Isso pode levar alguns segundos (ou mais em mundos grandes)...",
				Math.max(40, width - 20), this.font::width);
		graphics.centeredText(this.font, Component.literal(subtitle),
				width / 2, height / 2 + 4, VersoesColors.GRAY);
	}
}
