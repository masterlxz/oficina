package dev.masterlxz.oficina.checkpoint.remote;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/** Payload type registration and server response chunk sending. */
public final class CheckpointNetwork {
	private CheckpointNetwork() {
	}

	public static void registerPayloadTypes() {
		PayloadTypeRegistry.serverboundPlay().register(RemoteRequestPayload.TYPE, RemoteRequestPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(RemoteUploadPayload.TYPE, RemoteUploadPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(RemoteResponsePayload.TYPE, RemoteResponsePayload.STREAM_CODEC);
	}

	public static void sendResponse(ServerPlayer player, int requestId, byte[] response) {
		List<byte[]> chunks = RemoteProtocol.splitChunks(response);
		for (int i = 0; i < chunks.size(); i++) {
			ServerPlayNetworking.send(player,
					new RemoteResponsePayload(requestId, i, chunks.size(), chunks.get(i)));
		}
	}
}
