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
		assertNotNull(dedicated.getChild("save").getChild("name"));
		assertNotNull(dedicated.getChild("save").getChild("name").getCommand());
		assertNotNull(dedicated.getChild("list"));
		assertNotNull(dedicated.getChild("list").getCommand());
		assertNotNull(dedicated.getChild("help"));
		assertNotNull(dedicated.getChild("help").getCommand());
		assertNotNull(dedicated.getChild("restore"));
		assertNotNull(dedicated.getChild("restore").getChild("name"));
		assertNotNull(dedicated.getChild("restore").getChild("name").getCommand());

		LiteralCommandNode<CommandSourceStack> integrated = CheckpointCommand.buildCommandTree(false).build();

		assertNotNull(integrated.getChild("save"));
		assertNotNull(integrated.getChild("save").getChild("name"));
		assertNotNull(integrated.getChild("save").getChild("name").getCommand());
		assertNotNull(integrated.getChild("list"));
		assertNotNull(integrated.getChild("list").getCommand());
		assertNotNull(integrated.getChild("help"));
		assertNotNull(integrated.getChild("help").getCommand());
		assertNull(integrated.getChild("restore"));
	}
}
