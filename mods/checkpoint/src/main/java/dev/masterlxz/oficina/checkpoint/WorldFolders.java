package dev.masterlxz.oficina.checkpoint;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Lists the worlds (folders with a level.dat) inside the saves folder. */
public final class WorldFolders {
	public record World(String name, Path path) {
	}

	private WorldFolders() {
	}

	public static List<World> list(Path savesDir) throws IOException {
		if (!Files.isDirectory(savesDir)) {
			return List.of();
		}
		List<World> worlds = new ArrayList<>();
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(savesDir)) {
			for (Path entry : entries) {
				if (Files.isSymbolicLink(entry)) {
					continue;
				}
				if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
					continue;
				}
				Path levelDat = entry.resolve("level.dat");
				if (!Files.isRegularFile(levelDat, LinkOption.NOFOLLOW_LINKS)) {
					continue;
				}
				worlds.add(new World(entry.getFileName().toString(), entry.toAbsolutePath().normalize()));
			}
		}
		worlds.sort(Comparator.comparing(world -> world.name().toLowerCase(Locale.ROOT)));
		return List.copyOf(worlds);
	}
}
