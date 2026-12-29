package dev.masterlxz.oficina.checkpoint;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Command /checkpoint: save <name>, list, help; restore <name|hash> on dedicated servers. */
public final class CheckpointCommand {
	private CheckpointCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) ->
				dispatcher.register(buildCommandTree(selection.includeDedicated)));
	}

	static LiteralArgumentBuilder<CommandSourceStack> buildCommandTree(boolean dedicatedServer) {
		LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("checkpoint")
				.executes(CheckpointCommand::help)
				.then(Commands.literal("help")
						.executes(CheckpointCommand::help))
				.then(Commands.literal("save")
						.then(Commands.argument("name", StringArgument.greedyString())
								.executes(CheckpointCommand::save)))
				.then(Commands.literal("list")
						.executes(CheckpointCommand::list));
		if (dedicatedServer) {
			root = root.then(Commands.literal("restore")
					.then(Commands.argument("name", StringArgument.greedyString())
							.executes(CheckpointCommand::restore)));
		}
		return root;
	}

	private static boolean checkAccess(CommandSourceStack source) {
		boolean hasPlayer = source.getPlayer() != null;
		boolean dedicated = source.getServer().isDedicatedServer();
		boolean hasCheats = source.getPlayer() != null
				&& source.getPlayer().permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
		boolean allowed = CheckpointAccess.allowed(
				hasPlayer,
				dedicated,
				source.getServer().getPlayerList().getPlayers().size(),
				hasCheats);
		if (!allowed) {
			String message = dedicated
					? "You need cheats to use Checkpoints."
					: "The /checkpoint command only works in singleplayer, with no other players in the world.";
			source.sendFailure(Component.literal(message));
		}
		return allowed;
	}

	private static int help(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		if (!checkAccess(source)) {
			return 0;
		}
		String message = source.getServer().isDedicatedServer()
				? "Server checkpoints: /checkpoint save <name> saves a checkpoint; /checkpoint list shows checkpoints; /checkpoint restore <name|hash> schedules a restore. Restart the server to apply it."
				: "World checkpoints: /checkpoint save <name> saves a checkpoint; /checkpoint list shows checkpoints. To go back to a checkpoint, leave the world and use Checkpoints on the title screen.";
		source.sendSuccess(() -> Component.literal(message), false);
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
						"Checkpoint saved: " + name + " (" + CheckpointText.shortHash(hash.get()) + ")"), false);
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

	private static int restore(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		if (!checkAccess(source)) {
			return 0;
		}
		if (!source.getServer().isDedicatedServer()) {
			source.sendFailure(Component.literal("The /checkpoint restore command only works on a dedicated server."));
			return 0;
		}
		String rawQuery = context.getArgument("name", String.class);
		Path worldDir = source.getServer().getWorldPath(LevelResource.ROOT);
		try {
			Checkpoint target = new CheckpointStore(worldDir).resolveCheckpoint(rawQuery);
			Path pendingFile = PendingRestore.path(source.getServer().getServerDirectory());
			PendingRestore.write(pendingFile, target.hash());
			source.sendSuccess(() -> Component.literal("Restore scheduled. Restart the server to apply it."), false);
			return Command.SINGLE_SUCCESS;
		} catch (IllegalArgumentException e) {
			source.sendFailure(Component.literal(e.getMessage()));
			return 0;
		} catch (IOException e) {
			CheckpointMod.LOGGER.error("Failed to schedule checkpoint restore", e);
			source.sendFailure(Component.literal("Could not schedule the restore: " + e.getMessage()));
			return 0;
		} catch (RuntimeException e) {
			CheckpointMod.LOGGER.error("Failed to schedule checkpoint restore", e);
			source.sendFailure(Component.literal("Could not schedule the restore: " + e.getMessage()));
			return 0;
		}
	}
}
