package dev.masterlxz.oficina.checkpoint;

/** Pure tick countdown for a pending screenshot capture. */
public final class ScreenshotCaptureState {
	public static final int TIMEOUT_TICKS = 101;
	private int ticks;
	private boolean pending;

	public void begin() {
		pending = true;
		ticks = 0;
	}

	public void clear() {
		pending = false;
		ticks = 0;
	}

	public boolean pending() {
		return pending;
	}

	/** Advances one client tick; returns true exactly when the capture times out. */
	public boolean tick() {
		if (!pending) {
			return false;
		}
		ticks++;
		if (ticks >= TIMEOUT_TICKS) {
			pending = false;
			return true;
		}
		return false;
	}
}
