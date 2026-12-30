package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;

import java.nio.file.Path;
import java.util.concurrent.Callable;

/** Runs a restore or timeline switch from an open singleplayer world: leaves the world, applies and reopens it. */
final class InWorldTimelineFlow {
	private InWorldTimelineFlow() {
	}

	/** Leaves the world (blocking until it is saved and closed) and applies the action when it is closed. */
	static void leaveAndRun(Minecraft client, Path worldDir, String waitingMessage, Callable<String> action,
			String errorPrefix) {
		client.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
		TimelineActionScreen waiting = TimelineActionScreen.waiting(waitingMessage);
		client.setScreenAndShow(waiting);
		try {
			Thread.ofVirtual().start(() -> {
				String result;
				boolean error = false;
				try {
					result = action.call();
				} catch (Throwable t) {
					CheckpointMod.LOGGER.error("Failed to apply a checkpoint action in {}", worldDir, t);
					error = true;
					result = errorPrefix + CheckpointText.error(t);
				}
				String finalResult = result;
				boolean finalError = error;
				try {
					client.execute(() -> {
						if (client.gui.screen() == waiting) {
							if (finalError) {
								client.setScreenAndShow(TimelineActionScreen.error(finalResult, worldDir));
							} else {
								CheckpointClient.notice().arm(worldDir, finalResult);
								openWorld(client, worldDir);
							}
						}
					});
				} catch (Throwable e) {
					CheckpointMod.LOGGER.warn("Game closing; checkpoint action result discarded", e);
				}
			});
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not start the checkpoint action thread for {}", worldDir, t);
			client.setScreenAndShow(TimelineActionScreen.error(errorPrefix + CheckpointText.error(t), worldDir));
		}
	}

	static void openWorld(Minecraft client, Path worldDir) {
		String levelId = worldDir == null || worldDir.getFileName() == null ? "" : worldDir.getFileName().toString();
		if (levelId.isEmpty()) {
			CheckpointClient.clearNotice();
			client.setScreenAndShow(new TitleScreen());
			return;
		}
		client.createWorldOpenFlows().openWorld(levelId, () -> {
			CheckpointClient.clearNotice();
			client.setScreenAndShow(new TitleScreen());
		});
	}
}
