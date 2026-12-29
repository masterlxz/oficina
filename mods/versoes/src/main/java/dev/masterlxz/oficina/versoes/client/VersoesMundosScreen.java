package dev.masterlxz.oficina.versoes.client;

import dev.masterlxz.oficina.versoes.VersionText;
import dev.masterlxz.oficina.versoes.VersoesMod;
import dev.masterlxz.oficina.versoes.WorldFolders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;

/** Lista os mundos da pasta saves para escolher um e abrir o histórico de versões. */
public final class VersoesMundosScreen extends Screen {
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
				String label = VersionText.fit(world.name(), 220, this.font::width);
				addRenderableWidget(Button.builder(Component.literal(label),
								button -> this.minecraft.setScreenAndShow(
										new VersoesHistoricoScreen(this, world.path(), true, null, false)))
						.bounds(width / 2 - 120, ROW_START + (i - start) * ROW_HEIGHT, 240, 20)
						.build());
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
		}
		addRenderableWidget(Button.builder(Component.literal("Voltar"), button -> onClose())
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
					VersoesMod.LOGGER.error("Falha ao listar mundos em {}", savesDir, t);
					error = VersionText.error(t);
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
				} catch (RuntimeException e) {
					VersoesMod.LOGGER.warn("Tela de mundos fechada antes de carregar", e);
				}
			});
		} catch (Throwable t) {
			VersoesMod.LOGGER.error("Não consegui iniciar a leitura dos mundos", t);
			loading = false;
			loaded = true;
			loadError = VersionText.error(t);
		}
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
		graphics.centeredText(this.font, Component.literal(titleText), width / 2, 14, VersoesColors.WHITE);
		if (loadError != null) {
			String shown = VersionText.fit(VersionText.truncate("Não consegui ler os mundos: " + loadError, 160),
					Math.max(40, (width - 48) * 2), this.font::width);
			graphics.textWithWordWrap(this.font, Component.literal(shown),
					24, 34, width - 48, VersoesColors.RED);
			return;
		}
		if (!loaded) {
			graphics.centeredText(this.font, Component.literal("Carregando mundos..."), width / 2, 90, VersoesColors.GRAY);
			return;
		}
		if (worlds.isEmpty()) {
			graphics.centeredText(this.font, Component.literal("Nenhum mundo encontrado na pasta saves."),
					width / 2, 90, VersoesColors.GRAY);
			return;
		}
		graphics.centeredText(this.font, Component.literal("Escolha um mundo para ver e guardar versões."),
				width / 2, 34, VersoesColors.GRAY);
	}
}
