package dev.masterlxz.oficina.checkpoint;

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
		Files.createDirectories(savesDir.resolve("alpha"));
		Files.writeString(savesDir.resolve("alpha").resolve("level.dat"), "a");
		Files.createDirectories(savesDir.resolve("without-level"));
		Files.writeString(savesDir.resolve("file.txt"), "not a folder");

		List<WorldFolders.World> worlds = WorldFolders.list(savesDir);

		assertEquals(List.of("alpha", "Zeta"), worlds.stream().map(WorldFolders.World::name).toList());
		assertEquals(savesDir.resolve("alpha").toAbsolutePath().normalize(), worlds.get(0).path());
	}

	@Test
	void ignoresSymlinkedWorldAndSymlinkedLevelDat() throws Exception {
		Path real = Files.createDirectories(root.resolve("real-world"));
		Files.writeString(real.resolve("level.dat"), "real");
		Files.createSymbolicLink(savesDir.resolve("shortcut"), real);

		Path normal = Files.createDirectories(savesDir.resolve("normal"));
		Files.createSymbolicLink(normal.resolve("level.dat"), real.resolve("level.dat"));

		assertTrue(WorldFolders.list(savesDir).isEmpty());
	}

	@Test
	void missingSavesDirReturnsEmpty() throws Exception {
		assertTrue(WorldFolders.list(savesDir.resolve("does-not-exist")).isEmpty());
	}
}
