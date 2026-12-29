package dev.masterlxz.oficina.checkpoint;

/** Access rule for the /checkpoint command: singleplayer, player present and alone in the world. */
public final class CommandAccess {
	private CommandAccess() {
	}

	public static boolean allowed(boolean hasPlayer, boolean dedicatedServer, int playerCount) {
		return hasPlayer && !dedicatedServer && playerCount == 1;
	}
}
