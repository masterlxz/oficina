package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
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
		HolderLookup.Provider worldLookup = VanillaRegistries.createWorldLookup();
		HolderLookup.Provider reloadable = VanillaRegistries.createReloadableLookup(worldLookup);
		BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
				.build(reloadable)
				.forEach(DataComponentInitializers.PendingComponents::apply);
		bootstrapped = true;
	}
}
