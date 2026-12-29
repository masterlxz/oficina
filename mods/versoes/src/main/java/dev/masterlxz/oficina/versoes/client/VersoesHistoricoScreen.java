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
	private static final int ROW_START = 50;
	private static final int ROW_HEIGHT = 24;
	private final Screen parent;
	private final Path worldDir;
	private final boolean worldClosed;
	private final String worldName;
	private String message;
	private boolean messageError;
	private List<Snapshot> snapshots = List.of();
	private String loadError;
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
		loadError = null;
		snapshots = List.of();
		try {
			snapshots = new SnapshotStore(worldDir).listSnapshots();
		} catch (RuntimeException e) {
			VersoesMod.LOGGER.error("Falha ao listar versões de {}", worldDir, e);
			loadError = "Não consegui ler as versões: " + e.getMessage();
		}
		int totalPages = totalPages();
		if (page >= totalPages) {
			page = totalPages - 1;
		}
		if (page < 0) {
			page = 0;
		}
		int start = page * PER_PAGE;
		int end = Math.min(snapshots.size(), start + PER_PAGE);
		if (worldClosed && !busy && confirming == null) {
			for (int i = start; i < end; i++) {
				Snapshot snapshot = snapshots.get(i);
				int y = ROW_START + (i - start) * ROW_HEIGHT;
				addRenderableWidget(Button.builder(Component.literal("Voltar"), button -> {
							confirming = snapshot;
							rebuildWidgets();
						})
						.bounds(width / 2 + 85, y, 65, 20)
						.build());
			}
		}
		if (busy) {
			return;
		}
		if (confirming != null) {
			addRenderableWidget(Button.builder(Component.literal("Confirmar volta"), button -> confirmRestore(confirming))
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
		addRenderableWidget(Button.builder(Component.literal("Voltar"), button -> onClose())
				.bounds(width / 2 + 10, height - 28, 150, 20)
				.build());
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
		message = "Voltando o mundo para \"" + target.message() + "\"...";
		messageError = false;
		rebuildWidgets();
		Minecraft client = this.minecraft;
		Thread.ofVirtual().start(() -> {
			String result;
			boolean error = false;
			try {
				RestoreResult restored = new SnapshotStore(worldDir).restoreSnapshot(target.hash());
				if (restored.alreadyAtTarget()) {
					result = "O mundo já estava igual à versão \"" + target.message() + "\".";
				} else {
					result = "Mundo voltado para \"" + target.message()
							+ "\". O estado anterior foi guardado como uma versão (Antes de voltar para "
							+ target.message() + ").";
				}
			} catch (RuntimeException e) {
				VersoesMod.LOGGER.error("Falha ao voltar o mundo para a versão {}", target.hash(), e);
				error = true;
				result = "Não foi possível voltar: " + e.getMessage();
			}
			String finalResult = result;
			boolean finalError = error;
			client.execute(() -> {
				if (client.gui.screen() == this) {
					busy = false;
					page = 0;
					message = finalResult;
					messageError = finalError;
					rebuildWidgets();
				} else {
					client.setScreenAndShow(new VersoesHistoricoScreen(parent, worldDir, worldClosed, finalResult, finalError));
				}
			});
		});
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		String titleText = "Versões de " + worldName;
		if (snapshots.size() > PER_PAGE) {
			titleText += " — página " + (page + 1) + " de " + totalPages();
		}
		graphics.centeredText(this.font, Component.literal(titleText), width / 2, 12, 0xFFFFFF);
		if (loadError != null) {
			graphics.centeredText(this.font, Component.literal(loadError), width / 2, 30, 0xFF5555);
			return;
		}
		if (message != null) {
			graphics.centeredText(this.font, Component.literal(message), width / 2, 30,
					messageError ? 0xFF5555 : 0xA0A0A0);
		} else if (!worldClosed) {
			graphics.centeredText(this.font,
					Component.literal("Para voltar a uma versão, saia do mundo e abra Versões na tela inicial."),
					width / 2, 30, 0xA0A0A0);
		}
		if (snapshots.isEmpty()) {
			graphics.centeredText(this.font, Component.literal("Nenhuma versão guardada ainda."),
					width / 2, 80, 0xA0A0A0);
			graphics.centeredText(this.font, Component.literal("Use Guardar versão agora para criar a primeira."),
					width / 2, 96, 0x808080);
			return;
		}
		int start = page * PER_PAGE;
		int end = Math.min(snapshots.size(), start + PER_PAGE);
		for (int i = start; i < end; i++) {
			Snapshot snapshot = snapshots.get(i);
			int y = ROW_START + (i - start) * ROW_HEIGHT;
			String text = VersionText.row(snapshot);
			if (text.length() > 42) {
				text = text.substring(0, 41) + "…";
			}
			graphics.text(this.font, Component.literal(text), width / 2 - 150, y + 6, 0xFFFFFF);
		}
		if (confirming != null && !busy) {
			String prompt = "Voltar o mundo para \"" + confirming.message()
					+ "\"? O estado atual será guardado antes.";
			if (prompt.length() > 70) {
				prompt = prompt.substring(0, 69) + "…";
			}
			graphics.centeredText(this.font, Component.literal(prompt), width / 2, height - 52, 0xFFFF55);
		}
	}
}
