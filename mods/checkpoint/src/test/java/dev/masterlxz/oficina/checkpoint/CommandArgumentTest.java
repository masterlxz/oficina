package dev.masterlxz.oficina.checkpoint;

import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringArgument;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class CommandArgumentTest {
	@Test
	void greedyStringIsAcceptedByCommandsArgumentValidation() {
		assertNotNull(SerializableArgument.castOrThrow(StringArgument.greedyString()));
	}
}
