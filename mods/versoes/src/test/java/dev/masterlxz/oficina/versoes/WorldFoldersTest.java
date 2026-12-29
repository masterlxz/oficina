package dev.masterlxz.oficina.versoes;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldFoldersTest {
	@TempDir
	Path root;
	Path savesDir;

	@BeforeEach
	void setUp() throws Exception {
		savesDir = Files.createDirectories(root.resolve("saves"));
	}

	@Test
	void listsOnlyDirectoriesWithLevelDatSortedByName() throws Exception {
		Files.createDirectories(savesDir.resolve("Zeta").resolve("region"));
		Files.writeString(savesDir.resolve("Zeta").resolve("level.dat"), "z");
		Files.createDirectories(savesDir.resolve("alfa"));
		Files.writeString(savesDir.resolve("alfa").resolve("level.dat"), "a");
		Files.createDirectories(savesDir.resolve("sem-level"));
		Files.writeString(savesDir.resolve("arquivo.txt"), "nao e pasta");

		List<WorldFolders.World> worlds = WorldFolders.list(savesDir);

		assertEquals(List.of("alfa", "Zeta"), worlds.stream().map(WorldFolders.World::name).toList());
		assertEquals(savesDir.resolve("alfa").toAbsolutePath().normalize(), worlds.get(0).path());
	}

	@Test
	void ignoresSymlinkedWorldAndSymlinkedLevelDat() throws Exception {
		Path real = Files.createDirectories(root.resolve("mundo-real"));
		Files.writeString(real.resolve("level.dat"), "real");
		Files.createSymbolicLink(savesDir.resolve("atalho"), real);

		Path normal = Files.createDirectories(savesDir.resolve("normal"));
		Files.createSymbolicLink(normal.resolve("level.dat"), real.resolve("level.dat"));

		assertTrue(WorldFolders.list(savesDir).isEmpty());
	}

	@Test
	void missingSavesDirReturnsEmpty() throws Exception {
		assertTrue(WorldFolders.list(savesDir.resolve("nao-existe")).isEmpty());
	}
}
