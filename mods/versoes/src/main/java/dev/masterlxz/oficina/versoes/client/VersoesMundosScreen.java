package dev.masterlxz.oficina.versoes.client;

import dev.masterlxz.oficina.versoes.VersoesMod;
import dev.masterlxz.oficina.versoes.WorldFolders;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Lista os mundos da pasta saves para escolher um e abrir o histórico de versões. */
public final class VersoesMundosScreen extends Screen {
	private static final int PER_PAGE = 5;
	private final Screen parent;
	private final Path savesDir;
	private List<WorldFolders.World> worlds = List.of();
	private String loadError;
	private int page;
	private int totalPages = 1;

	public VersoesMundosScreen(Screen parent, Path savesDir) {
		super(Component.literal("Versões dos mundos"));
		this.parent = parent;
		this.savesDir = savesDir;
	}

	@Override
	public boolean isPauseScreen() {
		return true;
	}

	@Override
	protected void init() {
		loadError = null;
		worlds = List.of();
		try {
			worlds = WorldFolders.list(savesDir);
		} catch (IOException | RuntimeException e) {
			VersoesMod.LOGGER.error("Falha ao listar mundos em {}", savesDir, e);
			loadError = "Não consegui ler a pasta de mundos: " + e.getMessage();
		}
		totalPages = Math.max(1, (worlds.size() + PER_PAGE - 1) / PER_PAGE);
		if (page >= totalPages) {
			page = totalPages - 1;
		}
		if (page < 0) {
			page = 0;
		}
		int start = page * PER_PAGE;
		int end = Math.min(worlds.size(), start + PER_PAGE);
		int y = 52;
		for (int i = start; i < end; i++) {
			WorldFolders.World world = worlds.get(i);
			String label = world.name().length() > 30 ? world.name().substring(0, 29) + "…" : world.name();
			addRenderableWidget(Button.builder(Component.literal(label),
							button -> this.minecraft.setScreenAndShow(
									new VersoesHistoricoScreen(this, world.path(), true, null, false)))
					.bounds(width / 2 - 120, y, 240, 20)
					.build());
			y += 24;
		}
		if (worlds.size() > PER_PAGE) {
			addRenderableWidget(Button.builder(Component.literal("Anterior"), button -> {
						if (page > 0) {
							page--;
							rebuildWidgets();
						}
					})
					.bounds(width / 2 - 90, height - 52, 80, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Próxima"), button -> {
						if (page + 1 < totalPages) {
							page++;
							rebuildWidgets();
						}
					})
					.bounds(width / 2 + 10, height - 52, 80, 20)
					.build());
		}
		addRenderableWidget(Button.builder(Component.literal("Voltar"), button -> onClose())
				.bounds(width / 2 - 75, height - 28, 150, 20)
				.build());
	}

	@Override
	public void onClose() {
		this.minecraft.setScreenAndShow(parent);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		String titleText = worlds.size() > PER_PAGE
				? "Versões dos mundos — página " + (page + 1) + " de " + totalPages
				: "Versões dos mundos";
		graphics.centeredText(this.font, Component.literal(titleText), width / 2, 14, 0xFFFFFF);
		if (loadError != null) {
			graphics.textWithWordWrap(this.font, Component.literal(loadError), 30, 34, width - 60, 0xFF5555);
			return;
		}
		if (worlds.isEmpty()) {
			graphics.centeredText(this.font, Component.literal("Nenhum mundo encontrado na pasta saves."),
					width / 2, 80, 0xA0A0A0);
			return;
		}
		graphics.centeredText(this.font, Component.literal("Escolha um mundo para ver e guardar versões."),
				width / 2, 34, 0xA0A0A0);
	}
}
