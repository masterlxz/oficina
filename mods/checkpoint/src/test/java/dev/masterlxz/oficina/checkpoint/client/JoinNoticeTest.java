package dev.masterlxz.oficina.checkpoint.client;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class JoinNoticeTest {
	@Test
	void returnsTheArmedMessageOnceForTheMatchingWorldOnly() {
		JoinNotice notice = new JoinNotice();
		Path world = Path.of("saves", "world").toAbsolutePath();

		assertNull(notice.takeFor(world));
		notice.arm(world, "World is back at \"A\".");
		assertNull(notice.takeFor(null));
		assertEquals("World is back at \"A\".", notice.takeFor(world));
		assertNull(notice.takeFor(world));
	}

	@Test
	void normalizesTheWorldPath() {
		JoinNotice notice = new JoinNotice();
		Path world = Path.of("saves", "world").toAbsolutePath();
		Path sameWithDot = Path.of("saves", ".", "world").toAbsolutePath();

		notice.arm(sameWithDot, "from arm");
		assertEquals("from arm", notice.takeFor(world));

		notice.arm(world, "from take");
		assertEquals("from take", notice.takeFor(sameWithDot));
	}

	@Test
	void clearsTheMessageWhenADifferentWorldIsJoined() {
		JoinNotice notice = new JoinNotice();
		Path world = Path.of("saves", "world").toAbsolutePath();
		Path other = Path.of("saves", "other").toAbsolutePath();

		notice.arm(world, "message");
		assertNull(notice.takeFor(other));
		assertNull(notice.takeFor(world));
	}

	@Test
	void clearDropsTheArmedMessage() {
		JoinNotice notice = new JoinNotice();
		Path world = Path.of("saves", "world").toAbsolutePath();

		notice.arm(world, "message");
		notice.clear();
		assertNull(notice.takeFor(world));
	}
}
