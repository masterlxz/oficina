package dev.masterlxz.oficina.checkpoint;

import dev.masterlxz.oficina.checkpoint.client.CheckpointColors;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckpointColorsTest {
	private static final Pattern CSS_COLOR = Pattern.compile("--([a-z0-9-]+):\\s*#([0-9a-fA-F]{6});");

	@Test
	void allTextColorsAreOpaque() {
		List<Integer> colors = List.of(
				CheckpointColors.WHITE, CheckpointColors.GRAY, CheckpointColors.DARK_GRAY,
				CheckpointColors.RED, CheckpointColors.YELLOW, CheckpointColors.GREEN);
		for (int color : colors) {
			assertEquals(0xFF, color >>> 24, "color without alpha would be invisible in GuiGraphicsExtractor: " + Integer.toHexString(color));
			assertTrue((color & 0xFFFFFF) != 0);
		}
	}

	@Test
	void timelineFillColorsHaveVisibleAlpha() {
		List<Integer> colors = List.of(
				CheckpointColors.CARD, CheckpointColors.CARD_HOVER, CheckpointColors.CARD_SELECTED,
				CheckpointColors.CARD_BORDER, CheckpointColors.CARD_BORDER_SELECTED, CheckpointColors.CARD_BORDER_CURRENT,
				CheckpointColors.TIMELINE_LINE, CheckpointColors.NODE,
				CheckpointColors.NODE_CURRENT, CheckpointColors.NODE_SELECTED);
		for (int color : colors) {
			assertTrue((color >>> 24) != 0, "fill color must have alpha: " + Integer.toHexString(color));
		}
	}

	@Test
	void currentBorderIsOpaqueAndDistinctFromOtherBorders() {
		assertEquals(0xFF, CheckpointColors.CARD_BORDER_CURRENT >>> 24);
		assertNotEquals(CheckpointColors.CARD_BORDER_CURRENT, CheckpointColors.CARD_BORDER);
		assertNotEquals(CheckpointColors.CARD_BORDER_CURRENT, CheckpointColors.CARD_BORDER_SELECTED);
	}

	@Test
	void paletteMatchesSiteStylesheet() throws IOException {
		Map<String, Integer> css = siteColors();

		assertOpaqueFromCss(css, "paper", CheckpointColors.WHITE);
		assertOpaqueFromCss(css, "muted", CheckpointColors.GRAY);
		assertOpaqueFromCss(css, "danger", CheckpointColors.RED);
		assertOpaqueFromCss(css, "node", CheckpointColors.YELLOW);
		assertOpaqueFromCss(css, "current", CheckpointColors.GREEN);
		assertOpaqueFromCss(css, "brass", CheckpointColors.BRASS);
		assertOpaqueFromCss(css, "line", CheckpointColors.CARD_BORDER);
		assertOpaqueFromCss(css, "line", CheckpointColors.TIMELINE_LINE);
		assertOpaqueFromCss(css, "select", CheckpointColors.CARD_BORDER_SELECTED);
		assertOpaqueFromCss(css, "current", CheckpointColors.CARD_BORDER_CURRENT);
		assertOpaqueFromCss(css, "brass", CheckpointColors.NODE);
		assertOpaqueFromCss(css, "current", CheckpointColors.NODE_CURRENT);
		assertOpaqueFromCss(css, "node", CheckpointColors.NODE_SELECTED);
		assertTranslucentFromCss(css, "panel", CheckpointColors.CARD);
		assertTranslucentFromCss(css, "panel-2", CheckpointColors.CARD_HOVER);
	}

	@Test
	void derivedColorsKeepTextReadableAndFillsDistinct() {
		assertEquals(0xFF, CheckpointColors.BRASS >>> 24);
		assertEquals(0xFF, CheckpointColors.DARK_GRAY >>> 24);
		assertNotEquals(CheckpointColors.GRAY, CheckpointColors.DARK_GRAY);
		assertEquals(0xDD, CheckpointColors.CARD >>> 24);
		assertEquals(0xDD, CheckpointColors.CARD_HOVER >>> 24);
		assertEquals(0xDD, CheckpointColors.CARD_SELECTED >>> 24);
		assertNotEquals(CheckpointColors.CARD, CheckpointColors.CARD_HOVER);
		assertNotEquals(CheckpointColors.CARD, CheckpointColors.CARD_SELECTED);
		assertNotEquals(CheckpointColors.CARD_HOVER, CheckpointColors.CARD_SELECTED);
		int selected = CheckpointColors.CARD_SELECTED;
		int red = (selected >>> 16) & 0xFF;
		int green = (selected >>> 8) & 0xFF;
		int blue = selected & 0xFF;
		assertTrue(blue > red && blue > green, "selected fill should carry the select accent: " + Integer.toHexString(selected));
	}

	private static void assertOpaqueFromCss(Map<String, Integer> css, String name, int actual) {
		Integer expected = css.get(name);
		assertTrue(expected != null, "missing CSS variable --" + name + " in site/style.css");
		assertEquals(0xFF, actual >>> 24, name + " must be opaque: " + Integer.toHexString(actual));
		assertEquals(expected & 0xFFFFFF, actual & 0xFFFFFF,
				"--" + name + " of site/style.css does not match " + Integer.toHexString(actual));
	}

	private static void assertTranslucentFromCss(Map<String, Integer> css, String name, int actual) {
		Integer expected = css.get(name);
		assertTrue(expected != null, "missing CSS variable --" + name + " in site/style.css");
		int alpha = actual >>> 24;
		assertTrue(alpha > 0 && alpha < 0xFF, name + " fill must keep its alpha: " + Integer.toHexString(actual));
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
