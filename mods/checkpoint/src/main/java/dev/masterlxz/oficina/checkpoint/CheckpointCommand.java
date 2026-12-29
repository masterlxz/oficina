package dev.masterlxz.oficina.checkpoint;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Command /checkpoint: save <name> and list, singleplayer only. */
public final class CheckpointCommand {
	private CheckpointCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> {
			if (!selection.includeIntegrated) {
				return;
			}
			dispatcher.register(Commands.literal("checkpoint")
					.executes(CheckpointCommand::help)
					.then(Commands.literal("help")
							.executes(CheckpointCommand::help))
					.then(Commands.literal("save")
							.then(Commands.argument("name", StringArgument.greedyString())
									.executes(CheckpointCommand::save)))
					.then(Commands.literal("list")
							.executes(CheckpointCommand::list)));
		});
	}

	private static boolean checkAccess(CommandSourceStack source) {
		boolean allowed = CommandAccess.allowed(
				source.getPlayer() != null,
				source.getServer().isDedicatedServer(),
				source.getServer().getPlayerList().getPlayers().size());
		if (!allowed) {
			source.sendFailure(Component.literal(
					"The /checkpoint command only works in singleplayer, with no other players in the world."));
		}
		return allowed;
	}

	private static int help(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		if (!checkAccess(source)) {
			return 0;
		}
		source.sendSuccess(() -> Component.literal(
				"World checkpoints: /checkpoint save <name> saves a checkpoint; /checkpoint list shows checkpoints. To go back to a checkpoint, leave the world and use Checkpoints on the title screen."), false);
		return Command.SINGLE_SUCCESS;
	}

	private static int save(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		if (!checkAccess(source)) {
			return 0;
		}
		String rawName = context.getArgument("name", String.class);
		Path worldDir = source.getServer().getWorldPath(LevelResource.ROOT);
		try {
			String name = CheckpointStore.validateName(rawName);
			source.getServer().saveEverything(false, true, true);
			Optional<String> hash = new CheckpointStore(worldDir).saveCheckpoint(name);
			if (hash.isPresent()) {
				source.sendSuccess(() -> Component.literal(
						"Checkpoint saved: " + name + " (" + shortHash(hash.get()) + ")"), false);
			} else {
				source.sendSuccess(() -> Component.literal("Nothing changed since the last checkpoint."), false);
			}
			return Command.SINGLE_SUCCESS;
		} catch (IllegalArgumentException e) {
			source.sendFailure(Component.literal(e.getMessage()));
			return 0;
		} catch (RuntimeException e) {
			CheckpointMod.LOGGER.error("Failed to save world checkpoint", e);
			source.sendFailure(Component.literal("Could not save the checkpoint: " + e.getMessage()));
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
			List<Checkpoint> checkpoints = new CheckpointStore(worldDir).listCheckpoints();
			if (checkpoints.isEmpty()) {
				source.sendSuccess(() -> Component.literal("No checkpoints yet."), false);
				return Command.SINGLE_SUCCESS;
			}
			source.sendSuccess(() -> Component.literal("Saved checkpoints:"), false);
			for (Checkpoint checkpoint : checkpoints) {
				String line = CheckpointText.shortHash(checkpoint.hash()) + " — " + CheckpointText.date(checkpoint.date())
						+ " — " + checkpoint.message();
				source.sendSuccess(() -> Component.literal(line), false);
			}
			return Command.SINGLE_SUCCESS;
		} catch (RuntimeException e) {
			CheckpointMod.LOGGER.error("Failed to list world checkpoints", e);
			source.sendFailure(Component.literal("Could not list checkpoints: " + e.getMessage()));
			return 0;
		}
	}

	private static String shortHash(String hash) {
		return hash.length() <= 7 ? hash : hash.substring(0, 7);
	}
}
