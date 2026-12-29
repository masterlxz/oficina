package dev.masterlxz.oficina.versoes.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;

/** Botões "Versões" na tela inicial e no menu de pausa do singleplayer. */
public final class VersoesClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof TitleScreen) {
				Path savesDir = client.gameDirectory.toPath().resolve("saves");
				Button versoes = Button.builder(Component.literal("Versões"),
								button -> client.setScreenAndShow(new VersoesMundosScreen(screen, savesDir)))
						.bounds(4, 4, 80, 20)
						.build();
				Screens.getWidgets(screen).add(versoes);
			} else if (screen instanceof PauseScreen pauseScreen
					&& pauseScreen.showsPauseMenu()
					&& client.getSingleplayerServer() != null) {
				Path worldDir = client.getSingleplayerServer().getWorldPath(LevelResource.ROOT);
				Button versoes = Button.builder(Component.literal("Versões"),
								button -> client.setScreenAndShow(
										new VersoesHistoricoScreen(screen, worldDir, false, null, false)))
						.bounds(4, 4, 80, 20)
						.build();
				Screens.getWidgets(screen).add(versoes);
			}
		});
	}
}
