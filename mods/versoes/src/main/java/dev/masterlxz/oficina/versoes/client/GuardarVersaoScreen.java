package dev.masterlxz.oficina.versoes.client;

import dev.masterlxz.oficina.versoes.SnapshotStore;
import dev.masterlxz.oficina.versoes.VersionText;
import dev.masterlxz.oficina.versoes.VersoesMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.Optional;

/** Pede o nome da versão e guarda pelo git; em mundo aberto, salva o mundo antes numa thread do servidor. */
public final class GuardarVersaoScreen extends Screen {
	private final Screen returnScreen;
	private final Screen listParent;
	private final Path worldDir;
	private final boolean worldClosed;
	private EditBox nameField;
	private String status;
	private boolean statusError;
	private boolean busy;
	private String pendingName;

	public GuardarVersaoScreen(Screen returnScreen, Screen listParent, Path worldDir, boolean worldClosed) {
		super(Component.literal("Guardar versão"));
		this.returnScreen = returnScreen;
		this.listParent = listParent;
		this.worldDir = worldDir;
		this.worldClosed = worldClosed;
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
			this.minecraft.setScreenAndShow(returnScreen);
		}
	}

	@Override
	protected void init() {
		nameField = new EditBox(this.font, width / 2 - 120, 76, 240, 20, Component.literal("Nome da versão"));
		nameField.setMaxLength(SnapshotStore.MAX_NAME_LENGTH);
		nameField.setHint(Component.literal("Ex.: antes da casa"));
		if (pendingName != null) {
			nameField.setValue(pendingName);
		}
		nameField.setEditable(!busy);
		addRenderableWidget(nameField);
		if (!busy) {
			addRenderableWidget(Button.builder(Component.literal("Guardar"), button -> submit())
					.bounds(width / 2 - 124, 108, 120, 20)
					.build());
			addRenderableWidget(Button.builder(Component.literal("Cancelar"),
							button -> this.minecraft.setScreenAndShow(returnScreen))
					.bounds(width / 2 + 4, 108, 120, 20)
					.build());
			setInitialFocus(nameField);
		}
	}

	private void submit() {
		if (busy || nameField == null) {
			return;
		}
		String raw = nameField.getValue();
		String name;
		try {
			name = SnapshotStore.validateName(raw == null ? "" : raw);
		} catch (IllegalArgumentException e) {
			status = e.getMessage();
			statusError = true;
			rebuildWidgets();
			return;
		}
		pendingName = name;
		busy = true;
		status = "Guardando versão...";
		statusError = false;
		rebuildWidgets();

		Minecraft client = this.minecraft;
		if (worldClosed) {
			try {
				Thread.ofVirtual().start(() -> saveOnVirtualThread(client, name));
			} catch (Throwable e) {
				VersoesMod.LOGGER.error("Não consegui iniciar a thread para guardar a versão", e);
				busy = false;
				status = "Não foi possível iniciar: " + VersionText.error(e);
				statusError = true;
				rebuildWidgets();
			}
			return;
		}

		var server = client.getSingleplayerServer();
		if (server == null) {
			busy = false;
			status = "Não achei o mundo aberto. Saia do mundo e abra Versões na tela inicial.";
			statusError = true;
			rebuildWidgets();
			return;
		}
		try {
			TelaEsperaScreen waiting = new TelaEsperaScreen("Guardando versão...", returnScreen);
			client.setScreenAndShow(waiting);
			server.execute(() -> {
				String result;
				boolean error = false;
				try {
					server.saveEverything(false, true, true);
					Optional<String> hash = new SnapshotStore(worldDir).saveSnapshot(name);
					if (hash.isPresent()) {
						result = "Versão guardada: \"" + name + "\" (" + VersionText.shortHash(hash.get()) + ").";
					} else {
						result = "Nada mudou desde a última versão.";
					}
				} catch (Throwable t) {
					VersoesMod.LOGGER.error("Falha ao guardar versão de {}", worldDir, t);
					error = true;
					result = "Não foi possível guardar a versão: " + VersionText.error(t);
				}
				String finalResult = result;
				boolean finalError = error;
				post(client, () -> {
					if (client.gui.screen() == waiting) {
						client.setScreenAndShow(
								new VersoesHistoricoScreen(listParent, worldDir, false, finalResult, finalError));
					}
				});
			});
		} catch (Throwable t) {
			VersoesMod.LOGGER.error("Não consegui começar a guardar a versão", t);
			client.setScreenAndShow(new VersoesHistoricoScreen(listParent, worldDir, false,
					"Não foi possível começar a guardar a versão: " + VersionText.error(t), true));
		}
	}

	private void saveOnVirtualThread(Minecraft client, String name) {
		String result;
		boolean error = false;
		try {
			Optional<String> hash = new SnapshotStore(worldDir).saveSnapshotWithWorldClosed(name);
			if (hash.isPresent()) {
				result = "Versão guardada: \"" + name + "\" (" + VersionText.shortHash(hash.get()) + ").";
			} else {
				result = "Nada mudou desde a última versão.";
			}
		} catch (Throwable t) {
			VersoesMod.LOGGER.error("Falha ao guardar versão de {}", worldDir, t);
			error = true;
			result = "Não foi possível guardar a versão: " + VersionText.error(t);
		}
		String finalResult = result;
		boolean finalError = error;
		post(client, () -> client.setScreenAndShow(
				new VersoesHistoricoScreen(listParent, worldDir, true, finalResult, finalError)));
	}

	private static void post(Minecraft client, Runnable action) {
		try {
			client.execute(action);
		} catch (Throwable e) {
			VersoesMod.LOGGER.warn("Jogo fechando; aviso de versão descartado", e);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(this.font,
				Component.literal(VersionText.fit("Guardar versão", Math.max(40, width - 20), this.font::width)),
				width / 2, 16, VersoesColors.WHITE);
		graphics.centeredText(this.font,
				Component.literal(VersionText.fit("Dê um nome para este momento do mundo:",
						Math.max(40, width - 20), this.font::width)),
				width / 2, 52, VersoesColors.GRAY);
		if (status != null) {
			String shown = VersionText.fit(VersionText.truncate(status, 160),
					Math.max(40, (width - 48) * 2), this.font::width);
			graphics.textWithWordWrap(this.font, Component.literal(shown),
					24, 142, width - 48, statusError ? VersoesColors.RED : VersoesColors.YELLOW);
		}
	}
}
