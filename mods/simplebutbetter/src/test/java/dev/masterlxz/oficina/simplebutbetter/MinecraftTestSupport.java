package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

/** Initializes Minecraft's registries once so mocked game classes can load in unit tests. */
public final class MinecraftTestSupport {
	private static boolean bootstrapped;

	private MinecraftTestSupport() {
	}

	public static synchronized void bootStrap() {
		if (bootstrapped) {
			return;
		}
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		bootstrapped = true;
	}
}
