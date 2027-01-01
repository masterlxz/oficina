package dev.masterlxz.oficina.simplebutbetter;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/** Server entrypoint: registers the reroll and container sort requests and validates them server-side. */
public final class SimpleButBetterMod implements ModInitializer {
	public static final String MOD_ID = "simplebutbetter";

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.serverboundPlay().register(RerollRequestPayload.TYPE, RerollRequestPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(RerollRequestPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			context.server().execute(() -> RerollServer.handle(player));
		});
		PayloadTypeRegistry.serverboundPlay().register(SortRequestPayload.TYPE, SortRequestPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(SortRequestPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			SortMode mode = payload.mode();
			context.server().execute(() -> SortServer.handle(player, SortMode.ROWS));
		});
	}
}
