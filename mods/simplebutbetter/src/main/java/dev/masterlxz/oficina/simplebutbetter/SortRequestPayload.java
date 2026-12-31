package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client-to-server request to sort the open storage container. */
public record SortRequestPayload(SortMode mode) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<SortRequestPayload> TYPE = new CustomPacketPayload.Type<>(
			Identifier.fromNamespaceAndPath(SimpleButBetterMod.MOD_ID, "sortx"));

	public static final StreamCodec<RegistryFriendlyByteBuf, SortRequestPayload> CODEC = StreamCodec.of(
			(buf, payload) -> buf.writeBoolean(payload.mode() == SortMode.COLUMNS),
			buf -> new SortRequestPayload(buf.readBoolean() ? SortMode.COLUMNS : SortMode.ROWS));

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
