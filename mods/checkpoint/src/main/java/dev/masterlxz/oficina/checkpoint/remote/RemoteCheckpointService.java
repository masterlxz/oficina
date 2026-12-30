package dev.masterlxz.oficina.checkpoint.remote;

import java.nio.file.Path;

/** Server-side validation and execution of remote checkpoint requests. */
public final class RemoteCheckpointService {
	public static final String NEED_CHEATS = "You need cheats to use Checkpoints.";
	public static final String TOO_LARGE = "The checkpoint list is too large to show here.";

	private RemoteCheckpointService() {
	}

	public static byte[] handleRequest(byte[] requestData, boolean dedicated, boolean allowed, Path worldDir,
			Runnable saveWorld) {
		return new byte[0];
	}

	static byte[] encodeOrTooLarge(RemoteProtocol.Response response) {
		return new byte[0];
	}
}
