package dev.masterlxz.oficina.versoes;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Comando /versoes: salvar <nome> e lista, só no mundo singleplayer. */
public final class VersoesCommand {
	private VersoesCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> {
			if (!selection.includeIntegrated) {
				return;
			}
			dispatcher.register(Commands.literal("versoes")
					.executes(VersoesCommand::help)
					.then(Commands.literal("ajuda")
							.executes(VersoesCommand::help))
					.then(Commands.literal("salvar")
							.then(Commands.argument("nome", StringArgumentType.greedyString())
									.executes(VersoesCommand::save)))
					.then(Commands.literal("lista")
							.executes(VersoesCommand::list)));
		});
	}

	private static boolean checkAccess(CommandSourceStack source) {
		boolean allowed = CommandAccess.allowed(
				source.getPlayer() != null,
				source.getServer().isDedicatedServer(),
				source.getServer().getPlayerList().getPlayers().size());
		if (!allowed) {
			source.sendFailure(Component.literal(
					"O comando /versoes só funciona no singleplayer, sem outros jogadores no mundo."));
		}
		return allowed;
	}

	private static int help(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		if (!checkAccess(source)) {
			return 0;
		}
		source.sendSuccess(() -> Component.literal(
				"Versões do mundo: /versoes salvar <nome> guarda uma versão; /versoes lista mostra as versões. Para voltar a uma versão, saia do mundo e use Versões na tela inicial."), false);
		return Command.SINGLE_SUCCESS;
	}

	private static int save(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		if (!checkAccess(source)) {
			return 0;
		}
		String rawName = StringArgumentType.getString(context, "nome");
		Path worldDir = source.getServer().getWorldPath(LevelResource.ROOT);
		try {
			String name = SnapshotStore.validateName(rawName);
			source.getServer().saveEverything(false, true, true);
			Optional<String> hash = new SnapshotStore(worldDir).saveSnapshot(name);
			if (hash.isPresent()) {
				source.sendSuccess(() -> Component.literal(
						"Versão guardada: " + name + " (" + shortHash(hash.get()) + ")"), false);
			} else {
				source.sendSuccess(() -> Component.literal("Nada mudou desde a última versão."), false);
			}
			return Command.SINGLE_SUCCESS;
		} catch (IllegalArgumentException e) {
			source.sendFailure(Component.literal(e.getMessage()));
			return 0;
		} catch (RuntimeException e) {
			VersoesMod.LOGGER.error("Falha ao guardar versão do mundo", e);
			source.sendFailure(Component.literal("Não foi possível guardar a versão: " + e.getMessage()));
			return 0;
		}
	}

	private static int list(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		if (!checkAccess(source)) {
			return 0;
		}
		Path worldDir = source.getServer().getWorldPath(LevelResource.ROOT);
		try {
			List<Snapshot> snapshots = new SnapshotStore(worldDir).listSnapshots();
			if (snapshots.isEmpty()) {
				source.sendSuccess(() -> Component.literal("Nenhuma versão guardada ainda."), false);
				return Command.SINGLE_SUCCESS;
			}
			source.sendSuccess(() -> Component.literal("Versões guardadas:"), false);
			for (Snapshot snapshot : snapshots) {
				String line = VersionText.shortHash(snapshot.hash()) + " — " + VersionText.date(snapshot.date())
						+ " — " + snapshot.message();
				source.sendSuccess(() -> Component.literal(line), false);
			}
			return Command.SINGLE_SUCCESS;
		} catch (RuntimeException e) {
			VersoesMod.LOGGER.error("Falha ao listar versões do mundo", e);
			source.sendFailure(Component.literal("Não foi possível listar as versões: " + e.getMessage()));
			return 0;
		}
	}

	private static String shortHash(String hash) {
		return hash.length() <= 7 ? hash : hash.substring(0, 7);
	}
}
