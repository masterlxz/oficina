package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.MinecraftTestSupport;
import dev.masterlxz.oficina.simplebutbetter.SortMode;
import dev.masterlxz.oficina.simplebutbetter.SortRequestPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mockStatic;

class SortClientTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void buttonPositionsPlaceRowsAndColumnsAtTopRight() {
		int[] positions = SortClient.buttonPositions(10, 20, 176);

		assertEquals(138, positions[0]);
		assertEquals(26, positions[1]);
		assertEquals(160, positions[2]);
		assertEquals(26, positions[3]);
	}

	@Test
	void buttonsAreTwentyPixelsWithApprovedGlyphs() {
		assertEquals(20, SortClient.BUTTON_SIZE);
		assertEquals("\u21C4", SortClient.ROWS_GLYPH);
		assertEquals("\u21C5", SortClient.COLUMNS_GLYPH);
	}

	@Test
	void clickSendsSortPayloadForEachMode() {
		try (MockedStatic<ClientPlayNetworking> networking = mockStatic(ClientPlayNetworking.class)) {
			SortClient.sendSort(SortMode.ROWS);
			SortClient.sendSort(SortMode.COLUMNS);

			networking.verify(() -> ClientPlayNetworking.send(new SortRequestPayload(SortMode.ROWS)));
			networking.verify(() -> ClientPlayNetworking.send(new SortRequestPayload(SortMode.COLUMNS)));
		}
	}
}
