package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server-to-client chunk of a checkpoint response. */
public record RemoteResponsePayload(int requestId, int chunkIndex, int chunkCount, byte[] chunk)
		implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<RemoteResponsePayload> TYPE = new CustomPacketPayload.Type<>(
			Identifier.fromNamespaceAndPath(CheckpointMod.MOD_ID, "remote_response"));
	public static final StreamCodec<FriendlyByteBuf, RemoteResponsePayload> STREAM_CODEC =
			CustomPacketPayload.codec(RemoteResponsePayload::write, RemoteResponsePayload::new);

	public RemoteResponsePayload {
		if (chunk == null) {
			throw new IllegalArgumentException("Missing response chunk.");
		}
	}

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(requestId);
		buf.writeVarInt(chunkIndex);
		buf.writeVarInt(chunkCount);
		buf.writeByteArray(chunk);
	}

	private RemoteResponsePayload(FriendlyByteBuf buf) {
		this(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
				buf.readByteArray(RemoteProtocol.MAX_CHUNK_BYTES));
	}

	@Override
	public CustomPacketPayload.Type<RemoteResponsePayload> type() {
		return TYPE;
	}
}
