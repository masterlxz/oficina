package dev.masterlxz.oficina.checkpoint.remote;

import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client-to-server chunk of a checkpoint request upload. */
public record RemoteUploadPayload(int requestId, int chunkIndex, int chunkCount, byte[] chunk)
		implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<RemoteUploadPayload> TYPE = new CustomPacketPayload.Type<>(
			Identifier.fromNamespaceAndPath(CheckpointMod.MOD_ID, "remote_upload"));
	public static final StreamCodec<FriendlyByteBuf, RemoteUploadPayload> STREAM_CODEC =
			CustomPacketPayload.codec(RemoteUploadPayload::write, RemoteUploadPayload::new);

	public RemoteUploadPayload {
		if (chunk == null) {
			throw new IllegalArgumentException("Missing upload chunk.");
		}
	}

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(requestId);
		buf.writeVarInt(chunkIndex);
		buf.writeVarInt(chunkCount);
		buf.writeByteArray(chunk);
	}

	private RemoteUploadPayload(FriendlyByteBuf buf) {
		this(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
				buf.readByteArray(RemoteProtocol.MAX_CHUNK_BYTES));
	}

	@Override
	public CustomPacketPayload.Type<RemoteUploadPayload> type() {
		return TYPE;
	}
}
