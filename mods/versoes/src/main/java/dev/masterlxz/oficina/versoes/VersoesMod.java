package dev.masterlxz.oficina.versoes;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class VersoesMod implements ModInitializer {
	public static final String MOD_ID = "versoes";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		VersoesCommand.register();
		LOGGER.info("Oficina — Versões carregado");
	}
}
