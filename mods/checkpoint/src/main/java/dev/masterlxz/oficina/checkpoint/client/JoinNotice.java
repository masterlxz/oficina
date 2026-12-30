package dev.masterlxz.oficina.checkpoint.client;

import java.nio.file.Path;
import java.util.Objects;

/** Keeps the result message to show in chat once the reopened world is joined. */
public final class JoinNotice {
	private Path worldDir;
	private String message;

	public void arm(Path worldDir, String message) {
		this.worldDir = worldDir == null ? null : worldDir.toAbsolutePath().normalize();
		this.message = message;
	}

	public void clear() {
		worldDir = null;
		message = null;
	}

	public String takeFor(Path joinedWorldDir) {
		if (message == null || joinedWorldDir == null) {
			return null;
		}
		Path joined = joinedWorldDir.toAbsolutePath().normalize();
		if (!Objects.equals(worldDir, joined)) {
			clear();
			return null;
		}
		String result = message;
		clear();
		return result;
	}
}
