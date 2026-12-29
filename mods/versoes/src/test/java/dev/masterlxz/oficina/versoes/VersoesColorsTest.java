package dev.masterlxz.oficina.versoes;

import dev.masterlxz.oficina.versoes.client.VersoesColors;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersoesColorsTest {
	@Test
	void allTextColorsAreOpaque() {
		List<Integer> colors = List.of(
				VersoesColors.WHITE, VersoesColors.GRAY, VersoesColors.DARK_GRAY,
				VersoesColors.RED, VersoesColors.YELLOW, VersoesColors.GREEN);
		for (int color : colors) {
			assertEquals(0xFF, color >>> 24, "cor sem alfa ficaria invisivel no GuiGraphicsExtractor: " + Integer.toHexString(color));
			assertTrue((color & 0xFFFFFF) != 0);
		}
	}
}
