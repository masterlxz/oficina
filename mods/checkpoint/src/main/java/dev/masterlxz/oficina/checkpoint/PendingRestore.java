package dev.masterlxz.oficina.checkpoint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.regex.Pattern;

/** Pending restore saved outside the world so the next server start applies it before loading levels. */
public record PendingRestore(String hash) {
	private static final String HEADER = "version=1";
	private static final String HASH_PREFIX = "hash=";
	private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{40}");
	private static final String FILE_NAME = "pending-restore.txt";

	public PendingRestore {
		if (hash == null || !HASH_PATTERN.matcher(hash).matches()) {
			throw new IllegalArgumentException("Invalid checkpoint hash for pending restore.");
		}
	}

	public static Path path(Path serverDirectory) {
		return serverDirectory.resolve("config").resolve("checkpoint").resolve(FILE_NAME);
	}

	public static void write(Path file, String hash) throws IOException {
		PendingRestore pending = new PendingRestore(hash);
		Path parent = file.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Files.writeString(file, HEADER + "\n" + HASH_PREFIX + pending.hash() + "\n", StandardCharsets.UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE,
				LinkOption.NOFOLLOW_LINKS);
	}

	public static Optional<PendingRestore> read(Path file) throws IOException {
		if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
			return Optional.empty();
		}
		if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("The pending restore file is not a normal file.");
		}
		if (Files.size(file) > 256) {
			throw new IllegalArgumentException("The pending restore file is too big.");
		}
		String content = Files.readString(file, StandardCharsets.UTF_8);
		String[] lines = content.split("\n", -1);
		if (lines.length != 3 || !lines[2].isEmpty() || !HEADER.equals(lines[0]) || !lines[1].startsWith(HASH_PREFIX)) {
			throw new IllegalArgumentException("Invalid pending restore file.");
		}
		return Optional.of(new PendingRestore(lines[1].substring(HASH_PREFIX.length())));
	}

	public static void delete(Path file) throws IOException {
		if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("The pending restore file is not a normal file.");
		}
		Files.delete(file);
	}
}
