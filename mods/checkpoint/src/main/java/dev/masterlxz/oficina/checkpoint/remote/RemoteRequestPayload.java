package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client-to-server checkpoint request payload. */
public record RemoteRequestPayload(int requestId, byte[] data) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<RemoteRequestPayload> TYPE = new CustomPacketPayload.Type<>(
			Identifier.fromNamespaceAndPath(CheckpointMod.MOD_ID, "remote_request"));
	public static final StreamCodec<FriendlyByteBuf, RemoteRequestPayload> STREAM_CODEC =
			CustomPacketPayload.codec(RemoteRequestPayload::write, RemoteRequestPayload::new);

	public RemoteRequestPayload {
		if (data == null) {
			throw new IllegalArgumentException("Missing request payload.");
		}
	}

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(requestId);
		buf.writeByteArray(data);
	}

	private RemoteRequestPayload(FriendlyByteBuf buf) {
		this(buf.readVarInt(), buf.readByteArray(RemoteProtocol.MAX_REQUEST_BYTES));
	}

	@Override
	public CustomPacketPayload.Type<RemoteRequestPayload> type() {
		return TYPE;
	}
}
