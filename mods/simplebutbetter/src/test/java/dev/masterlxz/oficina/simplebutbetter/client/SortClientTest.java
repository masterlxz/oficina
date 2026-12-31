package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.MinecraftTestSupport;
import dev.masterlxz.oficina.simplebutbetter.SortMode;
import dev.masterlxz.oficina.simplebutbetter.SortRequestPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.Button;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

class SortClientTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void buttonPositionsPlaceBothButtonsAboveTopRightOfGui() {
		int[] positions = SortClient.buttonPositions(10, 30, 176, 320);

		assertEquals(144, positions[0]);
		assertEquals(8, positions[1]);
		assertEquals(166, positions[2]);
		assertEquals(8, positions[3]);
		assertTrue(positions[1] + SortClient.BUTTON_SIZE <= 30);
	}

	@Test
	void buttonPositionsFallBackToRightOfGuiWhenNoRoomAbove() {
		int[] positions = SortClient.buttonPositions(125, 9, 176, 426);

		assertEquals(303, positions[0]);
		assertEquals(9, positions[1]);
		assertEquals(325, positions[2]);
		assertEquals(9, positions[3]);
		assertTrue(positions[1] >= 0);
	}

	@Test
	void buttonPositionsFallBackToTopEdgeWhenNoRoomAboveOrRight() {
		int[] positions = SortClient.buttonPositions(10, 9, 176, 200);

		assertEquals(144, positions[0]);
		assertEquals(0, positions[1]);
		assertEquals(166, positions[2]);
		assertEquals(0, positions[3]);
	}

	@Test
	void buttonsAreTwentyPixelsWithApprovedGlyphs() {
		SortClient.ScreenState state = SortClient.createState();

		assertEquals("\u21C4", state.rowsButton.getMessage().getString());
		assertEquals("\u21C5", state.columnsButton.getMessage().getString());
		assertEquals(20, state.rowsButton.getWidth());
		assertEquals(20, state.rowsButton.getHeight());
		assertEquals(20, state.columnsButton.getWidth());
		assertEquals(20, state.columnsButton.getHeight());
	}

	@Test
	void rowsButtonSendsOnlyRows() throws Exception {
		SortClient.ScreenState state = SortClient.createState();
		try (MockedStatic<ClientPlayNetworking> networking = mockStatic(ClientPlayNetworking.class)) {
			press(state.rowsButton);

			networking.verify(() -> ClientPlayNetworking.send(new SortRequestPayload(SortMode.ROWS)));
			networking.verify(() -> ClientPlayNetworking.send(new SortRequestPayload(SortMode.COLUMNS)), never());
		}
	}

	@Test
	void columnsButtonSendsOnlyColumns() throws Exception {
		SortClient.ScreenState state = SortClient.createState();
		try (MockedStatic<ClientPlayNetworking> networking = mockStatic(ClientPlayNetworking.class)) {
			press(state.columnsButton);

			networking.verify(() -> ClientPlayNetworking.send(new SortRequestPayload(SortMode.COLUMNS)));
			networking.verify(() -> ClientPlayNetworking.send(new SortRequestPayload(SortMode.ROWS)), never());
		}
	}

	private static void press(Button button) throws Exception {
		for (Method method : Button.class.getMethods()) {
			if (method.getName().equals("onPress") && method.getParameterCount() == 1) {
				Object input = mock(method.getParameterTypes()[0]);
				method.invoke(button, input);
				return;
			}
		}
		throw new AssertionError("Button.onPress(InputWithModifiers) not found");
	}
}
