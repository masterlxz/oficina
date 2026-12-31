package dev.masterlxz.oficina.checkpoint;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RemoteScreenshotTest {
	@Test
	void accepts320x180PngWithinLimits() {
		RemoteScreenshot.validate(png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, "pixels"));
	}

	@Test
	void rejectsNullOrInvalidOrWrongSizeOrOversizedPng() {
		IllegalArgumentException notPng = assertThrows(IllegalArgumentException.class,
				() -> RemoteScreenshot.validate(new byte[] {1, 2, 3}));
		assertEquals("The checkpoint screenshot is not a valid PNG image.", notPng.getMessage());
		IllegalArgumentException nullPng = assertThrows(IllegalArgumentException.class,
				() -> RemoteScreenshot.validate(null));
		assertEquals("The checkpoint screenshot is not a valid PNG image.", nullPng.getMessage());
		assertThrows(IllegalArgumentException.class, () -> RemoteScreenshot.validate(new byte[0]));

		IllegalArgumentException wide = assertThrows(IllegalArgumentException.class,
				() -> RemoteScreenshot.validate(png(RemoteScreenshot.WIDTH + 1, RemoteScreenshot.HEIGHT, "x")));
		assertEquals("The checkpoint screenshot is too big.", wide.getMessage());
		assertThrows(IllegalArgumentException.class,
				() -> RemoteScreenshot.validate(png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT + 1, "x")));
		assertThrows(IllegalArgumentException.class,
				() -> RemoteScreenshot.validate(png(160, 90, "x")));

		IllegalArgumentException tooBig = assertThrows(IllegalArgumentException.class,
				() -> RemoteScreenshot.validate(new byte[RemoteScreenshot.MAX_BYTES + 1]));
		assertEquals("The checkpoint screenshot is too big.", tooBig.getMessage());
		assertThrows(IllegalArgumentException.class,
				() -> RemoteScreenshot.validate(png(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT,
						"x".repeat(RemoteScreenshot.MAX_BYTES))));
	}

	private static byte[] png(int width, int height, String payload) {
		byte[] data = payload.getBytes(StandardCharsets.UTF_8);
		byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
		byte[] png = new byte[signature.length + 25 + data.length + 12];
		System.arraycopy(signature, 0, png, 0, signature.length);
		writeInt(png, 8, 13);
		png[12] = 'I';
		png[13] = 'H';
		png[14] = 'D';
		png[15] = 'R';
		writeInt(png, 16, width);
		writeInt(png, 20, height);
		png[24] = 8;
		png[25] = 2;
		CRC32 crc = new CRC32();
		crc.update(png, 12, 17);
		writeInt(png, 29, (int) crc.getValue());
		System.arraycopy(data, 0, png, 33, data.length);
		int iend = 33 + data.length;
		png[iend + 4] = 'I';
		png[iend + 5] = 'E';
		png[iend + 6] = 'N';
		png[iend + 7] = 'D';
		writeInt(png, iend + 8, 0xAE426082);
		return png;
	}

	private static void writeInt(byte[] data, int offset, int value) {
		data[offset] = (byte) (value >>> 24);
		data[offset + 1] = (byte) (value >>> 16);
		data[offset + 2] = (byte) (value >>> 8);
		data[offset + 3] = (byte) value;
	}
}
