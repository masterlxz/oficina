package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckpointAccessTest {
	@Test
	void singleplayerKeepsAlonePlayerRule() {
		assertTrue(CheckpointAccess.allowed(true, false, 1, false));
		assertFalse(CheckpointAccess.allowed(false, false, 1, false));
		assertFalse(CheckpointAccess.allowed(true, false, 0, false));
		assertFalse(CheckpointAccess.allowed(true, false, 2, false));
	}

	@Test
	void dedicatedServerRequiresCheatsEvenWithOtherPlayers() {
		assertTrue(CheckpointAccess.allowed(true, true, 1, true));
		assertTrue(CheckpointAccess.allowed(true, true, 5, true));
		assertFalse(CheckpointAccess.allowed(true, true, 1, false));
		assertFalse(CheckpointAccess.allowed(true, true, 5, false));
		assertFalse(CheckpointAccess.allowed(false, true, 1, true));
	}
}
