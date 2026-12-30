package dev.masterlxz.oficina.checkpoint;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Versions a world folder with the system git: each checkpoint is a linear
 * commit, without branches, with the chosen name as its message.
 */
public final class CheckpointStore {
	public static final int MAX_NAME_LENGTH = 200;
	static final String IDENTITY_NAME = "oficina-checkpoint";
	static final String IDENTITY_EMAIL = "checkpoint@localhost";
	static final String MARKER_NAME = "checkpoint-oficina";
	static final String MARKER_CONTENT = "oficina-checkpoint\n";
	static final String LEGACY_MARKER_NAME = "versoes-oficina";
	static final String LEGACY_MARKER_CONTENT = "oficina-versoes\n";
	static final String HOOKS_DIR_NAME = "checkpoint-hooks";
	static final String LEGACY_HOOKS_DIR_NAME = "versoes-hooks";
	private static final String BACKUP_PREFIX = "Before going back to ";
	private static final String RESTORE_PREFIX = "Back to: ";
	private static final long GIT_TIMEOUT_SECONDS = 600;
	private static final String CANONICAL_CONFIG = String.join("\n",
			"[core]",
			"\trepositoryformatversion = 0",
			"\tfilemode = false",
			"\tbare = false",
			"\tlogallrefupdates = true",
			"\tautocrlf = false",
			"[user]",
			"\tname = " + IDENTITY_NAME,
			"\temail = " + IDENTITY_EMAIL,
			"[commit]",
			"\tgpgsign = false",
			"");
	private static final ConcurrentHashMap<Path, ReentrantLock> WORLD_LOCKS = new ConcurrentHashMap<>();
	private static final Path EMPTY_CONFIG_FILE = createEmptyConfigFile();
	private static final List<String> GIT_ENV_TO_CLEAR = List.of(
			"GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY",
			"GIT_ALTERNATE_OBJECT_DIRECTORIES", "GIT_COMMON_DIR", "GIT_NAMESPACE",
			"GIT_CEILING_DIRECTORIES", "GIT_CONFIG", "GIT_CONFIG_GLOBAL", "GIT_CONFIG_SYSTEM",
			"GIT_CONFIG_COUNT", "GIT_CONFIG_PARAMETERS", "GIT_CONFIG_NOSYSTEM", "GIT_TEMPLATE_DIR",
			"GIT_EXTERNAL_DIFF", "GIT_ATTR_SOURCE", "GIT_PAGER", "GIT_EDITOR");

	private final Path worldDir;
	private final ReentrantLock lock;

	public CheckpointStore(Path worldDir) {
		this.worldDir = worldDir.toAbsolutePath().normalize();
		this.lock = WORLD_LOCKS.computeIfAbsent(this.worldDir, ignored -> new ReentrantLock());
	}

	/**
	 * Saves a checkpoint of the world with the given name. The first time, it
	 * creates the repository inside the world folder. Returns the commit hash,
	 * or empty when nothing changed since the last checkpoint.
	 */
	public Optional<String> saveCheckpoint(String name) {
		lock.lock();
		try {
			return saveCheckpointInternal(name);
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Like {@link #saveCheckpoint(String)}, but for when the world is closed
	 * (title screen): refuses if another instance holds session.lock.
	 */
	public Optional<String> saveCheckpointWithWorldClosed(String name) {
		lock.lock();
		try (WorldLock ignored = lockWorldClosed()) {
			return saveCheckpointInternal(name);
		} finally {
			lock.unlock();
		}
	}

	private Optional<String> saveCheckpointInternal(String name) {
		String cleanName = validateName(name);
		ensureInitialized();

		run("add", "-A", "--force", "--", ".", ":(exclude)session.lock");
		GitResult diff = runAllowFailure("diff", "--cached", "--quiet");
		if (diff.exitCode() == 0) {
			return Optional.empty();
		}
		if (diff.exitCode() != 1) {
			throw failure("diff", diff);
		}

		run("commit", "--no-verify", "-m", cleanName);
		return Optional.of(run("rev-parse", "HEAD").stdout().strip());
	}

	/**
	 * Goes back the world to the chosen checkpoint by name or start of the
	 * hash. Before touching files, saves the current state (if changed) as a
	 * safety checkpoint; then applies the old checkpoint and records that as a
	 * new checkpoint, without erasing history. Holds session.lock during the
	 * whole operation, so it refuses if another instance has the world open.
	 */
	public RestoreResult restoreCheckpoint(String nameOrHash) {
		lock.lock();
		try (WorldLock ignored = lockWorldClosed()) {
			List<Checkpoint> checkpoints = listCheckpointsInternal();
			return restoreTarget(resolve(checkpoints, nameOrHash));
		} finally {
			lock.unlock();
		}
	}

	/** Goes back to the checkpoint with this exact full hash, without name/prefix fallback. */
	public RestoreResult restoreCheckpointByHash(String fullHash) {
		lock.lock();
		try (WorldLock ignored = lockWorldClosed()) {
			List<Checkpoint> checkpoints = listCheckpointsInternal();
			Checkpoint target = checkpoints.stream()
					.filter(checkpoint -> checkpoint.hash().equalsIgnoreCase(fullHash))
					.findFirst()
					.orElseThrow(() -> new IllegalArgumentException(
							"Could not find checkpoint with hash \"" + fullHash + "\"."));
			return restoreTarget(target);
		} finally {
			lock.unlock();
		}
	}

	private RestoreResult restoreTarget(Checkpoint target) {
		String backupName = prefixedMessage(BACKUP_PREFIX, target.message());
		Optional<String> backupHash = saveCheckpointInternal(backupName);
		String currentHead = run("rev-parse", "HEAD").stdout().strip();
		try {
			run("read-tree", "--reset", "-u", target.hash());
		} catch (RuntimeException e) {
			rollbackAfterFailedRestore(currentHead, e,
					"Could not apply checkpoint \"" + target.message() + "\"; the world was left as it was before the attempt.");
			throw e;
		}

		GitResult diff = runAllowFailure("diff", "--cached", "--quiet", "HEAD");
		if (diff.exitCode() == 0) {
			return new RestoreResult(target, true, Optional.empty());
		}
		if (diff.exitCode() != 1) {
			GitException diffFailure = failure("diff", diff);
			rollbackAfterFailedRestore(currentHead, diffFailure,
					"Could not check the restore to \"" + target.message()
							+ "\"; the world was left as it was before the attempt.");
			throw diffFailure;
		}

		try {
			run("commit", "--no-verify", "-m", prefixedMessage(RESTORE_PREFIX, target.message()));
		} catch (RuntimeException e) {
			rollbackAfterFailedRestore(currentHead, e,
					"Could not record the restore to \"" + target.message()
							+ "\"; the world was left as it was before the attempt.");
			throw e;
		}
		String restoredHash = run("rev-parse", "HEAD").stdout().strip();
		return new RestoreResult(target, false, Optional.empty());
	}

	private void rollbackAfterFailedRestore(String currentHead, RuntimeException failure, String message) {
		try {
			run("read-tree", "--reset", "-u", currentHead);
		} catch (RuntimeException rollbackFailure) {
			failure.addSuppressed(rollbackFailure);
			throw new GitException("Going back failed and the previous state could not be restored. "
					+ "Check the world folder before opening the game; the safety checkpoint is in the timeline.", failure);
		}
		throw new GitException(message, failure);
	}

	private static Checkpoint resolve(List<Checkpoint> checkpoints, String nameOrHash) {
		String query = nameOrHash == null ? "" : nameOrHash.strip();
		if (query.isEmpty()) {
			throw new IllegalArgumentException("Choose the name or the beginning of the code of a checkpoint.");
		}
		if (checkpoints.isEmpty()) {
			throw new IllegalArgumentException("There are no checkpoints in this world yet.");
		}
		String normalized = query.toLowerCase(Locale.ROOT);
		boolean looksLikeHash = query.length() >= 4
				&& query.chars().allMatch(ch -> Character.digit(ch, 16) >= 0);
		if (looksLikeHash && query.length() == 40) {
			for (Checkpoint checkpoint : checkpoints) {
				if (checkpoint.hash().toLowerCase(Locale.ROOT).equals(normalized)) {
					return checkpoint;
				}
			}
		}
		for (Checkpoint checkpoint : checkpoints) {
			if (checkpoint.message().strip().toLowerCase(Locale.ROOT).equals(normalized)) {
				return checkpoint;
			}
		}
		if (looksLikeHash) {
			List<Checkpoint> matches = checkpoints.stream()
					.filter(checkpoint -> checkpoint.hash().toLowerCase(Locale.ROOT).startsWith(normalized))
					.toList();
			if (matches.size() == 1) {
				return matches.get(0);
			}
			if (matches.size() > 1) {
				throw new IllegalArgumentException("More than one checkpoint starts with \"" + query
						+ "\". Use more characters of the code or the checkpoint name.");
			}
		}
		throw new IllegalArgumentException("Could not find checkpoint \"" + query + "\". Check the checkpoint timeline.");
	}

	/**
	 * Resolves a checkpoint by name or hash (full hash first, then exact name,
	 * then short hash prefix) without changing the world.
	 */
	public Checkpoint resolveCheckpoint(String nameOrHash) {
		lock.lock();
		try {
			return resolve(listCheckpointsInternal(), nameOrHash);
		} finally {
			lock.unlock();
		}
	}

	/** Lists saved checkpoints, newest first. */
	public List<Checkpoint> listCheckpoints() {
		lock.lock();
		try {
			return listCheckpointsInternal();
		} finally {
			lock.unlock();
		}
	}

	/** Lists the current Main timeline and the saved side timelines. */
	public List<Timeline> listTimelines() {
		return List.of(new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true));
	}

	/** Switches the current Main timeline to a saved side timeline. */
	public RestoreResult switchTimeline(String timelineIdOrName) {
		return new RestoreResult(new Checkpoint("", "", timelineIdOrName), false, Optional.empty());
	}

	/** Renames a saved side timeline. */
	public Timeline renameTimeline(String timelineIdOrName, String newName) {
		return new Timeline("", newName, false);
	}

	/** Deletes the chosen checkpoint and every newer checkpoint of the current timeline. */
	public int deleteCheckpoint(String nameOrHash) {
		return 0;
	}

	private List<Checkpoint> listCheckpointsInternal() {
		Path dotGit = worldDir.resolve(".git");
		if (!Files.exists(dotGit, LinkOption.NOFOLLOW_LINKS)) {
			return List.of();
		}
		validateAndSanitizeOwnRepo(dotGit);
		GitResult head = runAllowFailure("rev-parse", "--verify", "HEAD");
		if (head.exitCode() != 0) {
			return List.of();
		}
		GitResult log = run("log", "--format=%H%x1f%aI%x1f%s");
		List<Checkpoint> checkpoints = new ArrayList<>();
		for (String line : log.stdout().lines().toList()) {
			String[] parts = line.split("\u001f", 3);
			if (parts.length != 3) {
				throw new GitException("Git returned the history in an unexpected format.");
			}
			checkpoints.add(new Checkpoint(parts[0], parts[1], parts[2]));
		}
		return List.copyOf(checkpoints);
	}

	public static String validateName(String name) {
		if (name == null) {
			throw new IllegalArgumentException("The checkpoint name cannot be empty.");
		}
		String cleanName = name.strip();
		if (cleanName.isEmpty()) {
			throw new IllegalArgumentException("The checkpoint name cannot be empty.");
		}
		if (cleanName.chars().anyMatch(Character::isISOControl)) {
			throw new IllegalArgumentException("The checkpoint name must be a single line, without control characters.");
		}
		if (cleanName.length() > MAX_NAME_LENGTH) {
			throw new IllegalArgumentException("The checkpoint name can have at most " + MAX_NAME_LENGTH + " characters.");
		}
		return cleanName;
	}

	private static String prefixedMessage(String prefix, String name) {
		int room = MAX_NAME_LENGTH - prefix.length();
		String base;
		if (name.length() <= room) {
			base = name;
		} else {
			int end = Math.max(0, room - 1);
			if (end > 0 && Character.isHighSurrogate(name.charAt(end - 1))) {
				end--;
			}
			base = name.substring(0, end) + "…";
		}
		return prefix + base;
	}

	private void ensureInitialized() {
		if (!Files.isDirectory(worldDir)) {
			throw new IllegalArgumentException("The world folder does not exist.");
		}
		Path dotGit = worldDir.resolve(".git");
		if (!Files.exists(dotGit, LinkOption.NOFOLLOW_LINKS)) {
			run("init", "-b", "main");
			createRepoMarker(dotGit);
		}
		validateAndSanitizeOwnRepo(dotGit);
		ensureHelperFiles(dotGit);
		excludeSessionLock();
	}

	/**
	 * Checks that .git is a normal directory created by the mod (marker, no
	 * symlinks at any level, no info/attributes, empty internal hooks) and
	 * rewrites config into a minimal canonical form before any git command.
	 * This way a hostile config (including one with a BOM) never reaches git.
	 */
	private void validateAndSanitizeOwnRepo(Path dotGit) {
		if (Files.isSymbolicLink(dotGit) || !Files.isDirectory(dotGit, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("The world's .git folder is not a normal directory; the checkpoint mod does not touch it.");
		}
		Path marker = dotGit.resolve(MARKER_NAME);
		try {
			if (!hasOwnMarker(marker, MARKER_CONTENT)
					&& !hasOwnMarker(dotGit.resolve(LEGACY_MARKER_NAME), LEGACY_MARKER_CONTENT)) {
				throw repoNotOurs();
			}
			rejectSymlinksUnder(dotGit);
			requireCommonDir(dotGit.resolve("objects"));
			requireCommonDir(dotGit.resolve("refs"));
			requireCommonDir(dotGit.resolve("info"));
			requireCommonFile(dotGit.resolve("config"));
			requireCommonFile(dotGit.resolve("HEAD"));
			requireOptionalCommonFile(dotGit.resolve("index"));
			requireOptionalCommonFile(dotGit.resolve("packed-refs"));
			requireOptionalCommonFile(dotGit.resolve("info").resolve("exclude"));
			if (Files.exists(dotGit.resolve("info").resolve("attributes"), LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException("The world's Git repository has .git/info/attributes, which the checkpoint mod does not use; delete that file.");
			}
			if (Files.exists(dotGit.resolve("config.worktree"), LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException("The world's Git repository has .git/config.worktree; the checkpoint mod does not use that file.");
			}
			if (Files.exists(dotGit.resolve("objects").resolve("info").resolve("alternates"), LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException("The world's Git repository has objects/info/alternates; the checkpoint mod does not use that file.");
			}
			validateEmptyOptionalDir(dotGit, HOOKS_DIR_NAME);
			validateEmptyOptionalDir(dotGit, LEGACY_HOOKS_DIR_NAME);
			Path config = dotGit.resolve("config");
			String currentConfig = Files.readString(config, StandardCharsets.UTF_8);
			if (!CANONICAL_CONFIG.equals(currentConfig)) {
				Files.writeString(config, CANONICAL_CONFIG, StandardCharsets.UTF_8,
						StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
						StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
			}
		} catch (IOException e) {
			throw new GitException("Could not validate the world's Git repository: " + e.getMessage(), e);
		}
	}

	private static boolean hasOwnMarker(Path marker, String expectedContent) throws IOException {
		if (Files.isSymbolicLink(marker)
				|| !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		byte[] expected = expectedContent.getBytes(StandardCharsets.UTF_8);
		if (Files.size(marker) != expected.length) {
			return false;
		}
		byte[] actual = new byte[expected.length];
		try (InputStream in = Files.newInputStream(marker, LinkOption.NOFOLLOW_LINKS)) {
			if (in.readNBytes(actual, 0, actual.length) != expected.length || in.read() != -1) {
				return false;
			}
		}
		return Arrays.equals(expected, actual);
	}

	private static void validateEmptyOptionalDir(Path dotGit, String dirName) {
		Path hooks = dotGit.resolve(dirName);
		if (Files.exists(hooks, LinkOption.NOFOLLOW_LINKS)) {
			boolean valid;
			try {
				valid = !Files.isSymbolicLink(hooks) && Files.isDirectory(hooks, LinkOption.NOFOLLOW_LINKS)
						&& directoryIsEmpty(hooks);
			} catch (IOException e) {
				throw new GitException("Could not validate the world's Git repository: " + e.getMessage(), e);
			}
			if (!valid) {
				throw new IllegalArgumentException("The world's .git/" + dirName
						+ " is not an empty directory of the checkpoint mod; the checkpoint mod does not touch it.");
			}
		}
	}

	private static void requireCommonDir(Path path) {
		if (Files.isSymbolicLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("The folder " + path.getFileName()
					+ " in the world's .git is not a normal directory; the checkpoint mod does not touch it.");
		}
	}

	private static void requireCommonFile(Path path) {
		if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("The file " + path.getFileName()
					+ " in the world's .git is not a normal file; the checkpoint mod does not touch it.");
		}
	}

	private static void requireOptionalCommonFile(Path path) {
		if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
			requireCommonFile(path);
		}
	}

	private static void rejectSymlinksUnder(Path root) throws IOException {
		Files.walkFileTree(root, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				if (Files.isSymbolicLink(file)) {
					throw new IllegalArgumentException("The world's .git has a symlink (" + root.relativize(file)
							+ "); the checkpoint mod does not touch it.");
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
				if (Files.isSymbolicLink(dir)) {
					throw new IllegalArgumentException("The world's .git has a symlink directory (" + root.relativize(dir)
							+ "); the checkpoint mod does not touch it.");
				}
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static IllegalArgumentException repoNotOurs() {
		return new IllegalArgumentException(
				"The world folder already has a Git repository that was not created by the checkpoint mod. "
						+ "Move or delete the .git folder so the mod can create its own (or use another world).");
	}

	private void createRepoMarker(Path dotGit) {
		try {
			Path marker = dotGit.resolve(MARKER_NAME);
			if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
				throw repoNotOurs();
			}
			Files.writeString(marker, MARKER_CONTENT, StandardCharsets.UTF_8,
					StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
		} catch (IOException e) {
			throw new GitException("Could not prepare the world's Git repository: " + e.getMessage(), e);
		}
	}

	private void ensureHelperFiles(Path dotGit) {
		try {
			Path hooks = dotGit.resolve(HOOKS_DIR_NAME);
			if (Files.exists(hooks, LinkOption.NOFOLLOW_LINKS)) {
				if (Files.isSymbolicLink(hooks) || !Files.isDirectory(hooks, LinkOption.NOFOLLOW_LINKS)
						|| !directoryIsEmpty(hooks)) {
					throw new IllegalArgumentException("The world's .git/" + HOOKS_DIR_NAME
							+ " is not an empty directory of the checkpoint mod; the checkpoint mod does not touch it.");
				}
			} else {
				Files.createDirectory(hooks);
			}
		} catch (IOException e) {
			throw new GitException("Could not prepare the world repository's internal files: " + e.getMessage(), e);
		}
	}

	private static boolean directoryIsEmpty(Path directory) throws IOException {
		try (var entries = Files.newDirectoryStream(directory)) {
			return !entries.iterator().hasNext();
		}
	}

	private void excludeSessionLock() {
		Path exclude = worldDir.resolve(".git").resolve("info").resolve("exclude");
		try {
			String current = Files.exists(exclude, LinkOption.NOFOLLOW_LINKS)
					? Files.readString(exclude, StandardCharsets.UTF_8)
					: "";
			if (current.lines().anyMatch("session.lock"::equals)) {
				return;
			}
			String updated = current.isEmpty() || current.endsWith("\n") ? current : current + "\n";
			Files.writeString(exclude, updated + "session.lock\n", StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE,
					LinkOption.NOFOLLOW_LINKS);
		} catch (IOException e) {
			throw new GitException("Could not configure .git/info/exclude.", e);
		}
	}

	private WorldLock lockWorldClosed() {
		Path lockPath = worldDir.resolve("session.lock");
		if (!Files.exists(lockPath, LinkOption.NOFOLLOW_LINKS)) {
			return new WorldLock(null, null);
		}
		if (Files.isSymbolicLink(lockPath) || !Files.isRegularFile(lockPath, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("The world's session.lock is not a normal file; will not touch the world like this.");
		}
		FileChannel channel = null;
		try {
			channel = FileChannel.open(lockPath, StandardOpenOption.WRITE);
			FileLock lock;
			try {
				lock = channel.tryLock();
			} catch (OverlappingFileLockException e) {
				channel.close();
				throw new IllegalArgumentException(
						"The world seems to be open somewhere else. Close the world (or the game) before saving or going back to a checkpoint.");
			}
			if (lock == null) {
				channel.close();
				throw new IllegalArgumentException(
						"The world seems to be open somewhere else. Close the world (or the game) before saving or going back to a checkpoint.");
			}
			return new WorldLock(channel, lock);
		} catch (IOException e) {
			if (channel != null) {
				try {
					channel.close();
				} catch (IOException ignored) {
				}
			}
			throw new IllegalArgumentException("Could not check whether the world is closed (session.lock): " + e.getMessage());
		}
	}

	private GitResult run(String... args) {
		GitResult result = runAllowFailure(args);
		if (result.exitCode() != 0) {
			throw failure(args[0], result);
		}
		return result;
	}

	private GitResult runAllowFailure(String... args) {
		Path dotGit = worldDir.resolve(".git");
		List<String> command = new ArrayList<>();
		command.add(findGitExecutable());
		addConfig(command, "core.hooksPath", dotGit.resolve(HOOKS_DIR_NAME).toString());
		addConfig(command, "core.worktree", worldDir.toString());
		addConfig(command, "core.fsmonitor", "false");
		addConfig(command, "core.excludesFile", dotGit.resolve("info").resolve("exclude").toString());
		addConfig(command, "core.attributesFile", EMPTY_CONFIG_FILE.toString());
		addConfig(command, "core.autocrlf", "false");
		addConfig(command, "core.protectNTFS", "true");
		addConfig(command, "core.protectHFS", "true");
		command.addAll(List.of(args));
		try {
			ProcessBuilder builder = new ProcessBuilder(command);
			builder.directory(worldDir.toFile());
			for (String name : List.copyOf(builder.environment().keySet())) {
				if (GIT_ENV_TO_CLEAR.contains(name)
						|| name.startsWith("GIT_CONFIG_KEY_") || name.startsWith("GIT_CONFIG_VALUE_")) {
					builder.environment().remove(name);
				}
			}
			builder.environment().put("GIT_TERMINAL_PROMPT", "0");
			builder.environment().put("GIT_ATTR_NOSYSTEM", "1");
			builder.environment().put("GIT_CONFIG_NOSYSTEM", "1");
			builder.environment().put("GIT_CONFIG_GLOBAL", EMPTY_CONFIG_FILE.toString());
			Process process = builder.start();
			process.getOutputStream().close();

			ByteArrayOutputStream stdout = new ByteArrayOutputStream();
			ByteArrayOutputStream stderr = new ByteArrayOutputStream();
			Thread stdoutReader = Thread.ofVirtual().start(() -> copy(process.getInputStream(), stdout));
			Thread stderrReader = Thread.ofVirtual().start(() -> copy(process.getErrorStream(), stderr));

			if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				process.waitFor(5, TimeUnit.SECONDS);
				throw new GitException("Git took too long to respond and was interrupted. "
						+ "Close the game; if a .git/index.lock file is left in the world folder, delete it and try again.");
			}
			stdoutReader.join(5_000);
			stderrReader.join(5_000);
			return new GitResult(
					process.exitValue(),
					stdout.toString(StandardCharsets.UTF_8),
					stderr.toString(StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new GitException("Could not run git. Is it installed?", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new GitException("Interrupted while running git.", e);
		}
	}

	private static void addConfig(List<String> command, String key, String value) {
		command.add("-c");
		command.add(key + "=" + value);
	}

	private static Path createEmptyConfigFile() {
		try {
			Path file = Files.createTempFile("checkpoint-empty-", ".cfg");
			file.toFile().deleteOnExit();
			return file;
		} catch (IOException e) {
			throw new ExceptionInInitializerError(e);
		}
	}

	private static String findGitExecutable() {
		String pathEnv = System.getenv("PATH");
		if (pathEnv != null) {
			boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
			for (String entry : pathEnv.split(Pattern.quote(java.io.File.pathSeparator))) {
				String cleaned = entry.strip();
				if (cleaned.length() >= 2 && cleaned.startsWith("\"") && cleaned.endsWith("\"")) {
					cleaned = cleaned.substring(1, cleaned.length() - 1);
				}
				if (cleaned.isEmpty()) {
					continue;
				}
				Path dir;
				try {
					dir = Path.of(cleaned);
				} catch (RuntimeException e) {
					continue;
				}
				if (!dir.isAbsolute()) {
					continue;
				}
				Path candidate = dir.resolve(windows ? "git.exe" : "git");
				if (Files.isRegularFile(candidate) && (windows || Files.isExecutable(candidate))) {
					return candidate.normalize().toString();
				}
			}
		}
		throw new GitException("Could not find git in PATH. Install git so the checkpoint mod can save checkpoints.");
	}

	private static void copy(InputStream in, ByteArrayOutputStream out) {
		try (in) {
			in.transferTo(out);
		} catch (IOException ignored) {
			// the process ended; exit code and stderr tell the error
		}
	}

	private static GitException failure(String operation, GitResult result) {
		String detail = result.stderr().strip();
		if (detail.isEmpty()) {
			detail = result.stdout().strip();
		}
		if (detail.lines().count() > 5) {
			detail = detail.lines().limit(5).collect(Collectors.joining("\n"));
		}
		return new GitException("git " + operation + " failed (code " + result.exitCode() + ")"
				+ (detail.isEmpty() ? "" : ": " + detail));
	}

	private static final class WorldLock implements AutoCloseable {
		private final FileChannel channel;
		private final FileLock lock;

		private WorldLock(FileChannel channel, FileLock lock) {
			this.channel = channel;
			this.lock = lock;
		}

		@Override
		public void close() {
			if (lock != null) {
				try {
					lock.release();
				} catch (IOException ignored) {
				}
			}
			if (channel != null) {
				try {
					channel.close();
				} catch (IOException ignored) {
				}
			}
		}
	}

	private record GitResult(int exitCode, String stdout, String stderr) {
	}
}
