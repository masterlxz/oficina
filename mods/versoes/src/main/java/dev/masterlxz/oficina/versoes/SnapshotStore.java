package dev.masterlxz.oficina.versoes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Versiona uma pasta de mundo com o git do sistema: cada versão é um commit
 * linear, sem branches, com o nome escolhido como mensagem.
 */
public final class SnapshotStore {
	static final String IDENTITY_NAME = "oficina-versoes";
	static final String IDENTITY_EMAIL = "versoes@localhost";
	static final int MAX_NAME_LENGTH = 200;
	private static final long GIT_TIMEOUT_SECONDS = 120;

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
		String cleanName = validateName(name);
		ensureInitialized();

		run("add", "-A");
		GitResult diff = runAllowFailure("diff", "--cached", "--quiet");
		if (diff.exitCode() == 0) {
			return Optional.empty();
		}
		if (diff.exitCode() != 1) {
			throw failure("diff", diff);
		}

		run("commit", "-m", cleanName);
		return Optional.of(run("rev-parse", "HEAD").stdout().strip());
	}

	/** Lista as versões guardadas, da mais nova para a mais antiga. */
	public List<Snapshot> listSnapshots() {
		if (!Files.isDirectory(worldDir.resolve(".git"))) {
			return List.of();
		}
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

	private static String validateName(String name) {
		if (name == null) {
			throw new IllegalArgumentException("O nome da versão não pode ficar vazio.");
		}
		String cleanName = name.strip();
		if (cleanName.isEmpty()) {
			throw new IllegalArgumentException("O nome da versão não pode ficar vazio.");
		}
		if (cleanName.indexOf('\n') >= 0 || cleanName.indexOf('\r') >= 0) {
			throw new IllegalArgumentException("O nome da versão deve ter só uma linha.");
		}
		if (cleanName.length() > MAX_NAME_LENGTH) {
			throw new IllegalArgumentException("O nome da versão pode ter no máximo " + MAX_NAME_LENGTH + " caracteres.");
		}
		return cleanName;
	}

	private void ensureInitialized() {
		if (!Files.isDirectory(worldDir)) {
			throw new IllegalArgumentException("A pasta do mundo não existe.");
		}
		if (!Files.isDirectory(worldDir.resolve(".git"))) {
			run("init", "-b", "main");
		}
		run("config", "--local", "user.name", IDENTITY_NAME);
		run("config", "--local", "user.email", IDENTITY_EMAIL);
		run("config", "--local", "commit.gpgsign", "false");
		run("config", "--local", "core.autocrlf", "false");
		run("config", "--local", "core.filemode", "false");
		excludeSessionLock();
	}

	private void excludeSessionLock() {
		Path exclude = worldDir.resolve(".git").resolve("info").resolve("exclude");
		try {
			Files.createDirectories(exclude.getParent());
			String current = Files.exists(exclude) ? Files.readString(exclude, StandardCharsets.UTF_8) : "";
			if (current.lines().anyMatch("session.lock"::equals)) {
				return;
			}
			String updated = current.isEmpty() || current.endsWith("\n") ? current : current + "\n";
			Files.writeString(exclude, updated + "session.lock\n", StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new GitException("Não consegui configurar o .git/info/exclude.", e);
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
		List<String> command = new ArrayList<>();
		command.add("git");
		command.addAll(List.of(args));
		try {
			ProcessBuilder builder = new ProcessBuilder(command);
			builder.directory(worldDir.toFile());
			Process process = builder.start();
			process.getOutputStream().close();

			ByteArrayOutputStream stdout = new ByteArrayOutputStream();
			ByteArrayOutputStream stderr = new ByteArrayOutputStream();
			Thread stdoutReader = Thread.ofVirtual().start(() -> copy(process.getInputStream(), stdout));
			Thread stderrReader = Thread.ofVirtual().start(() -> copy(process.getErrorStream(), stderr));

			if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				process.waitFor(5, TimeUnit.SECONDS);
				throw new GitException("O git demorou demais para responder.");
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

	private static void copy(java.io.InputStream in, ByteArrayOutputStream out) {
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

	private record GitResult(int exitCode, String stdout, String stderr) {
	}
}
