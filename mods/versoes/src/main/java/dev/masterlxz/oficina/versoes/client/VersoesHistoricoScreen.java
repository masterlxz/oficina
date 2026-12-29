package dev.masterlxz.oficina.versoes.client;

import dev.masterlxz.oficina.versoes.RestoreResult;
import dev.masterlxz.oficina.versoes.Snapshot;
import dev.masterlxz.oficina.versoes.SnapshotStore;
import dev.masterlxz.oficina.versoes.VersionText;
import dev.masterlxz.oficina.versoes.VersoesMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;

/** Linha do tempo de um mundo: lista versões, guarda uma nova e (com o mundo fechado) volta para uma antiga. */
public final class VersoesHistoricoScreen extends Screen {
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
	private List<Snapshot> snapshots = List.of();
	private String loadError;
	private boolean loaded;
	private boolean loading;
	private int page;
	private Snapshot confirming;
	private boolean busy;

	public VersoesHistoricoScreen(Screen parent, Path worldDir, boolean worldClosed, String message, boolean messageError) {
		super(Component.literal("Versões do mundo"));
		this.parent = parent;
		this.worldDir = worldDir;
		this.worldClosed = worldClosed;
		this.worldName = worldDir.getFileName() == null ? "mundo" : worldDir.getFileName().toString();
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
			addRenderableWidget(Button.builder(Component.literal("Voltar"), button -> onClose())
					.bounds(width / 2 - 75, height - 28, 150, 20)
					.build());
			return;
		}
		if (confirming != null) {
			addRenderableWidget(Button.builder(Component.literal("Voltar para esta versão"), button -> confirmRestore(confirming))
					.bounds(width / 2 - 160, height - 28, 150, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Cancelar"), button -> {
						confirming = null;
						rebuildWidgets();
					})
					.bounds(width / 2 + 10, height - 28, 150, 20)
					.build());
			return;
		}
		if (worldClosed) {
			int start = page * PER_PAGE;
			int end = Math.min(snapshots.size(), start + PER_PAGE);
			for (int i = start; i < end; i++) {
				Snapshot snapshot = snapshots.get(i);
				int y = ROW_START + (i - start) * ROW_HEIGHT;
				addRenderableWidget(Button.builder(Component.literal("Voltar para esta versão"), button -> {
							confirming = snapshot;
							rebuildWidgets();
						})
						.bounds(rowButtonX(), y, ROW_BUTTON_WIDTH, 20)
						.build());
			}
		}
		if (snapshots.size() > PER_PAGE) {
			addRenderableWidget(Button.builder(Component.literal("Anterior"), button -> {
						if (page > 0) {
							page--;
							rebuildWidgets();
						}
					})
					.bounds(width / 2 - 90, height - 52, 80, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Próxima"), button -> {
						if (page + 1 < totalPages()) {
							page++;
							rebuildWidgets();
						}
					})
					.bounds(width / 2 + 10, height - 52, 80, 20)
					.build());
		}
		addRenderableWidget(Button.builder(Component.literal("Guardar versão agora"), button ->
						this.minecraft.setScreenAndShow(new GuardarVersaoScreen(this, parent, worldDir, worldClosed)))
				.bounds(width / 2 - 160, height - 28, 150, 20)
				.build());
		addRenderableWidget(Button.builder(Component.literal("Sair"), button -> onClose())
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
				List<Snapshot> result = List.of();
				String error = null;
				try {
					result = new SnapshotStore(worldDir).listSnapshots();
				} catch (Throwable t) {
					VersoesMod.LOGGER.error("Falha ao listar versões de {}", worldDir, t);
					error = VersionText.error(t);
				}
				List<Snapshot> finalResult = result;
				String finalError = error;
				try {
					client.execute(() -> {
						if (client.gui.screen() == this) {
							snapshots = finalResult;
							loadError = finalError;
							loaded = true;
							loading = false;
							rebuildWidgets();
						}
					});
				} catch (RuntimeException e) {
					VersoesMod.LOGGER.warn("Tela de versões fechada antes de carregar", e);
				}
			});
		} catch (Throwable t) {
			VersoesMod.LOGGER.error("Não consegui iniciar a leitura das versões", t);
			loading = false;
			loaded = true;
			loadError = VersionText.error(t);
		}
	}

	private int totalPages() {
		return Math.max(1, (snapshots.size() + PER_PAGE - 1) / PER_PAGE);
	}

	private void confirmRestore(Snapshot target) {
		if (busy || target == null) {
			return;
		}
		confirming = null;
		busy = true;
		message = "Voltando o mundo para \"" + VersionText.truncate(target.message(), 50) + "\"...";
		messageError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		try {
			Thread.ofVirtual().start(() -> {
				String result;
				boolean error = false;
				try {
					RestoreResult restored = new SnapshotStore(worldDir).restoreSnapshot(target.hash());
					String shownName = VersionText.truncate(target.message(), 60);
					if (restored.alreadyAtTarget()) {
						result = "O mundo já estava igual à versão \"" + shownName + "\".";
					} else if (restored.backupHash().isPresent()) {
						result = "Mundo voltado para \"" + shownName + "\". O estado anterior foi guardado como a versão \""
								+ VersionText.truncate(restored.backupName(), 60) + "\".";
					} else {
						result = "Mundo voltado para \"" + shownName
								+ "\". O estado anterior já estava guardado na linha do tempo.";
					}
				} catch (Throwable t) {
					VersoesMod.LOGGER.error("Falha ao voltar o mundo para a versão {}", target.hash(), t);
					error = true;
					result = "Não foi possível voltar: " + VersionText.error(t);
				}
				String finalResult = result;
				boolean finalError = error;
				try {
					client.execute(() -> {
						if (client.gui.screen() == this) {
							client.setScreenAndShow(new VersoesHistoricoScreen(parent, worldDir, worldClosed, finalResult, finalError));
						}
					});
				} catch (RuntimeException e) {
					VersoesMod.LOGGER.warn("Jogo fechando; resultado da volta descartado", e);
				}
			});
		} catch (Throwable t) {
			VersoesMod.LOGGER.error("Não consegui iniciar a volta para a versão {}", target.hash(), t);
			busy = false;
			message = "Não foi possível começar a voltar: " + VersionText.error(t);
			messageError = true;
			rebuildWidgets();
		}
	}

	private String fitRow(String text) {
		int maxWidth = Math.max(40, rowButtonX() - 20 - 8);
		if (this.font.width(text) <= maxWidth) {
			return text;
		}
		String ellipsis = "…";
		int end = text.length();
		while (end > 0) {
			end = text.offsetByCodePoints(end, -1);
			String candidate = text.substring(0, end) + ellipsis;
			if (this.font.width(candidate) <= maxWidth) {
				return candidate;
			}
		}
		return ellipsis;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		String titleText = "Versões de " + VersionText.truncate(worldName, 36);
		if (loaded && snapshots.size() > PER_PAGE) {
			titleText += " — página " + (page + 1) + " de " + totalPages();
		}
		graphics.centeredText(this.font, Component.literal(titleText), width / 2, 12, VersoesColors.WHITE);
		if (loadError != null) {
			graphics.textWithWordWrap(this.font, Component.literal("Não consegui ler as versões: " + loadError),
					24, 30, width - 48, VersoesColors.RED);
			return;
		}
		if (message != null) {
			graphics.textWithWordWrap(this.font, Component.literal(VersionText.truncate(message, 130)),
					24, 30, width - 48, messageError ? VersoesColors.RED : VersoesColors.GRAY);
		} else if (!worldClosed) {
			graphics.textWithWordWrap(this.font,
					Component.literal("Para voltar a uma versão, saia do mundo e abra Versões na tela inicial."),
					24, 30, width - 48, VersoesColors.GRAY);
		}
		if (!loaded) {
			graphics.centeredText(this.font, Component.literal("Carregando versões..."), width / 2, 96, VersoesColors.GRAY);
			return;
		}
		if (snapshots.isEmpty()) {
			graphics.centeredText(this.font, Component.literal("Nenhuma versão guardada ainda."),
					width / 2, 96, VersoesColors.GRAY);
			graphics.centeredText(this.font, Component.literal("Use Guardar versão agora para criar a primeira."),
					width / 2, 112, VersoesColors.DARK_GRAY);
			return;
		}
		int start = page * PER_PAGE;
		int end = Math.min(snapshots.size(), start + PER_PAGE);
		for (int i = start; i < end; i++) {
			Snapshot snapshot = snapshots.get(i);
			int y = ROW_START + (i - start) * ROW_HEIGHT;
			String text = fitRow(VersionText.row(snapshot));
			graphics.text(this.font, Component.literal(text), 20, y + 6, VersoesColors.WHITE);
		}
		if (confirming != null && !busy) {
			String prompt = "Voltar o mundo para \"" + VersionText.truncate(confirming.message(), 50)
					+ "\"? Se houver mudanças não guardadas, elas viram uma versão antes.";
			graphics.textWithWordWrap(this.font, Component.literal(prompt), 24, height - 56, width - 48, VersoesColors.YELLOW);
		}
	}
}
