package dev.masterlxz.oficina.versoes;

/** Falha ao rodar um comando do git do sistema. */
public final class GitException extends RuntimeException {
	public GitException(String message) {
		super(message);
	}

	public GitException(String message, Throwable cause) {
		super(message, cause);
	}
}
