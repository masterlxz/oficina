package dev.masterlxz.oficina.checkpoint;

import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CheckpointCommandTest {
	@Test
	void dedicatedCommandTreeHasRestoreAndBothHaveSaveListHelp() {
		LiteralCommandNode<CommandSourceStack> dedicated = CheckpointCommand.buildCommandTree(true).build();

		assertNotNull(dedicated.getChild("save"));
		assertNotNull(dedicated.getChild("list"));
		assertNotNull(dedicated.getChild("help"));
		assertNotNull(dedicated.getChild("restore"));

		LiteralCommandNode<CommandSourceStack> integrated = CheckpointCommand.buildCommandTree(false).build();

		assertNotNull(integrated.getChild("save"));
		assertNotNull(integrated.getChild("list"));
		assertNotNull(integrated.getChild("help"));
		assertNull(integrated.getChild("restore"));
	}
}
