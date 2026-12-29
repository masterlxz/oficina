package dev.masterlxz.oficina.versoes;

/** Regra de acesso ao comando /versoes: singleplayer, jogador presente e sozinho no mundo. */
public final class CommandAccess {
	private CommandAccess() {
	}

	public static boolean allowed(boolean hasPlayer, boolean dedicatedServer, int playerCount) {
		return hasPlayer && !dedicatedServer && playerCount == 1;
	}
}
