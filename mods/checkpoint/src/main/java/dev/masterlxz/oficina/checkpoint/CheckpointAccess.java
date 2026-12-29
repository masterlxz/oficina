package dev.masterlxz.oficina.checkpoint;

/**
 * Access rule for checkpoints: singleplayer keeps the old rule (player alone);
 * dedicated servers require cheats/op permission (command level gamemaster or higher).
 */
public final class CheckpointAccess {
	private CheckpointAccess() {
	}

	public static boolean allowed(boolean hasPlayer, boolean dedicatedServer, int playerCount, boolean hasCheats) {
		if (!hasPlayer) {
			return false;
		}
		if (dedicatedServer) {
			return hasCheats;
		}
		return playerCount == 1;
	}
}
