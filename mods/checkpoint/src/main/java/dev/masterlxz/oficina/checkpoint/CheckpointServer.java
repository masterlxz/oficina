package dev.masterlxz.oficina.checkpoint;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;

/** Server-side lifecycle hooks: applies a pending restore before the server loads levels. */
public final class CheckpointServer {
	private CheckpointServer() {
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STARTING.register(CheckpointServer::onServerStarting);
	}

	static void onServerStarting(MinecraftServer server) {
		Path pendingFile = PendingRestore.path(server.getServerDirectory());
		if (!Files.exists(pendingFile)) {
			return;
		}
		Path worldDir = server.getWorldPath(LevelResource.ROOT);
		try {
			var result = PendingRestoreApplier.apply(worldDir, pendingFile);
			if (result.isPresent()) {
				RestoreResult restored = result.get();
				if (restored.alreadyAtTarget()) {
					CheckpointMod.LOGGER.info("Pending restore: world already matches checkpoint \"{}\"",
							restored.target().message());
				} else {
					CheckpointMod.LOGGER.info("Pending restore applied: world is back at checkpoint \"{}\"",
							restored.target().message());
				}
			}
		} catch (Throwable t) {
			CheckpointMod.LOGGER.error("Could not apply pending restore from {}; the world was left unchanged and the pending file was kept",
					pendingFile, t);
		}
	}
}
