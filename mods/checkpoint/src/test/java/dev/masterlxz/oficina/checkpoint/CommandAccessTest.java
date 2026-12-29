package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandAccessTest {
	@Test
	void allowsOnlyPresentPlayerAloneInNonDedicatedSingleplayer() {
		assertTrue(CommandAccess.allowed(true, false, 1));
		assertFalse(CommandAccess.allowed(false, false, 1));
		assertFalse(CommandAccess.allowed(true, true, 1));
		assertFalse(CommandAccess.allowed(true, false, 0));
		assertFalse(CommandAccess.allowed(true, false, 2));
	}
}
