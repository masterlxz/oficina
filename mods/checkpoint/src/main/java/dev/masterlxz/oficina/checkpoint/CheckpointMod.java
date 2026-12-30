package dev.masterlxz.oficina.checkpoint;

import dev.masterlxz.oficina.checkpoint.remote.CheckpointNetwork;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CheckpointMod implements ModInitializer {
	public static final String MOD_ID = "checkpoint";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		CheckpointNetwork.registerPayloadTypes();
		CheckpointServer.register();
		LOGGER.info("Oficina — Checkpoints loaded");
	}
}
