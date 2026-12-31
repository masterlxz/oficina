package dev.masterlxz.oficina.simplebutbetter.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimpleButBetterColorsTest {
	private static final Pattern CSS_COLOR = Pattern.compile("--([a-z0-9-]+):\\s*#([0-9a-fA-F]{6});");

	@Test
	void paletteMatchesSiteStylesheet() throws IOException {
		Map<String, Integer> css = siteColors();

		assertOpaqueFromCss(css, "line", SimpleButBetterColors.FRAME);
		assertOpaqueFromCss(css, "brass", SimpleButBetterColors.ACCENT);
	}

	private static void assertOpaqueFromCss(Map<String, Integer> css, String name, int actual) {
		Integer expected = css.get(name);
		assertTrue(expected != null, "missing CSS variable --" + name + " in site/style.css");
		assertEquals(0xFF, actual >>> 24, name + " must be opaque: " + Integer.toHexString(actual));
		assertEquals(expected & 0xFFFFFF, actual & 0xFFFFFF,
				"--" + name + " of site/style.css does not match " + Integer.toHexString(actual));
	}

	private static Map<String, Integer> siteColors() throws IOException {
		Path cssPath = Path.of("..", "..", "site", "style.css");
		String css = Files.readString(cssPath, StandardCharsets.UTF_8);
		Map<String, Integer> colors = new HashMap<>();
		Matcher matcher = CSS_COLOR.matcher(css);
		while (matcher.find()) {
			colors.put(matcher.group(1), 0xFF000000 | Integer.parseInt(matcher.group(2), 16));
		}
		return colors;
	}
}
