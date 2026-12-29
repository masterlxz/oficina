package dev.masterlxz.oficina.checkpoint;

/** Failure while running a command with the system git. */
public final class GitException extends RuntimeException {
	public GitException(String message) {
		super(message);
	}

	public GitException(String message, Throwable cause) {
		super(message, cause);
	}
}
