package dev.masterlxz.oficina.versoes.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Tela simples de espera que não pausa o servidor integrado, para o save+commit rodar. */
public final class TelaEsperaScreen extends Screen {
	public TelaEsperaScreen(String message) {
		super(Component.literal(message));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	@Override
	public void onClose() {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(this.font, this.title, width / 2, height / 2 - 12, VersoesColors.WHITE);
		graphics.centeredText(this.font, Component.literal("Isso pode levar alguns segundos (ou mais em mundos grandes)..."),
				width / 2, height / 2 + 4, VersoesColors.GRAY);
	}
}
