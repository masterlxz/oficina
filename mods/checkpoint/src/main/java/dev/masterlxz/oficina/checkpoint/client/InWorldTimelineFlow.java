package dev.masterlxz.oficina.checkpoint.client;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;

import java.nio.file.Path;
import java.util.concurrent.Callable;

/** Runs a restore or timeline switch from an open singleplayer world: leaves the world, applies and reopens it. */
final class InWorldTimelineFlow {
	private InWorldTimelineFlow() {
	}

	/** Runs the action after the world is closed, showing a waiting screen and then reopening or reporting. */
	static void runAfterLeaving(Minecraft client, Path worldDir, String waitingMessage, Callable<String> action,
			String errorPrefix) {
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
			showError(client, worldDir, errorPrefix + CheckpointText.error(t));
		}
	}

	static void showError(Minecraft client, Path worldDir, String message) {
		try {
			client.setScreenAndShow(TimelineActionScreen.error(message, worldDir));
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not show the checkpoint action error for {}", worldDir, t);
			try {
				client.setScreenAndShow(new TitleScreen());
			} catch (Throwable fallback) {
				CheckpointMod.LOGGER.error("Could not return to the title after the checkpoint action error", fallback);
			}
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
