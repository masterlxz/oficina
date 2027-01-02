package dev.masterlxz.oficina.checkpoint;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Pending checkpoint action saved outside the world so the next server stop applies it.
 * Symlink checks cover only config/ and checkpoint/ below the server directory (not
 * ancestor symlinks, so a server path through a symlink keeps working). File operations
 * are by path, so replacing those directories between the check and the I/O is a known
 * local-window limit.
 */
public record PendingRestore(Action action, String target) {
	public enum Action {
		RESTORE("restore"),
		SWITCH("switch");

		private final String fileValue;

		Action(String fileValue) {
			this.fileValue = fileValue;
		}

		public String fileValue() {
			return fileValue;
		}

		static Action fromFileValue(String value) {
			for (Action action : values()) {
				if (action.fileValue.equals(value)) {
					return action;
				}
			}
			throw new IllegalArgumentException("Invalid pending action file.");
		}
	}

	private static final String HEADER_V1 = "version=1";
	private static final String HEADER_V2 = "version=2";
	private static final String HASH_PREFIX = "hash=";
	private static final String ACTION_PREFIX = "action=";
	private static final String TIMELINE_PREFIX = "timeline=";
	private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{40}(?:[0-9a-f]{24})?");
	private static final String FILE_NAME = "pending-restore.txt";
	private static final String TEMP_SUFFIX = ".tmp";
	private static final int MAX_FILE_BYTES = 256;
	// Total create attempts, including the initial one.
	private static final int MAX_DIRECTORY_CREATE_ATTEMPTS = 3;
	// Package-private seam for tests (the JUnit suite runs sequentially); production uses Files::move.
	static MoveOperation writeMove = Files::move;
	// Package-private seam for tests (the JUnit suite runs sequentially); production uses Files::createDirectory.
	static DirectoryCreator createDirectory = Files::createDirectory;

	public PendingRestore {
		if (action == null) {
			throw new IllegalArgumentException("Invalid pending action.");
		}
		if (action == Action.RESTORE) {
			if (target == null || !HASH_PATTERN.matcher(target).matches()) {
				throw new IllegalArgumentException("Invalid checkpoint hash for pending restore.");
			}
		} else if (!CheckpointStore.isValidTimelineId(target)) {
			throw new IllegalArgumentException("Invalid timeline id for pending switch.");
		}
	}

	public static PendingRestore restore(String hash) {
		return new PendingRestore(Action.RESTORE, hash);
	}

	public static PendingRestore switchTimeline(String timelineId) {
		return new PendingRestore(Action.SWITCH, timelineId);
	}

	public static Path path(Path serverDirectory) {
		return serverDirectory.resolve("config").resolve("checkpoint").resolve(FILE_NAME);
	}

	public static void write(Path file, String hash) throws IOException {
		write(file, restore(hash));
	}

	public static void write(Path file, PendingRestore pending) throws IOException {
		if (pending == null) {
			throw new IllegalArgumentException("Missing pending action.");
		}
		Path target = file.toAbsolutePath().normalize();
		Path parent = target.getParent();
		if (parent != null) {
			ensureParentDirectory(parent);
		}
		if (isUnsafeExisting(target)) {
			throw new IllegalArgumentException("The pending action file is not a normal file.");
		}
		Path temp = target.resolveSibling(target.getFileName() + TEMP_SUFFIX);
		if (isUnsafeExisting(temp)) {
			throw new IllegalArgumentException("The pending action temp file is not a normal file.");
		}
		String content = serialize(pending);
		try {
			Files.writeString(temp, content, StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE,
					LinkOption.NOFOLLOW_LINKS);
			moveIntoPlace(temp, target, writeMove);
		} finally {
			try {
				Files.deleteIfExists(temp);
			} catch (IOException ignored) {
				// keep the original write/move failure
			}
		}
	}

	static void moveIntoPlace(Path temp, Path target, MoveOperation mover) throws IOException {
		try {
			mover.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (AtomicMoveNotSupportedException e) {
			mover.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	@FunctionalInterface
	interface MoveOperation {
		void move(Path source, Path target, CopyOption... options) throws IOException;
	}

	@FunctionalInterface
	interface DirectoryCreator {
		void create(Path directory) throws IOException;
	}

	private static String serialize(PendingRestore pending) {
		if (pending.action() == Action.RESTORE) {
			return HEADER_V2 + "\n" + ACTION_PREFIX + Action.RESTORE.fileValue() + "\n"
					+ HASH_PREFIX + pending.target() + "\n";
		}
		return HEADER_V2 + "\n" + ACTION_PREFIX + Action.SWITCH.fileValue() + "\n"
				+ TIMELINE_PREFIX + pending.target() + "\n";
	}

	private static void ensureParentDirectory(Path parent) throws IOException {
		Path configDir = parent.getParent();
		if (configDir == null) {
			ensureDirectory(parent);
			return;
		}
		if (Files.exists(configDir, LinkOption.NOFOLLOW_LINKS)) {
			if (isUnsafeDirectory(configDir)) {
				throw new IllegalArgumentException("The pending action folder is not a normal directory.");
			}
		} else {
			Path serverDir = configDir.getParent();
			if (serverDir != null && !Files.exists(serverDir)) {
				Files.createDirectories(serverDir);
			}
			ensureDirectory(configDir);
		}
		ensureDirectory(parent);
	}

	private static void ensureDirectory(Path directory) throws IOException {
		for (int attempt = 0; attempt < MAX_DIRECTORY_CREATE_ATTEMPTS; attempt++) {
			if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
				if (isUnsafeDirectory(directory)) {
					throw new IllegalArgumentException("The pending action folder is not a normal directory.");
				}
				return;
			}
			try {
				createDirectory.create(directory);
				return;
			} catch (FileAlreadyExistsException e) {
				if (isUnsafeDirectory(directory)) {
					throw new IllegalArgumentException("The pending action folder is not a normal directory.");
				}
			}
		}
		if (isUnsafeDirectory(directory)) {
			throw new IllegalArgumentException("The pending action folder is not a normal directory.");
		}
	}

	private static void checkExistingParentDirectories(Path target) {
		Path checkpointDir = target.getParent();
		if (checkpointDir == null) {
			return;
		}
		Path configDir = checkpointDir.getParent();
		if (configDir != null && Files.exists(configDir, LinkOption.NOFOLLOW_LINKS)
				&& isUnsafeDirectory(configDir)) {
			throw new IllegalArgumentException("The pending action folder is not a normal directory.");
		}
		if (Files.exists(checkpointDir, LinkOption.NOFOLLOW_LINKS) && isUnsafeDirectory(checkpointDir)) {
			throw new IllegalArgumentException("The pending action folder is not a normal directory.");
		}
	}

	private static boolean isUnsafeDirectory(Path path) {
		return Files.isSymbolicLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
	}

	private static boolean isUnsafeExisting(Path path) {
		if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		return Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
	}

	public static Optional<PendingRestore> read(Path file) throws IOException {
		Path target = file.toAbsolutePath().normalize();
		checkExistingParentDirectories(target);
		BasicFileAttributes attributes;
		try {
			attributes = Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		} catch (NoSuchFileException e) {
			return Optional.empty();
		}
		if (attributes.isSymbolicLink() || !attributes.isRegularFile()) {
			throw new IllegalArgumentException("The pending action file is not a normal file.");
		}
		byte[] bytes;
		try (InputStream in = Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS)) {
			bytes = in.readNBytes(MAX_FILE_BYTES + 1);
			if (bytes.length > MAX_FILE_BYTES || in.read() != -1) {
				throw new IllegalArgumentException("The pending action file is too big.");
			}
		}
		String content = new String(bytes, StandardCharsets.UTF_8);
		String[] lines = content.split("\n", -1);
		if (lines.length == 3 && lines[2].isEmpty() && HEADER_V1.equals(lines[0])
				&& lines[1].startsWith(HASH_PREFIX)) {
			return Optional.of(restore(lines[1].substring(HASH_PREFIX.length())));
		}
		if (lines.length == 4 && lines[3].isEmpty() && HEADER_V2.equals(lines[0])
				&& lines[1].startsWith(ACTION_PREFIX)) {
			Action action = Action.fromFileValue(lines[1].substring(ACTION_PREFIX.length()));
			if (action == Action.RESTORE) {
				if (!lines[2].startsWith(HASH_PREFIX)) {
					throw new IllegalArgumentException("Invalid pending action file.");
				}
				return Optional.of(restore(lines[2].substring(HASH_PREFIX.length())));
			}
			if (!lines[2].startsWith(TIMELINE_PREFIX)) {
				throw new IllegalArgumentException("Invalid pending action file.");
			}
			return Optional.of(switchTimeline(lines[2].substring(TIMELINE_PREFIX.length())));
		}
		throw new IllegalArgumentException("Invalid pending action file.");
	}

	public static void delete(Path file) throws IOException {
		Path target = file.toAbsolutePath().normalize();
		checkExistingParentDirectories(target);
		BasicFileAttributes attributes;
		try {
			attributes = Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		} catch (NoSuchFileException e) {
			return;
		}
		if (attributes.isSymbolicLink() || !attributes.isRegularFile()) {
			throw new IllegalArgumentException("The pending action file is not a normal file.");
		}
		Files.delete(target);
	}
}
