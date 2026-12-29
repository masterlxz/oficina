package dev.masterlxz.oficina.checkpoint;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Optional;
import java.util.regex.Pattern;

/** Pending restore saved outside the world so the next server start reads the restored files. */
public record PendingRestore(String hash) {
	private static final String HEADER = "version=1";
	private static final String HASH_PREFIX = "hash=";
	private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{40}");
	private static final String FILE_NAME = "pending-restore.txt";
	private static final String TEMP_SUFFIX = ".tmp";
	private static final int MAX_FILE_BYTES = 256;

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
		if (isUnsafeExisting(file)) {
			throw new IllegalArgumentException("The pending restore file is not a normal file.");
		}
		Path temp = file.resolveSibling(file.getFileName() + TEMP_SUFFIX);
		if (isUnsafeExisting(temp)) {
			throw new IllegalArgumentException("The pending restore temp file is not a normal file.");
		}
		String content = HEADER + "\n" + HASH_PREFIX + pending.hash() + "\n";
		try {
			Files.writeString(temp, content, StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE,
					LinkOption.NOFOLLOW_LINKS);
			try {
				Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			try {
				Files.deleteIfExists(temp);
			} catch (IOException ignored) {
				// keep the original write/move failure
			}
		}
	}

	private static boolean isUnsafeExisting(Path path) {
		if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		return Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
	}

	public static Optional<PendingRestore> read(Path file) throws IOException {
		BasicFileAttributes attributes;
		try {
			attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		} catch (NoSuchFileException e) {
			return Optional.empty();
		}
		if (attributes.isSymbolicLink() || !attributes.isRegularFile()) {
			throw new IllegalArgumentException("The pending restore file is not a normal file.");
		}
		byte[] bytes;
		try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
			bytes = in.readNBytes(MAX_FILE_BYTES + 1);
			if (bytes.length > MAX_FILE_BYTES || in.read() != -1) {
				throw new IllegalArgumentException("The pending restore file is too big.");
			}
		}
		String content = new String(bytes, StandardCharsets.UTF_8);
		String[] lines = content.split("\n", -1);
		if (lines.length != 3 || !lines[2].isEmpty() || !HEADER.equals(lines[0]) || !lines[1].startsWith(HASH_PREFIX)) {
			throw new IllegalArgumentException("Invalid pending restore file.");
		}
		return Optional.of(new PendingRestore(lines[1].substring(HASH_PREFIX.length())));
	}

	public static void delete(Path file) throws IOException {
		BasicFileAttributes attributes;
		try {
			attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		} catch (NoSuchFileException e) {
			return;
		}
		if (attributes.isSymbolicLink() || !attributes.isRegularFile()) {
			throw new IllegalArgumentException("The pending restore file is not a normal file.");
		}
		Files.delete(file);
	}
}
