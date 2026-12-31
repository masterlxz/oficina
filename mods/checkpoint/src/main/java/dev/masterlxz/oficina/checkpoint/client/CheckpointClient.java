package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointText;
import dev.masterlxz.oficina.checkpoint.remote.RemoteResponsePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;

/** "Checkpoints" buttons on the title screen and in the singleplayer pause menu. */
public final class CheckpointClient implements ClientModInitializer {
	private static final JoinNotice NOTICE = new JoinNotice();
	private static Screen capabilityScreen;

	static JoinNotice notice() {
		return NOTICE;
	}

	static void clearNotice() {
		NOTICE.clear();
	}

	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(RemoteResponsePayload.TYPE,
				(payload, context) -> RemoteCheckpointClient.onResponse(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			RemoteCheckpointClient.requestClear();
			capabilityScreen = null;
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			RemoteCheckpointClient.tick();
			if (client.player == null || client.getSingleplayerServer() == null) {
				return;
			}
			String message = NOTICE.takeFor(client.getSingleplayerServer().getWorldPath(LevelResource.ROOT));
			if (message != null) {
				client.player.sendSystemMessage(Component.literal(message));
			}
		});
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof TitleScreen) {
				clearNotice();
				Path savesDir = client.gameDirectory.toPath().resolve("saves");
				Button checkpoints = Button.builder(Component.literal("Checkpoints"),
								button -> client.setScreenAndShow(new CheckpointWorldsScreen(screen, savesDir)))
						.bounds(4, 4, 90, 20)
						.build();
				Screens.getWidgets(screen).add(checkpoints);
			} else if (screen instanceof PauseScreen pauseScreen && pauseScreen.showsPauseMenu()) {
				if (client.getSingleplayerServer() != null) {
					Path worldDir = client.getSingleplayerServer().getWorldPath(LevelResource.ROOT);
					Button checkpoints = Button.builder(Component.literal("Checkpoints"),
									button -> client.setScreenAndShow(
											new CheckpointTimelineScreen(screen, worldDir, false, null, false)))
							.bounds(4, 4, 90, 20)
							.build();
					Screens.getWidgets(screen).add(checkpoints);
				} else if (RemoteCheckpointClient.isAvailable() && client.getCurrentServer() != null
						&& !client.getCurrentServer().isLan()) {
					String rawName = client.getCurrentServer().name;
					String cleanedName = rawName == null ? "" : CheckpointText.cleanDisplay(rawName);
					String titleName = cleanedName.isBlank() ? "Server" : cleanedName;
					boolean sameScreen = screen == capabilityScreen;
					if (sameScreen ? RemoteCheckpointClient.capabilityVisible()
							: RemoteCheckpointClient.capabilityLegacy()) {
						addRemoteCheckpointsButton(client, screen, titleName);
					}
					capabilityScreen = screen;
					RemoteCheckpointClient.requestCapability((response, error) -> {
						if (client.gui.screen() != screen) {
							return;
						}
						if (RemoteCheckpointClient.capabilityVisible()) {
							addRemoteCheckpointsButton(client, screen, titleName);
						} else {
							removeRemoteCheckpointsButton(screen);
						}
					});
				}
			}
		});
	}

	private static void addRemoteCheckpointsButton(Minecraft client, Screen screen, String titleName) {
		for (AbstractWidget widget : Screens.getWidgets(screen)) {
			if (widget instanceof Button button
					&& "Checkpoints".equals(button.getMessage().getString())) {
				return;
			}
		}
		Button checkpoints = Button.builder(Component.literal("Checkpoints"),
						button -> client.setScreenAndShow(
								new CheckpointTimelineScreen(screen, titleName, null, false)))
				.bounds(4, 4, 90, 20)
				.build();
		Screens.getWidgets(screen).add(checkpoints);
	}

	private static void removeRemoteCheckpointsButton(Screen screen) {
		Screens.getWidgets(screen).removeIf(widget -> widget instanceof Button button
				&& "Checkpoints".equals(button.getMessage().getString()));
	}
}
