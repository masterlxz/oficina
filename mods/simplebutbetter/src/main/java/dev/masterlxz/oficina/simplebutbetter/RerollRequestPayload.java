package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Empty client-to-server request to reroll the open merchant's offers. */
public record RerollRequestPayload() implements CustomPacketPayload {
	public static final RerollRequestPayload INSTANCE = new RerollRequestPayload();

	public static final CustomPacketPayload.Type<RerollRequestPayload> TYPE = new CustomPacketPayload.Type<>(
			Identifier.fromNamespaceAndPath(SimpleButBetterMod.MOD_ID, "reroll"));

	public static final StreamCodec<RegistryFriendlyByteBuf, RerollRequestPayload> CODEC = StreamCodec.of(
			(buf, payload) -> {
			},
			buf -> new RerollRequestPayload());

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
