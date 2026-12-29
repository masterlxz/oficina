package dev.masterlxz.oficina.versoes;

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
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Versiona uma pasta de mundo com o git do sistema: cada versão é um commit
 * linear, sem branches, com o nome escolhido como mensagem.
 */
public final class SnapshotStore {
	public static final int MAX_NAME_LENGTH = 200;
	static final String IDENTITY_NAME = "oficina-versoes";
	static final String IDENTITY_EMAIL = "versoes@localhost";
	static final String MARKER_NAME = "versoes-oficina";
	static final String MARKER_CONTENT = "oficina-versoes\n";
	private static final String BACKUP_PREFIX = "Antes de voltar para ";
	private static final String RESTORE_PREFIX = "Volta para: ";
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
	private static final List<String> GIT_ENV_TO_CLEAR = List.of(
			"GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY",
			"GIT_ALTERNATE_OBJECT_DIRECTORIES", "GIT_COMMON_DIR", "GIT_NAMESPACE",
			"GIT_CEILING_DIRECTORIES", "GIT_CONFIG", "GIT_CONFIG_GLOBAL", "GIT_CONFIG_SYSTEM",
			"GIT_CONFIG_COUNT", "GIT_CONFIG_NOSYSTEM", "GIT_TEMPLATE_DIR");

	private final Path worldDir;

	public SnapshotStore(Path worldDir) {
		this.worldDir = worldDir.toAbsolutePath().normalize();
	}

	/**
	 * Guarda uma versão do mundo com o nome dado. Na primeira vez, cria o
	 * repositório dentro da pasta do mundo. Retorna o hash do commit, ou
	 * vazio quando nada mudou desde a última versão.
	 */
	public Optional<String> saveSnapshot(String name) {
		return saveSnapshotInternal(name);
	}

	/**
	 * Como {@link #saveSnapshot(String)}, mas para quando o mundo está fechado
	 * (tela inicial): recusa se outra instância estiver com o session.lock preso.
	 */
	public Optional<String> saveSnapshotWithWorldClosed(String name) {
		try (WorldLock ignored = lockWorldClosed()) {
			return saveSnapshotInternal(name);
		}
	}

	private Optional<String> saveSnapshotInternal(String name) {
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
	 * Volta o mundo para a versão escolhida pelo nome ou pelo começo do hash.
	 * Antes de mexer nos arquivos, guarda o estado atual (se houver mudança) como
	 * uma versão de segurança; depois aplica a versão antiga e registra isso
	 * como uma versão nova, sem apagar o histórico. Mantém o session.lock preso
	 * durante toda a operação, então recusa se outra instância estiver com o
	 * mundo aberto.
	 */
	public RestoreResult restoreSnapshot(String nameOrHash) {
		try (WorldLock ignored = lockWorldClosed()) {
			List<Snapshot> snapshots = listSnapshots();
			Snapshot target = resolve(snapshots, nameOrHash);

			String backupName = prefixedMessage(BACKUP_PREFIX, target.message());
			Optional<String> backupHash = saveSnapshotInternal(backupName);
			String currentHead = run("rev-parse", "HEAD").stdout().strip();
			try {
				run("read-tree", "--reset", "-u", target.hash());
			} catch (RuntimeException e) {
				rollbackAfterFailedRestore(currentHead, e,
						"Não consegui aplicar a versão \"" + target.message() + "\"; o mundo ficou como estava antes da tentativa.");
				throw e;
			}

			GitResult diff = runAllowFailure("diff", "--cached", "--quiet", "HEAD");
			if (diff.exitCode() == 0) {
				return new RestoreResult(target, backupHash, Optional.empty(), true, backupName);
			}
			if (diff.exitCode() != 1) {
				GitException diffFailure = failure("diff", diff);
				rollbackAfterFailedRestore(currentHead, diffFailure,
						"Não consegui conferir a volta para \"" + target.message()
								+ "\"; o mundo ficou como estava antes da tentativa.");
				throw diffFailure;
			}

			try {
				run("commit", "--no-verify", "-m", prefixedMessage(RESTORE_PREFIX, target.message()));
			} catch (RuntimeException e) {
				rollbackAfterFailedRestore(currentHead, e,
						"Não consegui registrar a volta para \"" + target.message()
								+ "\"; o mundo ficou como estava antes da tentativa.");
				throw e;
			}
			String restoredHash = run("rev-parse", "HEAD").stdout().strip();
			return new RestoreResult(target, backupHash, Optional.of(restoredHash), false, backupName);
		}
	}

	private void rollbackAfterFailedRestore(String currentHead, RuntimeException failure, String message) {
		try {
			run("read-tree", "--reset", "-u", currentHead);
		} catch (RuntimeException rollbackFailure) {
			failure.addSuppressed(rollbackFailure);
			throw new GitException("Não consegui terminar a volta e também não consegui restaurar o estado anterior. "
					+ "Confira a pasta do mundo antes de abrir o jogo; a versão de segurança está no histórico.", failure);
		}
		throw new GitException(message, failure);
	}

	private static Snapshot resolve(List<Snapshot> snapshots, String nameOrHash) {
		String query = nameOrHash == null ? "" : nameOrHash.strip();
		if (query.isEmpty()) {
			throw new IllegalArgumentException("Escolha o nome ou o começo do código de uma versão.");
		}
		if (snapshots.isEmpty()) {
			throw new IllegalArgumentException("Ainda não há nenhuma versão guardada neste mundo.");
		}
		String normalized = query.toLowerCase(Locale.ROOT);
		for (Snapshot snapshot : snapshots) {
			if (snapshot.message().strip().toLowerCase(Locale.ROOT).equals(normalized)) {
				return snapshot;
			}
		}
		boolean looksLikeHash = query.length() >= 4
				&& query.chars().allMatch(ch -> Character.digit(ch, 16) >= 0);
		if (looksLikeHash) {
			List<Snapshot> matches = snapshots.stream()
					.filter(snapshot -> snapshot.hash().toLowerCase(Locale.ROOT).startsWith(normalized))
					.toList();
			if (matches.size() == 1) {
				return matches.get(0);
			}
			if (matches.size() > 1) {
				throw new IllegalArgumentException("Mais de uma versão começa com \"" + query
						+ "\". Use mais caracteres do código ou o nome da versão.");
			}
		}
		throw new IllegalArgumentException("Não achei a versão \"" + query + "\". Confira a lista de versões.");
	}

	/** Lista as versões guardadas, da mais nova para a mais antiga. */
	public List<Snapshot> listSnapshots() {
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
		List<Snapshot> snapshots = new ArrayList<>();
		for (String line : log.stdout().lines().toList()) {
			String[] parts = line.split("\u001f", 3);
			if (parts.length != 3) {
				throw new GitException("O git devolveu um histórico em formato inesperado.");
			}
			snapshots.add(new Snapshot(parts[0], parts[1], parts[2]));
		}
		return List.copyOf(snapshots);
	}

	public static String validateName(String name) {
		if (name == null) {
			throw new IllegalArgumentException("O nome da versão não pode ficar vazio.");
		}
		String cleanName = name.strip();
		if (cleanName.isEmpty()) {
			throw new IllegalArgumentException("O nome da versão não pode ficar vazio.");
		}
		if (cleanName.chars().anyMatch(Character::isISOControl)) {
			throw new IllegalArgumentException("O nome da versão deve ter só uma linha, sem caracteres de controle.");
		}
		if (cleanName.length() > MAX_NAME_LENGTH) {
			throw new IllegalArgumentException("O nome da versão pode ter no máximo " + MAX_NAME_LENGTH + " caracteres.");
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
			throw new IllegalArgumentException("A pasta do mundo não existe.");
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
	 * Confere que o .git é um diretório comum criado pelo mod (marcador, sem
	 * symlinks em nenhum nível, info/attributes ausente, hooks internos vazios)
	 * e regrava o config num conteúdo canônico mínimo antes de qualquer comando
	 * git. Assim um config hostil (inclusive com BOM) não chega ao git.
	 */
	private void validateAndSanitizeOwnRepo(Path dotGit) {
		if (Files.isSymbolicLink(dotGit) || !Files.isDirectory(dotGit, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("A pasta .git do mundo não é um diretório comum; o mod versoes não mexe nela.");
		}
		Path marker = dotGit.resolve(MARKER_NAME);
		try {
			if (Files.isSymbolicLink(marker)
					|| !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
					|| !MARKER_CONTENT.equals(Files.readString(marker, StandardCharsets.UTF_8))) {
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
			requireOptionalCommonFile(dotGit.resolve("versoes-empty-config"));
			if (Files.exists(dotGit.resolve("info").resolve("attributes"), LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException("O repositório Git do mundo tem .git/info/attributes, que o mod versoes não usa; apague esse arquivo.");
			}
			if (Files.exists(dotGit.resolve("config.worktree"), LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException("O repositório Git do mundo tem .git/config.worktree; o mod versoes não usa esse arquivo.");
			}
			if (Files.exists(dotGit.resolve("objects").resolve("info").resolve("alternates"), LinkOption.NOFOLLOW_LINKS)) {
				throw new IllegalArgumentException("O repositório Git do mundo tem objects/info/alternates; o mod versoes não usa esse arquivo.");
			}
			Path hooks = dotGit.resolve("versoes-hooks");
			if (Files.exists(hooks, LinkOption.NOFOLLOW_LINKS)) {
				if (Files.isSymbolicLink(hooks) || !Files.isDirectory(hooks, LinkOption.NOFOLLOW_LINKS)
						|| !directoryIsEmpty(hooks)) {
					throw new IllegalArgumentException("O .git/versoes-hooks do mundo não é um diretório vazio do mod; o mod versoes não mexe nele.");
				}
			}
			Path attributes = dotGit.resolve("versoes-empty-attributes");
			if (Files.exists(attributes, LinkOption.NOFOLLOW_LINKS)
					&& (Files.isSymbolicLink(attributes) || !Files.isRegularFile(attributes, LinkOption.NOFOLLOW_LINKS))) {
				throw new IllegalArgumentException("O .git/versoes-empty-attributes do mundo não é um arquivo comum; o mod versoes não mexe nele.");
			}
			Path config = dotGit.resolve("config");
			String currentConfig = Files.readString(config, StandardCharsets.UTF_8);
			if (!CANONICAL_CONFIG.equals(currentConfig)) {
				Files.writeString(config, CANONICAL_CONFIG, StandardCharsets.UTF_8,
						StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
						StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
			}
		} catch (IOException e) {
			throw new GitException("Não consegui validar o repositório Git do mundo: " + e.getMessage(), e);
		}
	}

	private static void requireCommonDir(Path path) {
		if (Files.isSymbolicLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("A pasta " + path.getFileName() + " do .git do mundo não é um diretório comum; o mod versoes não mexe nela.");
		}
	}

	private static void requireCommonFile(Path path) {
		if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("O arquivo " + path.getFileName() + " do .git do mundo não é um arquivo comum; o mod versoes não mexe nele.");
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
					throw new IllegalArgumentException("O .git do mundo tem um symlink (" + root.relativize(file)
							+ "); o mod versoes não mexe nele.");
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
				if (Files.isSymbolicLink(dir)) {
					throw new IllegalArgumentException("O .git do mundo tem um diretório symlink (" + root.relativize(dir)
							+ "); o mod versoes não mexe nele.");
				}
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static IllegalArgumentException repoNotOurs() {
		return new IllegalArgumentException(
				"A pasta do mundo já tem um repositório Git que não foi criado pelo mod versoes. "
						+ "Mova ou apague a pasta .git para o mod criar o dele (ou use outro mundo).");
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
			throw new GitException("Não consegui preparar o repositório Git do mundo: " + e.getMessage(), e);
		}
	}

	private void ensureHelperFiles(Path dotGit) {
		try {
			Path hooks = dotGit.resolve("versoes-hooks");
			if (Files.exists(hooks, LinkOption.NOFOLLOW_LINKS)) {
				if (Files.isSymbolicLink(hooks) || !Files.isDirectory(hooks, LinkOption.NOFOLLOW_LINKS)
						|| !directoryIsEmpty(hooks)) {
					throw new IllegalArgumentException("O .git/versoes-hooks do mundo não é um diretório vazio do mod; o mod versoes não mexe nele.");
				}
			} else {
				Files.createDirectory(hooks);
			}
			Path attributes = dotGit.resolve("versoes-empty-attributes");
			Files.writeString(attributes, "", StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE,
					LinkOption.NOFOLLOW_LINKS);
			Path emptyConfig = dotGit.resolve("versoes-empty-config");
			if (Files.exists(emptyConfig, LinkOption.NOFOLLOW_LINKS)
					&& (Files.isSymbolicLink(emptyConfig) || !Files.isRegularFile(emptyConfig, LinkOption.NOFOLLOW_LINKS))) {
				throw new IllegalArgumentException("O .git/versoes-empty-config do mundo não é um arquivo comum; o mod versoes não mexe nele.");
			}
			Files.writeString(emptyConfig, "", StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE,
					LinkOption.NOFOLLOW_LINKS);
		} catch (IOException e) {
			throw new GitException("Não consegui preparar os arquivos internos do repositório do mundo: " + e.getMessage(), e);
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
			throw new GitException("Não consegui configurar o .git/info/exclude.", e);
		}
	}

	private WorldLock lockWorldClosed() {
		Path lockPath = worldDir.resolve("session.lock");
		if (!Files.exists(lockPath, LinkOption.NOFOLLOW_LINKS)) {
			return new WorldLock(null, null);
		}
		if (Files.isSymbolicLink(lockPath) || !Files.isRegularFile(lockPath, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException("O session.lock do mundo não é um arquivo comum; não vou mexer no mundo assim.");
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
						"O mundo parece estar aberto em outro lugar. Feche o mundo (ou o jogo) antes de guardar ou voltar uma versão.");
			}
			if (lock == null) {
				channel.close();
				throw new IllegalArgumentException(
						"O mundo parece estar aberto em outro lugar. Feche o mundo (ou o jogo) antes de guardar ou voltar uma versão.");
			}
			return new WorldLock(channel, lock);
		} catch (IOException e) {
			if (channel != null) {
				try {
					channel.close();
				} catch (IOException ignored) {
				}
			}
			throw new IllegalArgumentException("Não consegui conferir se o mundo está fechado (session.lock): " + e.getMessage());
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
		addConfig(command, "core.hooksPath", dotGit.resolve("versoes-hooks").toString());
		addConfig(command, "core.worktree", worldDir.toString());
		addConfig(command, "core.fsmonitor", "false");
		addConfig(command, "core.excludesFile", dotGit.resolve("info").resolve("exclude").toString());
		addConfig(command, "core.attributesFile", dotGit.resolve("versoes-empty-attributes").toString());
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
			builder.environment().put("GIT_CONFIG_GLOBAL", dotGit.resolve("versoes-empty-config").toString());
			Process process = builder.start();
			process.getOutputStream().close();

			ByteArrayOutputStream stdout = new ByteArrayOutputStream();
			ByteArrayOutputStream stderr = new ByteArrayOutputStream();
			Thread stdoutReader = Thread.ofVirtual().start(() -> copy(process.getInputStream(), stdout));
			Thread stderrReader = Thread.ofVirtual().start(() -> copy(process.getErrorStream(), stderr));

			if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				process.waitFor(5, TimeUnit.SECONDS);
				throw new GitException("O git demorou demais para responder e foi interrompido. "
						+ "Feche o jogo; se ficou um arquivo .git/index.lock na pasta do mundo, apague-o e tente de novo.");
			}
			stdoutReader.join(5_000);
			stderrReader.join(5_000);
			return new GitResult(
					process.exitValue(),
					stdout.toString(StandardCharsets.UTF_8),
					stderr.toString(StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new GitException("Não consegui executar o git. Ele está instalado?", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new GitException("Interrompido ao executar o git.", e);
		}
	}

	private static void addConfig(List<String> command, String key, String value) {
		command.add("-c");
		command.add(key + "=" + value);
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
		throw new GitException("Não achei o git no PATH. Instale o git para o mod versoes guardar versões.");
	}

	private static void copy(InputStream in, ByteArrayOutputStream out) {
		try (in) {
			in.transferTo(out);
		} catch (IOException ignored) {
			// o processo foi encerrado; o código de saída e o stderr dizem o erro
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
		return new GitException("git " + operation + " falhou (código " + result.exitCode() + ")"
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
