package dev.masterlxz.oficina.checkpoint;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Versions a world folder with the system git: each checkpoint is a commit
 * with the chosen name as its message; an edited display name lives in
 * .git/checkpoint-meta/names keyed by the full commit hash and does not
 * rewrite history. Main is always the current timeline; alternative futures
 * live in side timelines under refs/checkpoint/timelines.
 */
public final class CheckpointStore {
	public static final int MAX_NAME_LENGTH = 200;
	public static final int MAX_SCREENSHOT_BYTES = 32 * 1024 * 1024;
	public static final int MAX_SCREENSHOT_DIMENSION = 16384;
	public static final long MAX_SCREENSHOT_PIXELS = 16_777_216L;
	static final String IDENTITY_NAME = "oficina-checkpoint";
	static final String IDENTITY_EMAIL = "checkpoint@localhost";
	static final String MARKER_NAME = "checkpoint-oficina";
	static final String MARKER_CONTENT = "oficina-checkpoint\n";
	static final String LEGACY_MARKER_NAME = "versoes-oficina";
	static final String LEGACY_MARKER_CONTENT = "oficina-versoes\n";
	static final String HOOKS_DIR_NAME = "checkpoint-hooks";
	static final String LEGACY_HOOKS_DIR_NAME = "versoes-hooks";
	static final String TIMELINE_REF_PREFIX = "refs/checkpoint/timelines/";
	private static final String MAIN_REF = "refs/heads/main";
	private static final String MAIN_HEAD = "ref: refs/heads/main\n";
	private static final String META_DIR_NAME = "checkpoint-meta";
	private static final String TIMELINE_META_FILE = "timelines";
	private static final String NAME_META_FILE = "names";
	private static final String SCREENSHOTS_DIR_NAME = "screenshots";
	private static final String CHECKPOINT_INDEX_FILE = "index";
	private static final Pattern COMMIT_HASH_PATTERN = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");
	private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
	private static final int MAX_TIMELINE_META_BYTES = 1_048_576;
	private static final int MAX_NAME_META_BYTES = 1_048_576;
	private static final Pattern TIMELINE_ID_PATTERN = Pattern.compile("t[1-9][0-9]{0,8}");
	private static final long GIT_TIMEOUT_SECONDS = 600;
	// [maintenance] auto=false stops `git commit` from spawning `maintenance run --auto --detach`;
	// the store runs `git gc --auto` explicitly under its lock. [gc] autoDetach=false keeps that
	// explicit gc in the foreground on every git version (the command passes no `--no-detach`;
	// that option only exists since 2.47).
	private static final String CANONICAL_CONFIG = canonicalConfig(false);
	private static final String CANONICAL_CONFIG_SHA256 = canonicalConfig(true);
	private static final int MAX_CONFIG_BYTES = 65_536;
	private static final int MAX_REF_BYTES = 256;
	private static final int MAX_PACKED_REFS_BYTES = 65_536;
	private static final int MAX_SCAN_ENTRIES = 4096;
	private static final int MAX_OBJECT_ROOT_ENTRIES = 512;

	private static String canonicalConfig(boolean sha256) {
		List<String> lines = new ArrayList<>();
		if (sha256) {
			lines.add("[extensions]");
			lines.add("\tobjectformat = sha256");
		}
		lines.add("[core]");
		lines.add("\trepositoryformatversion = " + (sha256 ? 1 : 0));
		lines.add("\tfilemode = false");
		lines.add("\tbare = false");
		lines.add("\tlogallrefupdates = true");
		lines.add("\tautocrlf = false");
		lines.add("[user]");
		lines.add("\tname = " + IDENTITY_NAME);
		lines.add("\temail = " + IDENTITY_EMAIL);
		lines.add("[commit]");
		lines.add("\tgpgsign = false");
		lines.add("[maintenance]");
		lines.add("\tauto = false");
		lines.add("[gc]");
		lines.add("\tautoDetach = false");
		lines.add("");
		return String.join("\n", lines);
	}
	private static final Logger LOGGER = LoggerFactory.getLogger(CheckpointStore.class);
	private static final ConcurrentHashMap<Path, ReentrantLock> WORLD_LOCKS = new ConcurrentHashMap<>();
	private static final Path EMPTY_CONFIG_FILE = createEmptyConfigFile();
	// Package-private seam for tests (the JUnit suite runs sequentially); production uses Files::createDirectory.
	static DirectoryCreator createDirectory = Files::createDirectory;
	private static final List<String> GIT_ENV_TO_CLEAR = List.of(
			"GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY",
			"GIT_ALTERNATE_OBJECT_DIRECTORIES", "GIT_COMMON_DIR", "GIT_NAMESPACE",
			"GIT_CEILING_DIRECTORIES", "GIT_CONFIG", "GIT_CONFIG_GLOBAL", "GIT_CONFIG_SYSTEM",
			"GIT_CONFIG_COUNT", "GIT_CONFIG_PARAMETERS", "GIT_CONFIG_NOSYSTEM", "GIT_TEMPLATE_DIR",
			"GIT_EXTERNAL_DIFF", "GIT_ATTR_SOURCE", "GIT_PAGER", "GIT_EDITOR");

	private final Path worldDir;
	private final ReentrantLock lock;
	private final long gitTimeoutSeconds;

	public CheckpointStore(Path worldDir) {
		this(worldDir, GIT_TIMEOUT_SECONDS);
	}

	CheckpointStore(Path worldDir, long gitTimeoutSeconds) {
		this.worldDir = worldDir.toAbsolutePath().normalize();
		this.lock = WORLD_LOCKS.computeIfAbsent(this.worldDir, ignored -> new ReentrantLock());
		this.gitTimeoutSeconds = gitTimeoutSeconds;
	}

	static boolean isValidTimelineId(String id) {
		return id != null && TIMELINE_ID_PATTERN.matcher(id).matches();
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

	/**
	 * Stores an optional PNG screenshot for a checkpoint, outside the committed
	 * files (under .git/checkpoint-meta/screenshots).
	 */
	public void saveScreenshot(String fullHash, byte[] png) {
		String hash = validateCommitHash(fullHash);
		validatePng(png);
		lock.lock();
		try {
			Path dotGit = requireRepo();
			writeScreenshot(dotGit, hash, png);
		} finally {
			lock.unlock();
		}
	}

	private void writeScreenshot(Path dotGit, String hash, byte[] png) {
		Path dir = screenshotsDir(dotGit, true);
		Path target = dir.resolve(hash + ".png");
		requireNormalOptionalFile(target, "The checkpoint screenshot file");
		Path temp = dir.resolve(hash + ".png.tmp");
		requireNormalOptionalFile(temp, "The checkpoint screenshot temporary file");
		try {
			Files.write(temp, png, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
					StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
			try {
				Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			throw new GitException("Could not save the checkpoint screenshot: " + e.getMessage(), e);
		} finally {
			try {
				Files.deleteIfExists(temp);
			} catch (IOException ignored) {
			}
		}
	}

	/**
	 * Sets the displayed name of an existing checkpoint without rewriting history.
	 */
	public void editCheckpointName(String fullHash, String newName) {
		String hash = validateCommitHash(fullHash, "Invalid checkpoint hash.");
		String cleanName = validateName(newName);
		lock.lock();
		try {
			Path dotGit = requireRepo();
			if (!isReachableCheckpoint(hash)) {
				throw new IllegalArgumentException("Could not find that checkpoint.");
			}
			Map<String, String> names = new LinkedHashMap<>(readNameMetadata(dotGit));
			names.put(hash, cleanName);
			writeNameMetadata(dotGit, names);
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Replaces the screenshot of an existing checkpoint without changing history.
	 */
	public void editCheckpointScreenshot(String fullHash, byte[] png) {
		String hash = validateCommitHash(fullHash, "Invalid checkpoint hash.");
		validatePng(png);
		lock.lock();
		try {
			Path dotGit = requireRepo();
			if (!isReachableCheckpoint(hash)) {
				throw new IllegalArgumentException("Could not find that checkpoint.");
			}
			writeScreenshot(dotGit, hash, png);
		} finally {
			lock.unlock();
		}
	}

	private boolean isReachableCheckpoint(String hash) {
		return reachableCheckpointHashes().contains(hash);
	}

	private Set<String> reachableCheckpointHashes() {
		List<String> tips = new ArrayList<>();
		GitResult main = runAllowFailure("rev-parse", "--verify", MAIN_REF);
		if (main.exitCode() == 0) {
			tips.add(main.stdout().strip());
		}
		for (SideTimeline side : loadSideTimelines()) {
			tips.add(side.hash());
		}
		if (tips.isEmpty()) {
			return Set.of();
		}
		List<String> command = new ArrayList<>();
		command.add("rev-list");
		command.addAll(tips);
		return new HashSet<>(run(command.toArray(new String[0])).stdout().lines().toList());
	}

	/**
	 * Result of reading the screenshots of a page: valid PNGs and per-file errors.
	 */
	public record ScreenshotBatch(Map<String, byte[]> screenshots, Map<String, Throwable> errors) {
	}

	/**
	 * Reads the PNG screenshot of a checkpoint, if one was saved.
	 */
	public Optional<byte[]> readScreenshot(String fullHash) {
		String hash = validateCommitHash(fullHash);
		ScreenshotBatch batch = readScreenshots(List.of(hash));
		Throwable error = batch.errors().get(hash);
		if (error instanceof RuntimeException runtime) {
			throw runtime;
		}
		if (error != null) {
			throw new GitException("Could not read the checkpoint screenshot: " + error.getMessage(), error);
		}
		return Optional.ofNullable(batch.screenshots().get(hash));
	}

	/**
	 * Reads the PNG screenshots of several checkpoints, validating the repository
	 * once for the whole page. Invalid files are reported per hash instead of
	 * hiding the valid screenshots of the page.
	 */
	public ScreenshotBatch readScreenshots(List<String> fullHashes) {
		return readScreenshots(fullHashes, MAX_SCREENSHOT_BYTES);
	}

	/**
	 * Reads the PNG screenshots of several checkpoints, rejecting files above
	 * maxFileBytes without loading the whole file into memory.
	 */
	public ScreenshotBatch readScreenshots(List<String> fullHashes, int maxFileBytes) {
		if (maxFileBytes < 1 || maxFileBytes > MAX_SCREENSHOT_BYTES) {
			throw new IllegalArgumentException("Invalid screenshot size limit.");
		}
		List<String> hashes = new ArrayList<>();
		for (String fullHash : fullHashes) {
			hashes.add(validateCommitHash(fullHash));
		}
		lock.lock();
		try {
			Path dotGit = worldDir.resolve(".git");
			if (!Files.exists(dotGit, LinkOption.NOFOLLOW_LINKS)) {
				return new ScreenshotBatch(Map.of(), Map.of());
			}
			validateAndSanitizeOwnRepo(dotGit);
			Path dir = screenshotsDir(dotGit, false);
			if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
				return new ScreenshotBatch(Map.of(), Map.of());
			}
			Map<String, byte[]> screenshots = new LinkedHashMap<>();
			Map<String, Throwable> errors = new LinkedHashMap<>();
			for (String hash : hashes) {
				try {
					byte[] bytes = readScreenshotFile(dir, hash, maxFileBytes);
					if (bytes != null) {
						screenshots.put(hash, bytes);
					}
				} catch (RuntimeException e) {
					errors.put(hash, e);
				}
			}
			return new ScreenshotBatch(screenshots, errors);
		} finally {
			lock.unlock();
		}
	}

	private static byte[] readScreenshotFile(Path dir, String hash, int maxFileBytes) {
		Path file = dir.resolve(hash + ".png");
		if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
			return null;
		}
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException(
					"The checkpoint screenshot file is not a normal file; the checkpoint mod does not touch it.");
		}
		byte[] bytes;
		try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
			bytes = in.readNBytes(maxFileBytes + 1);
			if (bytes.length > maxFileBytes || in.read() != -1) {
				throw new IllegalArgumentException("The checkpoint screenshot is too big.");
			}
		} catch (IOException e) {
			throw new GitException("Could not read the checkpoint screenshot: " + e.getMessage(), e);
		}
		validatePng(bytes);
		return bytes;
	}

	private static String validateCommitHash(String fullHash) {
		return validateCommitHash(fullHash, "Invalid checkpoint hash for screenshot.");
	}

	private static String validateCommitHash(String fullHash, String message) {
		if (fullHash == null || !COMMIT_HASH_PATTERN.matcher(fullHash).matches()) {
			throw new IllegalArgumentException(message);
		}
		return fullHash;
	}

	static void validatePng(byte[] png) {
		if (png == null || png.length < PNG_SIGNATURE.length) {
			throw new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.");
		}
		if (png.length > MAX_SCREENSHOT_BYTES) {
			throw new IllegalArgumentException("The checkpoint screenshot is too big.");
		}
		for (int i = 0; i < PNG_SIGNATURE.length; i++) {
			if (png[i] != PNG_SIGNATURE[i]) {
				throw new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.");
			}
		}
		if (png.length < 33 + 12 || readInt(png, 8) != 13
				|| png[12] != 'I' || png[13] != 'H' || png[14] != 'D' || png[15] != 'R') {
			throw new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.");
		}
		int width = readInt(png, 16);
		int height = readInt(png, 20);
		if (width <= 0 || height <= 0) {
			throw new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.");
		}
		if (width > MAX_SCREENSHOT_DIMENSION || height > MAX_SCREENSHOT_DIMENSION
				|| (long) width * height > MAX_SCREENSHOT_PIXELS) {
			throw new IllegalArgumentException("The checkpoint screenshot is too big.");
		}
		int bitDepth = png[24] & 0xFF;
		int colorType = png[25] & 0xFF;
		boolean validHeader = switch (colorType) {
			case 0 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8 || bitDepth == 16;
			case 2 -> bitDepth == 8 || bitDepth == 16;
			case 3 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8;
			case 4, 6 -> bitDepth == 8 || bitDepth == 16;
			default -> false;
		};
		if (!validHeader || png[26] != 0 || png[27] != 0 || (png[28] != 0 && png[28] != 1)) {
			throw new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.");
		}
		CRC32 crc = new CRC32();
		crc.update(png, 12, 17);
		if (crc.getValue() != (readInt(png, 29) & 0xFFFFFFFFL)) {
			throw new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.");
		}
		int iend = png.length - 12;
		if (readInt(png, iend) != 0 || png[iend + 4] != 'I' || png[iend + 5] != 'E'
				|| png[iend + 6] != 'N' || png[iend + 7] != 'D'
				|| (readInt(png, iend + 8) & 0xFFFFFFFFL) != 0xAE426082L) {
			throw new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.");
		}
	}

	private static int readInt(byte[] data, int offset) {
		return ((data[offset] & 0xFF) << 24)
				| ((data[offset + 1] & 0xFF) << 16)
				| ((data[offset + 2] & 0xFF) << 8)
				| (data[offset + 3] & 0xFF);
	}

	private static void requireNormalOptionalFile(Path path, String label) {
		if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
				&& !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException(label + " is not a normal file; the checkpoint mod does not touch it.");
		}
	}

	private static Path screenshotsDir(Path dotGit, boolean create) {
		Path meta = dotGit.resolve(META_DIR_NAME);
		if (Files.exists(meta, LinkOption.NOFOLLOW_LINKS)) {
			if (Files.isSymbolicLink(meta) || !Files.isDirectory(meta, LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata folder is not a normal directory; the checkpoint mod does not touch it.");
			}
		} else if (create) {
			try {
				Files.createDirectory(meta);
			} catch (IOException e) {
				throw new GitException("Could not prepare the checkpoint screenshot folder: " + e.getMessage(), e);
			}
		}
		Path dir = meta.resolve(SCREENSHOTS_DIR_NAME);
		if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
			if (Files.isSymbolicLink(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException(
						"The checkpoint screenshots folder is not a normal directory; the checkpoint mod does not touch it.");
			}
		} else if (create) {
			try {
				Files.createDirectory(dir);
			} catch (IOException e) {
				throw new GitException("Could not prepare the checkpoint screenshot folder: " + e.getMessage(), e);
			}
		}
		return dir;
	}

	private void cleanupOrphanCheckpointNames(Path dotGit) {
		Map<String, String> names;
		try {
			Path file = dotGit.resolve(META_DIR_NAME).resolve(NAME_META_FILE);
			if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
				return;
			}
			names = readNameMetadata(dotGit);
		} catch (RuntimeException e) {
			LOGGER.warn("Could not inspect checkpoint names in {}", dotGit, e);
			return;
		}
		if (names.isEmpty()) {
			return;
		}
		Set<String> reachable;
		try {
			reachable = reachableCheckpointHashes();
		} catch (RuntimeException e) {
			LOGGER.warn("Could not list reachable checkpoints to clean up names in {}", dotGit, e);
			return;
		}
		Map<String, String> kept = new LinkedHashMap<>();
		for (Map.Entry<String, String> entry : names.entrySet()) {
			if (reachable.contains(entry.getKey())) {
				kept.put(entry.getKey(), entry.getValue());
			}
		}
		if (kept.size() == names.size()) {
			return;
		}
		try {
			writeNameMetadata(dotGit, kept);
		} catch (RuntimeException e) {
			LOGGER.warn("Could not clean up checkpoint names in {}", dotGit, e);
		}
	}

	private void cleanupOrphanScreenshots(Path dotGit) {
		Path dir;
		try {
			dir = screenshotsDir(dotGit, false);
			if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
				return;
			}
		} catch (RuntimeException e) {
			LOGGER.warn("Could not inspect checkpoint screenshots in {}", dotGit, e);
			return;
		}
		Set<String> reachable = null;
		boolean reachableFailed = false;
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
			for (Path entry : entries) {
				String fileName = entry.getFileName().toString();
				String suffix;
				if (fileName.endsWith(".png.tmp")) {
					suffix = ".png.tmp";
				} else if (fileName.endsWith(".png")) {
					suffix = ".png";
				} else {
					continue;
				}
				String hash = fileName.substring(0, fileName.length() - suffix.length());
				if (!COMMIT_HASH_PATTERN.matcher(hash).matches()) {
					continue;
				}
				if (suffix.equals(".png")) {
					if (!reachableFailed && reachable == null) {
						try {
							reachable = new HashSet<>(run("rev-list", "--all").stdout().lines().toList());
						} catch (RuntimeException e) {
							LOGGER.warn("Could not list reachable checkpoints to clean up screenshots in {}", dotGit, e);
							reachableFailed = true;
						}
					}
					if (reachableFailed || reachable.contains(hash)) {
						continue;
					}
				}
				if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
					continue;
				}
				try {
					Files.deleteIfExists(entry);
				} catch (IOException e) {
					LOGGER.warn("Could not delete orphan checkpoint screenshot {}", entry, e);
				}
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not clean up checkpoint screenshots in {}", dir, e);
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
		String hash = run("rev-parse", "HEAD").stdout().strip();
		maybeRunAutoGc();
		return Optional.of(hash);
	}

	private void maybeRunAutoGc() {
		try {
			GitResult result = runAllowFailure("gc", "--auto", "--quiet");
			if (result.exitCode() != 0) {
				LOGGER.warn("Could not run git gc (exit {}): {}", result.exitCode(), result.stderr().strip());
			}
		} catch (RuntimeException e) {
			LOGGER.warn("Could not run git gc", e);
		}
	}

	/**
	 * Goes back the world to the chosen checkpoint by name or start of the
	 * hash, without creating any commit. If the checkpoint is older than the
	 * current top, the previous Main timeline is preserved as a side timeline
	 * and Main moves to the chosen checkpoint. Holds session.lock during the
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
		String currentHead = run("rev-parse", "HEAD").stdout().strip();
		if (target.hash().equalsIgnoreCase(currentHead)) {
			try {
				applyTree(target.hash());
			} catch (RuntimeException e) {
				throw new GitException("Could not apply checkpoint \"" + target.message()
						+ "\"; the world may be partially updated. Check the world folder before opening the game.", e);
			}
			return new RestoreResult(target, true, Optional.empty());
		}
		Path dotGit = worldDir.resolve(".git");
		List<SideTimeline> sides = loadSideTimelines();
		Map<String, String> originalMeta = metadataMap(sides);
		Map<String, String> meta = new LinkedHashMap<>(originalMeta);
		SideTimeline preserved = createSideTimeline(dotGit, currentHead, meta);
		try {
			run("update-ref", MAIN_REF, target.hash());
		} catch (RuntimeException e) {
			cleanupSide(dotGit, preserved, originalMeta, e);
			throw e;
		}
		try {
			applyTree(target.hash());
		} catch (RuntimeException e) {
			RuntimeException rollbackFailure = null;
			try {
				run("update-ref", MAIN_REF, currentHead);
				applyTree(currentHead);
			} catch (RuntimeException rollbackError) {
				rollbackFailure = rollbackError;
			}
			if (rollbackFailure != null) {
				e.addSuppressed(rollbackFailure);
				throw new GitException("Going back failed and the previous state could not be restored. "
						+ "Check the world folder before opening the game; the previous timeline was saved as \""
						+ preserved.name() + "\".", e);
			}
			cleanupSide(dotGit, preserved, originalMeta, e);
			throw new GitException("Could not apply checkpoint \"" + target.message()
					+ "\"; the world was returned to the previous checkpoint (unsaved changes were discarded).", e);
		}
		return new RestoreResult(target, false, Optional.of(preserved.name()));
	}

	private void applyTree(String hash) {
		run("read-tree", "--reset", "-u", hash);
		run("clean", "-fdx", "-e", "session.lock");
	}

	static Checkpoint resolve(List<Checkpoint> checkpoints, String nameOrHash) {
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
		if (looksLikeHash && (query.length() == 40 || query.length() == 64)) {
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

	/** Lists saved checkpoints of the current Main timeline, newest first. */
	public List<Checkpoint> listCheckpoints() {
		lock.lock();
		try {
			return listCheckpointsInternal();
		} finally {
			lock.unlock();
		}
	}

	/** Lists saved checkpoints of the chosen timeline (Main or a side timeline), newest first. */
	public List<Checkpoint> listCheckpoints(String timelineIdOrName) {
		lock.lock();
		try {
			String query = timelineIdOrName == null ? "" : timelineIdOrName.strip();
			if (isMainQuery(query)) {
				return listCheckpointsInternal();
			}
			Path dotGit = requireRepo();
			SideTimeline chosen = findSideTimeline(loadSideTimelines(), query);
			GitResult log = run("log", "--format=%H%x1f%aI%x1f%s", chosen.hash());
			return parseCheckpointLog(log.stdout(), readNameMetadata(dotGit));
		} finally {
			lock.unlock();
		}
	}

	/** Lists the current Main timeline and the saved side timelines. */
	public List<Timeline> listTimelines() {
		lock.lock();
		try {
			List<Timeline> timelines = new ArrayList<>();
			timelines.add(new Timeline(Timeline.MAIN_ID, Timeline.MAIN_NAME, true));
			Path dotGit = worldDir.resolve(".git");
			if (!Files.exists(dotGit, LinkOption.NOFOLLOW_LINKS)) {
				return List.copyOf(timelines);
			}
			validateAndSanitizeOwnRepo(dotGit);
			for (SideTimeline side : loadSideTimelines()) {
				timelines.add(new Timeline(side.id(), side.name(), false));
			}
			return List.copyOf(timelines);
		} finally {
			lock.unlock();
		}
	}

	/** Switches the current Main timeline to a saved side timeline, without creating commits. */
	public RestoreResult switchTimeline(String timelineIdOrName) {
		lock.lock();
		try {
			Path dotGit = requireRepo();
			try (WorldLock ignored = lockWorldClosed()) {
				List<SideTimeline> sides = loadSideTimelines();
				SideTimeline chosen = resolveSideTimeline(sides, timelineIdOrName);
				Map<String, String> originalMeta = metadataMap(sides);
				Map<String, String> meta = new LinkedHashMap<>(originalMeta);
				Optional<String> oldHead = headHash();
				boolean sameCommit = oldHead.isPresent() && oldHead.get().equalsIgnoreCase(chosen.hash());
				SideTimeline preserved = null;
				if (oldHead.isPresent() && !sameCommit) {
					preserved = createSideTimeline(dotGit, oldHead.get(), meta);
				}
				try {
					run("update-ref", MAIN_REF, chosen.hash());
				} catch (RuntimeException e) {
					cleanupSide(dotGit, preserved, originalMeta, e);
					throw e;
				}
				try {
					applyTree(chosen.hash());
				} catch (RuntimeException e) {
					RuntimeException rollbackFailure = null;
					try {
						if (oldHead.isPresent()) {
							run("update-ref", MAIN_REF, oldHead.get());
							applyTree(oldHead.get());
						} else {
							run("update-ref", "-d", MAIN_REF);
						}
					} catch (RuntimeException rollbackError) {
						rollbackFailure = rollbackError;
					}
					if (rollbackFailure != null) {
						e.addSuppressed(rollbackFailure);
						throw new GitException("Could not switch timeline; the world files could not be restored. "
								+ "Check the world folder before opening the game; the previous timeline is still saved"
								+ (preserved != null ? " as \"" + preserved.name() + "\"" : "") + ".", e);
					}
					cleanupSide(dotGit, preserved, originalMeta, e);
					if (oldHead.isEmpty()) {
						throw new GitException("Could not switch timeline to \"" + chosen.name()
								+ "\"; the Main timeline was empty and the world files may be partially updated. "
								+ "Check the world folder before opening the game.", e);
					}
					throw new GitException("Could not switch timeline to \"" + chosen.name()
							+ "\"; the world was returned to the previous checkpoint (unsaved changes were discarded).", e);
				}
				Map<String, String> after = new LinkedHashMap<>(meta);
				after.remove(chosen.id());
				try {
					writeTimelineMetadata(dotGit, after);
				} catch (RuntimeException e) {
					throw new GitException("Timeline switched, but the previous timeline entry could not be removed: "
							+ String.valueOf(e.getMessage()), e);
				}
				try {
					run("update-ref", "-d", TIMELINE_REF_PREFIX + chosen.id());
				} catch (RuntimeException e) {
					try {
						writeTimelineMetadata(dotGit, meta);
					} catch (RuntimeException restoreMeta) {
						e.addSuppressed(restoreMeta);
					}
					throw new GitException("Timeline switched, but the previous timeline entry could not be removed: "
							+ String.valueOf(e.getMessage()), e);
				}
				return new RestoreResult(checkpointAt(chosen.hash()), sameCommit,
						preserved == null ? Optional.empty() : Optional.of(preserved.name()));
			}
		} finally {
			lock.unlock();
		}
	}

	/** Renames a saved side timeline (Main itself cannot be renamed). */
	public Timeline renameTimeline(String timelineIdOrName, String newName) {
		lock.lock();
		try {
			String query = timelineIdOrName == null ? "" : timelineIdOrName.strip();
			if (isMainQuery(query)) {
				throw new IllegalArgumentException("The Main timeline cannot be renamed.");
			}
			String cleanName = validateTimelineName(newName);
			Path dotGit = requireRepo();
			List<SideTimeline> sides = loadSideTimelines();
			SideTimeline chosen = findSideTimeline(sides, query);
			String normalized = timelineNameKey(cleanName);
			for (SideTimeline side : sides) {
				if (!side.id().equals(chosen.id()) && timelineNameKey(side.name()).equals(normalized)) {
					throw new IllegalArgumentException(duplicateTimelineNameMessage(side.name()));
				}
			}
			Map<String, String> meta = metadataMap(sides);
			meta.put(chosen.id(), cleanName);
			writeTimelineMetadata(dotGit, meta);
			return new Timeline(chosen.id(), cleanName, false);
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Deletes the chosen checkpoint and every newer checkpoint of the current timeline.
	 * Only moves refs (world files on disk are untouched); it may run with the world open,
	 * serialized by the per-world lock, unlike restore/switch that rewrite world files.
	 */
	public int deleteCheckpoint(String nameOrHash) {
		lock.lock();
		try {
			Path dotGit = worldDir.resolve(".git");
			if (!Files.exists(dotGit, LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException("There are no checkpoints in this world yet.");
			}
			List<Checkpoint> checkpoints = listCheckpointsInternal();
			Checkpoint target = resolve(checkpoints, nameOrHash);
			int index = checkpoints.indexOf(target);
			String parent = index + 1 < checkpoints.size() ? checkpoints.get(index + 1).hash() : null;
			if (parent == null) {
				run("update-ref", "-d", MAIN_REF);
			} else {
				run("update-ref", MAIN_REF, parent);
			}
			cleanupOrphanScreenshots(dotGit);
			cleanupOrphanCheckpointNames(dotGit);
			maybeRunAutoGc();
			return index + 1;
		} finally {
			lock.unlock();
		}
	}

	private Path requireRepo() {
		Path dotGit = worldDir.resolve(".git");
		if (!Files.exists(dotGit, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("There are no checkpoints in this world yet.");
		}
		validateAndSanitizeOwnRepo(dotGit);
		return dotGit;
	}

	private Optional<String> headHash() {
		GitResult head = runAllowFailure("rev-parse", "--verify", "HEAD");
		return head.exitCode() == 0 ? Optional.of(head.stdout().strip()) : Optional.empty();
	}

	private Checkpoint checkpointAt(String hash) {
		GitResult log = run("log", "-1", "--format=%H%x1f%aI%x1f%s", hash);
		List<Checkpoint> parsed = parseCheckpointLog(log.stdout(), readNameMetadata(worldDir.resolve(".git")));
		if (parsed.isEmpty()) {
			throw new GitException("Could not read checkpoint " + hash + ".");
		}
		return parsed.get(0);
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
		return parseCheckpointLog(log.stdout(), readNameMetadata(dotGit));
	}

	private static List<Checkpoint> parseCheckpointLog(String output, Map<String, String> names) {
		List<Checkpoint> checkpoints = new ArrayList<>();
		for (String line : output.lines().toList()) {
			String[] parts = line.split("\u001f", 3);
			if (parts.length != 3) {
				throw new GitException("Git returned the history in an unexpected format.");
			}
			String message = names.get(parts[0]);
			checkpoints.add(new Checkpoint(parts[0], parts[1],
					message != null ? message : CheckpointText.cleanDisplay(parts[2])));
		}
		return List.copyOf(checkpoints);
	}

	private static Map<String, String> metadataMap(List<SideTimeline> sides) {
		Map<String, String> map = new LinkedHashMap<>();
		for (SideTimeline side : sides) {
			map.put(side.id(), side.name());
		}
		return map;
	}

	private List<SideTimeline> loadSideTimelines() {
		Path dotGit = worldDir.resolve(".git");
		Map<String, String> metadata = readTimelineMetadata(dotGit);
		GitResult refs = run("for-each-ref", "--format=%(refname)%09%(objectname)", TIMELINE_REF_PREFIX);
		Map<String, String> hashes = new LinkedHashMap<>();
		for (String line : refs.stdout().lines().toList()) {
			if (line.isEmpty()) {
				continue;
			}
			String[] parts = line.split("\t", -1);
			if (parts.length != 2 || !parts[0].startsWith(TIMELINE_REF_PREFIX)) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata does not match the repository refs; the checkpoint mod does not touch it.");
			}
			String id = parts[0].substring(TIMELINE_REF_PREFIX.length());
			if (!TIMELINE_ID_PATTERN.matcher(id).matches() || hashes.put(id, parts[1]) != null) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata does not match the repository refs; the checkpoint mod does not touch it.");
			}
		}
		if (!hashes.keySet().equals(metadata.keySet())) {
			throw new IllegalArgumentException(
					"The checkpoint timeline metadata does not match the repository refs; the checkpoint mod does not touch it.");
		}
		List<SideTimeline> result = new ArrayList<>();
		for (Map.Entry<String, String> entry : metadata.entrySet()) {
			result.add(new SideTimeline(entry.getKey(), entry.getValue(), hashes.get(entry.getKey())));
		}
		result.sort(Comparator.comparingInt(side -> Integer.parseInt(side.id().substring(1))));
		return List.copyOf(result);
	}

	private static SideTimeline resolveSideTimeline(List<SideTimeline> sides, String timelineIdOrName) {
		String query = timelineIdOrName == null ? "" : timelineIdOrName.strip();
		if (query.isEmpty()) {
			throw new IllegalArgumentException("Choose a timeline.");
		}
		if (isMainQuery(query)) {
			throw new IllegalArgumentException("You are already on the Main timeline.");
		}
		return findSideTimeline(sides, query);
	}

	private static SideTimeline findSideTimeline(List<SideTimeline> sides, String query) {
		for (SideTimeline side : sides) {
			if (side.id().equals(query)) {
				return side;
			}
		}
		String queryKey = timelineNameKey(query);
		for (SideTimeline side : sides) {
			if (timelineNameKey(side.name()).equals(queryKey)) {
				return side;
			}
		}
		throw new IllegalArgumentException("Could not find timeline \"" + query + "\".");
	}

	private SideTimeline createSideTimeline(Path dotGit, String hash, Map<String, String> metadata) {
		String id = nextTimelineId(metadata.keySet());
		String name = nextTimelineName(metadata);
		String ref = TIMELINE_REF_PREFIX + id;
		metadata.put(id, name);
		try {
			writeTimelineMetadata(dotGit, metadata);
		} catch (RuntimeException e) {
			metadata.remove(id);
			throw e;
		}
		try {
			run("update-ref", ref, hash);
		} catch (RuntimeException e) {
			metadata.remove(id);
			try {
				writeTimelineMetadata(dotGit, metadata);
			} catch (RuntimeException restoreMeta) {
				e.addSuppressed(restoreMeta);
			}
			throw e;
		}
		return new SideTimeline(id, name, hash);
	}

	private void cleanupSide(Path dotGit, SideTimeline side, Map<String, String> originalMeta, RuntimeException primary) {
		if (side == null) {
			return;
		}
		try {
			writeTimelineMetadata(dotGit, originalMeta);
		} catch (RuntimeException cleanup) {
			primary.addSuppressed(cleanup);
			return;
		}
		try {
			run("update-ref", "-d", TIMELINE_REF_PREFIX + side.id());
		} catch (RuntimeException cleanup) {
			Map<String, String> withSide = new LinkedHashMap<>(originalMeta);
			withSide.put(side.id(), side.name());
			try {
				writeTimelineMetadata(dotGit, withSide);
			} catch (RuntimeException restoreMeta) {
				cleanup.addSuppressed(restoreMeta);
			}
			primary.addSuppressed(cleanup);
		}
	}

	private static String nextTimelineId(Set<String> ids) {
		int n = 1;
		while (ids.contains("t" + n)) {
			n++;
		}
		if (n > 999_999_999) {
			throw new IllegalArgumentException("Too many saved timelines in this world.");
		}
		return "t" + n;
	}

	private static String nextTimelineName(Map<String, String> metadata) {
		int n = 1;
		while (containsName(metadata, "Timeline " + n)) {
			n++;
		}
		return "Timeline " + n;
	}

	private static boolean containsName(Map<String, String> metadata, String name) {
		String key = timelineNameKey(name);
		for (String existing : metadata.values()) {
			if (timelineNameKey(existing).equals(key)) {
				return true;
			}
		}
		return false;
	}

	/** Case-insensitive key for timeline names: lower-case in the root locale, shared by lookup and duplicates. */
	public static String timelineNameKey(String name) {
		return name.toLowerCase(Locale.ROOT);
	}

	private static boolean isMainQuery(String query) {
		String key = timelineNameKey(query);
		return key.equals(timelineNameKey(Timeline.MAIN_ID)) || key.equals(timelineNameKey(Timeline.MAIN_NAME));
	}

	private static Map<String, String> readTimelineMetadata(Path dotGit) {
		Path dir = dotGit.resolve(META_DIR_NAME);
		if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
			return Map.of();
		}
		if (Files.isSymbolicLink(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException(
					"The checkpoint timeline metadata folder is not a normal directory; the checkpoint mod does not touch it.");
		}
		Path file = dir.resolve(TIMELINE_META_FILE);
		if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
			return Map.of();
		}
		if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException(
					"The checkpoint timeline metadata file is not a normal file; the checkpoint mod does not touch it.");
		}
		byte[] bytes;
		try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
			bytes = in.readNBytes(MAX_TIMELINE_META_BYTES + 1);
			if (bytes.length > MAX_TIMELINE_META_BYTES || in.read() != -1) {
				throw new IllegalArgumentException("The checkpoint timeline metadata file is too big.");
			}
		} catch (IOException e) {
			throw new GitException("Could not read the checkpoint timeline metadata: " + e.getMessage(), e);
		}
		String content = new String(bytes, StandardCharsets.UTF_8);
		if (content.isEmpty()) {
			return Map.of();
		}
		if (!content.endsWith("\n")) {
			throw new IllegalArgumentException(
					"The checkpoint timeline metadata is invalid: it must end with a newline.");
		}
		Map<String, String> result = new LinkedHashMap<>();
		Set<String> names = new HashSet<>();
		String[] lines = content.split("\n", -1);
		for (int i = 0; i < lines.length - 1; i++) {
			String[] parts = lines[i].split("\t", -1);
			if (parts.length != 2 || !TIMELINE_ID_PATTERN.matcher(parts[0]).matches()) {
				throw new IllegalArgumentException("The checkpoint timeline metadata is invalid.");
			}
			String name;
			try {
				name = validateTimelineName(parts[1]);
			} catch (IllegalArgumentException e) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata is invalid: " + e.getMessage(), e);
			}
			if (result.put(parts[0], name) != null) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata is invalid: repeated timeline id.");
			}
			if (!names.add(timelineNameKey(name))) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata is invalid: repeated timeline name.");
			}
		}
		return result;
	}

	private static void writeTimelineMetadata(Path dotGit, Map<String, String> metadata) {
		try {
			Path dir = dotGit.resolve(META_DIR_NAME);
			if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
				if (Files.isSymbolicLink(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
					throw new IllegalArgumentException(
							"The checkpoint timeline metadata folder is not a normal directory; the checkpoint mod does not touch it.");
				}
			} else {
				Files.createDirectory(dir);
			}
			Path file = dir.resolve(TIMELINE_META_FILE);
			if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)
					&& (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata file is not a normal file; the checkpoint mod does not touch it.");
			}
			if (metadata.isEmpty()) {
				Files.deleteIfExists(file);
				return;
			}
			StringBuilder content = new StringBuilder();
			for (Map.Entry<String, String> entry : metadata.entrySet()) {
				if (!TIMELINE_ID_PATTERN.matcher(entry.getKey()).matches()) {
					throw new IllegalArgumentException("Invalid checkpoint timeline id.");
				}
				String name = validateTimelineName(entry.getValue());
				content.append(entry.getKey()).append('\t').append(name).append('\n');
			}
			Path temp = dir.resolve(TIMELINE_META_FILE + ".tmp");
			if (Files.exists(temp, LinkOption.NOFOLLOW_LINKS)
					&& (Files.isSymbolicLink(temp) || !Files.isRegularFile(temp, LinkOption.NOFOLLOW_LINKS))) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata file is not a normal file; the checkpoint mod does not touch it.");
			}
			try {
				Files.writeString(temp, content.toString(), StandardCharsets.UTF_8,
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
				}
			}
		} catch (IOException e) {
			throw new GitException("Could not write the checkpoint timeline metadata: " + e.getMessage(), e);
		}
	}

	private static Map<String, String> readNameMetadata(Path dotGit) {
		Path dir = dotGit.resolve(META_DIR_NAME);
		if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
			return Map.of();
		}
		if (Files.isSymbolicLink(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException(
					"The checkpoint name metadata folder is not a normal directory; the checkpoint mod does not touch it.");
		}
		Path file = dir.resolve(NAME_META_FILE);
		if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
			return Map.of();
		}
		if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException(
					"The checkpoint name metadata file is not a normal file; the checkpoint mod does not touch it.");
		}
		byte[] bytes;
		try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
			bytes = in.readNBytes(MAX_NAME_META_BYTES + 1);
			if (bytes.length > MAX_NAME_META_BYTES || in.read() != -1) {
				throw new IllegalArgumentException("The checkpoint name metadata file is too big.");
			}
		} catch (IOException e) {
			throw new GitException("Could not read the checkpoint name metadata: " + e.getMessage(), e);
		}
		String content;
		try {
			content = StandardCharsets.UTF_8.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(bytes)).toString();
		} catch (CharacterCodingException e) {
			throw new IllegalArgumentException("The checkpoint name metadata is invalid.", e);
		}
		if (content.isEmpty()) {
			return Map.of();
		}
		if (!content.endsWith("\n")) {
			throw new IllegalArgumentException(
					"The checkpoint name metadata is invalid: it must end with a newline.");
		}
		Map<String, String> result = new LinkedHashMap<>();
		String[] lines = content.split("\n", -1);
		for (int i = 0; i < lines.length - 1; i++) {
			String[] parts = lines[i].split("\t", -1);
			if (parts.length != 2 || !COMMIT_HASH_PATTERN.matcher(parts[0]).matches()) {
				throw new IllegalArgumentException("The checkpoint name metadata is invalid.");
			}
			String name;
			try {
				name = validateName(parts[1]);
			} catch (IllegalArgumentException e) {
				throw new IllegalArgumentException(
						"The checkpoint name metadata is invalid: " + e.getMessage(), e);
			}
			if (result.put(parts[0], name) != null) {
				throw new IllegalArgumentException(
						"The checkpoint name metadata is invalid: repeated checkpoint hash.");
			}
		}
		return result;
	}

	private static void writeNameMetadata(Path dotGit, Map<String, String> metadata) {
		try {
			Path dir = dotGit.resolve(META_DIR_NAME);
			if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
				if (Files.isSymbolicLink(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
					throw new IllegalArgumentException(
							"The checkpoint name metadata folder is not a normal directory; the checkpoint mod does not touch it.");
				}
			} else {
				Files.createDirectory(dir);
			}
			Path file = dir.resolve(NAME_META_FILE);
			if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)
					&& (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))) {
				throw new IllegalArgumentException(
						"The checkpoint name metadata file is not a normal file; the checkpoint mod does not touch it.");
			}
			if (metadata.isEmpty()) {
				Files.deleteIfExists(file);
				return;
			}
			StringBuilder content = new StringBuilder();
			for (Map.Entry<String, String> entry : metadata.entrySet()) {
				if (!COMMIT_HASH_PATTERN.matcher(entry.getKey()).matches()) {
					throw new IllegalArgumentException("Invalid checkpoint hash.");
				}
				String name = validateName(entry.getValue());
				content.append(entry.getKey()).append('\t').append(name).append('\n');
			}
			byte[] data = content.toString().getBytes(StandardCharsets.UTF_8);
			if (data.length > MAX_NAME_META_BYTES) {
				throw new IllegalArgumentException("The checkpoint name metadata file is too big.");
			}
			Path temp = Files.createTempFile(dir, NAME_META_FILE + "-", ".tmp");
			try {
				Files.write(temp, data, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE,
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
				}
			}
		} catch (IOException e) {
			throw new GitException("Could not write the checkpoint name metadata: " + e.getMessage(), e);
		}
	}

	public static String duplicateTimelineNameMessage(String name) {
		return "There is already a timeline named \"" + name + "\".";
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
		if (hasFormattingCharacter(cleanName)) {
			throw new IllegalArgumentException(
					"The checkpoint name must not contain the § character or formatting characters.");
		}
		if (cleanName.length() > MAX_NAME_LENGTH) {
			throw new IllegalArgumentException("The checkpoint name can have at most " + MAX_NAME_LENGTH + " characters.");
		}
		return cleanName;
	}

	public static String validateTimelineName(String name) {
		if (name == null) {
			throw new IllegalArgumentException("The timeline name cannot be empty.");
		}
		String cleanName = name.strip();
		if (cleanName.isEmpty()) {
			throw new IllegalArgumentException("The timeline name cannot be empty.");
		}
		if (cleanName.chars().anyMatch(Character::isISOControl)) {
			throw new IllegalArgumentException("The timeline name must be a single line, without control characters.");
		}
		if (hasFormattingCharacter(cleanName)) {
			throw new IllegalArgumentException(
					"The timeline name must not contain the § character or formatting characters.");
		}
		if (cleanName.length() > MAX_NAME_LENGTH) {
			throw new IllegalArgumentException("The timeline name can have at most " + MAX_NAME_LENGTH + " characters.");
		}
		// A reserva de Main é mais estrita que a chave lower-case de busca/duplicidade:
		// equalsIgnoreCase também cobre variantes Unicode (I/ı, İ) que a chave deixa passar.
		if (isMainQuery(cleanName) || cleanName.equalsIgnoreCase(Timeline.MAIN_ID)
				|| cleanName.equalsIgnoreCase(Timeline.MAIN_NAME)) {
			throw new IllegalArgumentException("The timeline name \"" + Timeline.MAIN_NAME + "\" is reserved.");
		}
		if (TIMELINE_ID_PATTERN.matcher(timelineNameKey(cleanName)).matches()) {
			throw new IllegalArgumentException("The timeline name cannot look like a timeline id.");
		}
		return cleanName;
	}

	private static boolean hasFormattingCharacter(String text) {
		for (int i = 0; i < text.length(); ) {
			int codePoint = text.codePointAt(i);
			if (codePoint == '§' || Character.getType(codePoint) == Character.FORMAT) {
				return true;
			}
			i += Character.charCount(codePoint);
		}
		return false;
	}

	private record SideTimeline(String id, String name, String hash) {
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
			if (!MAIN_HEAD.equals(readBoundedString(dotGit.resolve("HEAD"), MAX_REF_BYTES))) {
				throw new IllegalArgumentException(
						"The world's Git repository HEAD is not on the Main timeline; the checkpoint mod does not touch it.");
			}
			readTimelineMetadata(dotGit);
			readNameMetadata(dotGit);
			Path metaDir = dotGit.resolve(META_DIR_NAME);
			if (Files.exists(metaDir, LinkOption.NOFOLLOW_LINKS)) {
				requireCheckpointMetaFile(metaDir.resolve(CHECKPOINT_INDEX_FILE));
				requireCheckpointMetaFile(metaDir.resolve(CHECKPOINT_INDEX_FILE + ".lock"));
			}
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
			String currentConfig = readBoundedString(config, MAX_CONFIG_BYTES);
			Boolean repositoryFormat = objectFormatFromRepository(dotGit);
			boolean sha256 = repositoryFormat != null
					? repositoryFormat
					: (currentConfig != null && "sha256".equals(declaredObjectFormat(currentConfig)));
			String canonicalConfig = sha256 ? CANONICAL_CONFIG_SHA256 : CANONICAL_CONFIG;
			if (!canonicalConfig.equals(currentConfig)) {
				Files.writeString(config, canonicalConfig, StandardCharsets.UTF_8,
						StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
						StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
			}
			loadSideTimelines();
		} catch (IOException e) {
			throw new GitException("Could not validate the world's Git repository: " + e.getMessage(), e);
		}
	}

	// Evidence picks the smallest valid name per source; source priority is fixed
	// (main -> packed-refs -> timelines -> pack -> loose), so a corrupt mixed repo
	// resolves deterministically instead of depending on directory order. Scan
	// budgets (4096 per source, 512 in objects root) bound hostile huge directories:
	// an exceeded source is discarded, and a tampered repo with missing refs and
	// more entries than the budget falls back to the config.
	static Boolean objectFormatFromRepository(Path dotGit) throws IOException {
		Path mainRef = dotGit.resolve("refs").resolve("heads").resolve("main");
		if (Files.isRegularFile(mainRef, LinkOption.NOFOLLOW_LINKS)) {
			String ref = readBoundedString(mainRef, MAX_REF_BYTES);
			Boolean format = ref == null ? null : hashFormatFromRef(ref);
			if (format != null) {
				return format;
			}
		}
		Path packedRefs = dotGit.resolve("packed-refs");
		if (Files.isRegularFile(packedRefs, LinkOption.NOFOLLOW_LINKS)) {
			String packed = readBoundedString(packedRefs, MAX_PACKED_REFS_BYTES);
			if (packed != null) {
				for (String line : packed.split("\n", -1)) {
					String trimmed = line.strip();
					if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("^")) {
						continue;
					}
					int space = indexOfConfigWhitespace(trimmed);
					Boolean format = hashFormatFromRef(space < 0 ? trimmed : trimmed.substring(0, space));
					if (format != null) {
						return format;
					}
				}
			}
		}
		int[] timelineBudget = {MAX_SCAN_ENTRIES};
		Path timelines = dotGit.resolve("refs").resolve("checkpoint").resolve("timelines");
		if (Files.isDirectory(timelines, LinkOption.NOFOLLOW_LINKS)) {
			String bestName = null;
			Boolean bestFormat = null;
			boolean withinBudget = true;
			try (DirectoryStream<Path> refs = Files.newDirectoryStream(timelines)) {
				for (Path ref : refs) {
					if (!spendScanEntry(timelineBudget)) {
						withinBudget = false;
						break;
					}
					String name = ref.getFileName().toString();
					if (!TIMELINE_ID_PATTERN.matcher(name).matches()
							|| !Files.isRegularFile(ref, LinkOption.NOFOLLOW_LINKS)) {
						continue;
					}
					String value = readBoundedString(ref, MAX_REF_BYTES);
					Boolean format = value == null ? null : hashFormatFromRef(value);
					if (format != null && (bestName == null || name.compareTo(bestName) < 0)) {
						bestName = name;
						bestFormat = format;
					}
				}
			}
			if (withinBudget && bestFormat != null) {
				return bestFormat;
			}
		}
		Path objects = dotGit.resolve("objects");
		int[] rootBudget = {MAX_OBJECT_ROOT_ENTRIES};
		int[] packBudget = {MAX_SCAN_ENTRIES};
		int[] looseBudget = {MAX_SCAN_ENTRIES};
		String bestPackName = null;
		Boolean bestPackFormat = null;
		boolean packWithinBudget = true;
		String bestLooseName = null;
		Boolean bestLooseFormat = null;
		boolean looseWithinBudget = true;
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(objects)) {
			for (Path entry : entries) {
				if (!spendScanEntry(rootBudget)) {
					return null;
				}
				String name = entry.getFileName().toString();
				if (name.equals("pack") && Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
					try (DirectoryStream<Path> files = Files.newDirectoryStream(entry)) {
						for (Path file : files) {
							if (!spendScanEntry(packBudget)) {
								packWithinBudget = false;
								break;
							}
							if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
								continue;
							}
							String fileName = file.getFileName().toString();
							Boolean format = hashFormatFromPackName(fileName);
							if (format != null && (bestPackName == null || fileName.compareTo(bestPackName) < 0)) {
								bestPackName = fileName;
								bestPackFormat = format;
							}
						}
					}
				} else if (name.length() == 2 && isLowerHex(name)
						&& Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
					if (!looseWithinBudget) {
						continue;
					}
					try (DirectoryStream<Path> files = Files.newDirectoryStream(entry)) {
						for (Path file : files) {
							if (!spendScanEntry(looseBudget)) {
								looseWithinBudget = false;
								break;
							}
							if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
								continue;
							}
							String fullName = name + file.getFileName().toString();
							Boolean format = hashFormatFromRef(fullName);
							if (format != null && (bestLooseName == null || fullName.compareTo(bestLooseName) < 0)) {
								bestLooseName = fullName;
								bestLooseFormat = format;
							}
						}
					}
				}
			}
		}
		if (packWithinBudget && bestPackFormat != null) {
			return bestPackFormat;
		}
		return looseWithinBudget ? bestLooseFormat : null;
	}

	private static boolean spendScanEntry(int[] budget) {
		if (budget[0] <= 0) {
			return false;
		}
		budget[0]--;
		return true;
	}

	private static Boolean hashFormatFromPackName(String fileName) {
		if (!fileName.startsWith("pack-")) {
			return null;
		}
		int dot = fileName.indexOf('.');
		if (dot <= "pack-".length()) {
			return null;
		}
		String suffix = fileName.substring(dot);
		if (!suffix.equals(".pack") && !suffix.equals(".idx") && !suffix.equals(".rev")) {
			return null;
		}
		return hashFormatFromRef(fileName.substring("pack-".length(), dot));
	}

	private static String readBoundedString(Path file, int maxBytes) throws IOException {
		try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
			byte[] bytes = in.readNBytes(maxBytes + 1);
			if (bytes.length > maxBytes || in.read() != -1) {
				return null;
			}
			return new String(bytes, StandardCharsets.UTF_8);
		}
	}

	private static Boolean hashFormatFromRef(String value) {
		String trimmed = value.strip();
		if ((trimmed.length() == 40 || trimmed.length() == 64) && isLowerHex(trimmed)) {
			return trimmed.length() == 64;
		}
		return null;
	}

	private static boolean isLowerHex(String value) {
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
				return false;
			}
		}
		return true;
	}

	// Minimal git-config reader used only while the repository has no refs/objects yet
	// (empty repo right after git init). Existing history decides the format first.
	static String declaredObjectFormat(String config) {
		int length = config.length();
		int i = config.startsWith("\uFEFF") ? 1 : 0;
		String section = null;
		String objectFormat = null;
		while (i < length) {
			char c = config.charAt(i);
			if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
				i++;
				continue;
			}
			if (c == '#' || c == ';') {
				i = skipConfigComment(config, i);
				continue;
			}
			if (c == '[') {
				int end = i + 1;
				boolean quoted = false;
				while (end < length) {
					char h = config.charAt(end);
					if (h == '\\') {
						if (end + 1 >= length) {
							return null;
						}
						if (config.charAt(end + 1) == '\n') {
							return null;
						}
						end += 2;
						continue;
					}
					if (h == '"') {
						quoted = !quoted;
					} else if (h == ']' && !quoted) {
						break;
					}
					end++;
				}
				if (end >= length) {
					return null;
				}
				String header = config.substring(i + 1, end);
				if (header.isBlank() || !header.equals(header.strip())
						|| header.indexOf('\n') >= 0) {
					return null;
				}
				int headerSpace = indexOfConfigWhitespace(header);
				String sectionName = headerSpace < 0 ? header : header.substring(0, headerSpace);
				if (!isValidConfigSectionName(sectionName)) {
					return null;
				}
				if (headerSpace < 0) {
					section = sectionName;
				} else {
					if (!isValidConfigSubsection(header.substring(headerSpace).stripLeading())) {
						return null;
					}
					section = null;
				}
				i = end + 1;
				continue;
			}
			int keyStart = i;
			while (i < length && " \t\r\n=#;".indexOf(config.charAt(i)) < 0) {
				i++;
			}
			String key = config.substring(keyStart, i);
			if (!isValidConfigKey(key)) {
				return null;
			}
			while (i < length && (config.charAt(i) == ' ' || config.charAt(i) == '\t')) {
				i++;
			}
			if (i >= length || config.charAt(i) != '=') {
				if (section != null && section.equalsIgnoreCase("extensions")
						&& key.equalsIgnoreCase("objectformat")) {
					objectFormat = "";
				}
				i = skipConfigLine(config, i);
				continue;
			}
			i++;
			while (i < length && (config.charAt(i) == ' ' || config.charAt(i) == '\t')) {
				i++;
			}
			StringBuilder value = new StringBuilder();
			int significant = 0;
			boolean inQuote = false;
			while (i < length) {
				char v = config.charAt(i);
				if (inQuote) {
					if (v == '\\') {
						if (i + 1 >= length) {
							return null;
						}
						char escaped = config.charAt(i + 1);
						if (escaped == '\n') {
							i += 2;
							continue;
						}
						if (escaped == '\r') {
							if (i + 2 >= length || config.charAt(i + 2) != '\n') {
								return null;
							}
							i += 3;
							continue;
						}
						switch (escaped) {
							case 'n' -> value.append('\n');
							case 't' -> value.append('\t');
							case 'b' -> value.append('\b');
							case '"' -> value.append('"');
							case '\\' -> value.append('\\');
							default -> {
								return null;
							}
						}
						significant = value.length();
						i += 2;
						continue;
					}
					if (v == '"') {
						inQuote = false;
						i++;
						continue;
					}
					if (v == '\n') {
						return null;
					}
					value.append(v);
					significant = value.length();
					i++;
					continue;
				}
				if (v == '"') {
					inQuote = true;
					i++;
					continue;
				}
				if (v == '\\') {
					if (i + 1 >= length) {
						i++;
						break;
					}
					char escaped = config.charAt(i + 1);
					if (escaped == '\n') {
						i += 2;
						continue;
					}
					if (escaped == '\r') {
						if (i + 2 >= length || config.charAt(i + 2) != '\n') {
							return null;
						}
						i += 3;
						continue;
					}
					switch (escaped) {
						case 'n' -> value.append('\n');
						case 't' -> value.append('\t');
						case 'b' -> value.append('\b');
						case '"' -> value.append('"');
						case '\\' -> value.append('\\');
						default -> {
							return null;
						}
					}
					significant = value.length();
					i += 2;
					continue;
				}
				if (v == '#' || v == ';') {
					i = skipConfigComment(config, i);
					break;
				}
				if (v == '\n') {
					i++;
					break;
				}
				if (v == '\r' && (i + 1 >= length || config.charAt(i + 1) == '\n')) {
					i++;
					if (i < length) {
						i++;
					}
					break;
				}
				value.append(v);
				if (v != ' ' && v != '\t' && v != '\r') {
					significant = value.length();
				}
				i++;
			}
			if (inQuote) {
				return null;
			}
			String parsed = value.substring(0, significant);
			if (section != null && section.equalsIgnoreCase("extensions")
					&& key.equalsIgnoreCase("objectformat")) {
				objectFormat = parsed;
			}
		}
		return objectFormat;
	}

	private static boolean isValidConfigKey(String key) {
		if (key.isEmpty()) {
			return false;
		}
		char first = key.charAt(0);
		if (!((first >= 'a' && first <= 'z') || (first >= 'A' && first <= 'Z'))) {
			return false;
		}
		for (int i = 1; i < key.length(); i++) {
			char c = key.charAt(i);
			boolean letter = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
			boolean digit = c >= '0' && c <= '9';
			if (!letter && !digit && c != '-') {
				return false;
			}
		}
		return true;
	}

	private static boolean isValidConfigSectionName(String name) {
		if (name.isEmpty()) {
			return false;
		}
		for (int i = 0; i < name.length(); i++) {
			char c = name.charAt(i);
			boolean letter = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
			boolean digit = c >= '0' && c <= '9';
			if (!letter && !digit && c != '-' && c != '.') {
				return false;
			}
		}
		return true;
	}

	private static boolean isValidConfigSubsection(String text) {
		if (text.length() < 2 || text.charAt(0) != '"') {
			return false;
		}
		int i = 1;
		while (i < text.length()) {
			char c = text.charAt(i);
			if (c == '\\') {
				if (i + 1 >= text.length()) {
					return false;
				}
				if (text.charAt(i + 1) == '\n') {
					return false;
				}
				i += 2;
				continue;
			}
			if (c == '"') {
				return i == text.length() - 1;
			}
			if (c == '\n') {
				return false;
			}
			i++;
		}
		return false;
	}

	private static int skipConfigComment(String config, int from) {
		int i = from;
		while (i < config.length() && config.charAt(i) != '\n') {
			i++;
		}
		return i;
	}

	private static int skipConfigLine(String config, int from) {
		int i = from;
		while (i < config.length() && config.charAt(i) != '\n' && config.charAt(i) != '\r') {
			i++;
		}
		return i;
	}

	private static int indexOfConfigWhitespace(String text) {
		for (int i = 0; i < text.length(); i++) {
			if (Character.isWhitespace(text.charAt(i))) {
				return i;
			}
		}
		return -1;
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

	private static void requireCheckpointMetaFile(Path path) {
		if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
				&& (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))) {
			throw new IllegalArgumentException("The file " + META_DIR_NAME + "/" + path.getFileName()
					+ " in the world's .git is not a normal file; the checkpoint mod does not touch it.");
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
			String current = "";
			if (Files.exists(exclude, LinkOption.NOFOLLOW_LINKS)) {
				String existing = readBoundedString(exclude, MAX_CONFIG_BYTES);
				current = existing == null ? "" : existing;
			}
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
		boolean mayOwnIndexLock = commandUsesIndexLock(args);
		Path indexLock = dotGit.resolve(META_DIR_NAME).resolve(CHECKPOINT_INDEX_FILE + ".lock");
		if (Files.isDirectory(dotGit, LinkOption.NOFOLLOW_LINKS) && commandUsesIndexFile(args)) {
			ensureCheckpointMetaDirectory(dotGit);
		}
		boolean hadIndexLock = Files.exists(indexLock, LinkOption.NOFOLLOW_LINKS);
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
			// Keep read-only git commands from taking optional index locks.
			builder.environment().put("GIT_OPTIONAL_LOCKS", "0");
			if (Files.isDirectory(dotGit, LinkOption.NOFOLLOW_LINKS)) {
				builder.environment().put("GIT_INDEX_FILE", checkpointIndexFile(dotGit).toString());
			}
			builder.environment().put("GIT_CONFIG_GLOBAL", EMPTY_CONFIG_FILE.toString());
			Process process = builder.start();
			process.getOutputStream().close();

			ByteArrayOutputStream stdout = new ByteArrayOutputStream();
			ByteArrayOutputStream stderr = new ByteArrayOutputStream();
			Thread stdoutReader = Thread.ofVirtual().start(() -> copy(process.getInputStream(), stdout));
			Thread stderrReader = Thread.ofVirtual().start(() -> copy(process.getErrorStream(), stderr));

			if (!process.waitFor(gitTimeoutSeconds, TimeUnit.SECONDS)) {
				boolean allDead = killProcessTree(process);
				if (allDead && mayOwnIndexLock && !hadIndexLock) {
					removeIndexLockLeftByTimeout(indexLock);
				}
				throw new GitException("Git took too long to respond and was interrupted. "
						+ "Close the game; if a .git/checkpoint-meta/index.lock file is left in the world folder, delete it and try again.");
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

	static boolean commandUsesIndexLock(String... args) {
		if (args.length == 0) {
			return false;
		}
		return switch (args[0]) {
			case "add", "commit", "read-tree" -> true;
			default -> false;
		};
	}

	static boolean commandUsesIndexFile(String... args) {
		if (args.length == 0) {
			return false;
		}
		return switch (args[0]) {
			case "add", "commit", "read-tree", "diff", "clean" -> true;
			default -> false;
		};
	}

	private static Path checkpointIndexFile(Path dotGit) {
		return dotGit.resolve(META_DIR_NAME).resolve(CHECKPOINT_INDEX_FILE);
	}

	@FunctionalInterface
	interface DirectoryCreator {
		void create(Path directory) throws IOException;
	}

	private static void ensureCheckpointMetaDirectory(Path dotGit) {
		Path meta = dotGit.resolve(META_DIR_NAME);
		if (Files.exists(meta, LinkOption.NOFOLLOW_LINKS)) {
			if (Files.isSymbolicLink(meta) || !Files.isDirectory(meta, LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata folder is not a normal directory; the checkpoint mod does not touch it.");
			}
			return;
		}
		try {
			Files.createDirectory(meta);
		} catch (FileAlreadyExistsException e) {
			if (Files.isSymbolicLink(meta) || !Files.isDirectory(meta, LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException(
						"The checkpoint timeline metadata folder is not a normal directory; the checkpoint mod does not touch it.");
			}
		} catch (IOException e) {
			throw new GitException("Could not prepare the world's Git repository: " + e.getMessage(), e);
		}
	}

	/**
	 * Kills the git process and its known descendants, best effort. The kill loop has its own
	 * 5 s cap for re-enumerating descendants; the wait phase shares a single 5 s deadline
	 * between the process and each descendant. Returns whether the process and every known
	 * descendant were observed dead, so the caller only removes checkpoint-meta/index.lock when safe.
	 */
	private static boolean killProcessTree(Process process) throws InterruptedException {
		long killDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		List<ProcessHandle> descendants = new ArrayList<>(process.descendants().toList());
		process.destroyForcibly();
		Set<ProcessHandle> seen = new HashSet<>();
		for (int i = 0; i < descendants.size(); i++) {
			ProcessHandle descendant = descendants.get(i);
			if (!seen.add(descendant)) {
				continue;
			}
			if (System.nanoTime() < killDeadline) {
				descendants.addAll(descendant.descendants().toList());
			}
			descendant.destroyForcibly();
		}
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		// The waitFor result is ignored on purpose; isAlive() below decides allDead.
		process.waitFor(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
		boolean allDead = !process.isAlive();
		for (ProcessHandle descendant : seen) {
			long remaining = deadline - System.nanoTime();
			if (remaining > 0) {
				try {
					descendant.onExit().get(remaining, TimeUnit.NANOSECONDS);
				} catch (ExecutionException | TimeoutException ignored) {
				}
			}
			if (descendant.isAlive()) {
				allDead = false;
			}
		}
		return allDead;
	}

	private static void removeIndexLockLeftByTimeout(Path indexLock) {
		try {
			if (Files.isRegularFile(indexLock, LinkOption.NOFOLLOW_LINKS)) {
				Files.deleteIfExists(indexLock);
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not remove checkpoint-meta/index.lock left by the timed-out git process", e);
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
