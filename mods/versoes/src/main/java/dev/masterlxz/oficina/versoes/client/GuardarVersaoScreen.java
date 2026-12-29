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
		String name = raw == null ? "" : raw.strip();
		if (name.isEmpty()) {
			status = "Dê um nome para a versão.";
			statusError = true;
			rebuildWidgets();
			return;
		}
		if (name.length() > SnapshotStore.MAX_NAME_LENGTH || name.indexOf('\n') >= 0 || name.indexOf('\r') >= 0) {
			status = "Use até " + SnapshotStore.MAX_NAME_LENGTH + " caracteres, numa linha só.";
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
			Thread.ofVirtual().start(() -> {
				String result;
				boolean error = false;
				try {
					Optional<String> hash = new SnapshotStore(worldDir).saveSnapshot(name);
					if (hash.isPresent()) {
						result = "Versão guardada: \"" + name + "\" (" + VersionText.shortHash(hash.get()) + ").";
					} else {
						result = "Nada mudou desde a última versão.";
					}
				} catch (RuntimeException e) {
					VersoesMod.LOGGER.error("Falha ao guardar versão de {}", worldDir, e);
					error = true;
					result = "Não foi possível guardar a versão: " + e.getMessage();
				}
				String finalResult = result;
				boolean finalError = error;
				client.execute(() -> client.setScreenAndShow(
						new VersoesHistoricoScreen(listParent, worldDir, true, finalResult, finalError)));
			});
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
		client.setScreenAndShow(new TelaEsperaScreen("Guardando versão..."));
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
			} catch (RuntimeException e) {
				VersoesMod.LOGGER.error("Falha ao guardar versão de {}", worldDir, e);
				error = true;
				result = "Não foi possível guardar a versão: " + e.getMessage();
			}
			String finalResult = result;
			boolean finalError = error;
			client.execute(() -> client.setScreenAndShow(
					new VersoesHistoricoScreen(listParent, worldDir, false, finalResult, finalError)));
		});
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(this.font, Component.literal("Guardar versão"), width / 2, 16, 0xFFFFFF);
		graphics.centeredText(this.font, Component.literal("Dê um nome para este momento do mundo:"),
				width / 2, 52, 0xA0A0A0);
		if (status != null) {
			graphics.textWithWordWrap(this.font, Component.literal(status), 30, 140, width - 60,
					statusError ? 0xFF5555 : 0xFFFF55);
		}
	}
}
