package dev.masterlxz.oficina.checkpoint;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Pending restore saved outside the world so the next server start applies it before loading levels. */
public record PendingRestore(String hash) {
	public static Path path(Path serverDirectory) {
		return null;
	}

	public static void write(Path file, String hash) throws IOException {
	}

	public static Optional<PendingRestore> read(Path file) throws IOException {
		return Optional.empty();
	}

	public static void delete(Path file) throws IOException {
	}
}
