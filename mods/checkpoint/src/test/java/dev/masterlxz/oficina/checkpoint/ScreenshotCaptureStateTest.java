package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenshotCaptureStateTest {
	@Test
	void timesOutOnTheExactHundredthTick() {
		assertEquals(100, ScreenshotCaptureState.TIMEOUT_TICKS);
		ScreenshotCaptureState state = new ScreenshotCaptureState();
		state.begin();

		for (int i = 1; i < 100; i++) {
			assertFalse(state.tick(), "tick " + i + " should not time out yet");
			assertTrue(state.pending());
		}
		assertTrue(state.tick());
		assertFalse(state.pending());
		assertFalse(state.tick());
	}

	@Test
	void clearAndIdleNeverTimeOut() {
		ScreenshotCaptureState state = new ScreenshotCaptureState();
		assertFalse(state.tick());
		state.begin();
		state.clear();
		assertFalse(state.pending());
		for (int i = 0; i < ScreenshotCaptureState.TIMEOUT_TICKS + 5; i++) {
			assertFalse(state.tick());
		}
	}

	@Test
	void beginRestartsTheCountdown() {
		ScreenshotCaptureState state = new ScreenshotCaptureState();
		state.begin();
		for (int i = 0; i < ScreenshotCaptureState.TIMEOUT_TICKS - 1; i++) {
			assertFalse(state.tick());
		}
		state.begin();
		assertFalse(state.tick());
		assertTrue(state.pending());
	}
}
