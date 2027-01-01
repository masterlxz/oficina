package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.MinecraftTestSupport;
import dev.masterlxz.oficina.simplebutbetter.SortMode;
import dev.masterlxz.oficina.simplebutbetter.SortRequestPayload;
import dev.masterlxz.oficina.simplebutbetter.mixin.ContainerScreenAccessor;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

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

	@Test
	void updatePositionsPlacesButtonsFromAccessorAndScreenWidth() throws Exception {
		Button rows = mock(Button.class);
		Button columns = mock(Button.class);
		SortClient.ScreenState state = new SortClient.ScreenState(rows, columns);
		AbstractContainerScreen<?> screen = mock(AbstractContainerScreen.class,
				withSettings().extraInterfaces(ContainerScreenAccessor.class));
		ContainerScreenAccessor accessor = (ContainerScreenAccessor) screen;
		when(accessor.getLeftPos()).thenReturn(10);
		when(accessor.getTopPos()).thenReturn(30);
		when(accessor.getImageWidth()).thenReturn(176);
		setField(screen, "width", 320);
		invokeUpdatePositions(state, screen);
		verify(rows).setPosition(144, 8);
		verify(columns).setPosition(166, 8);

		Button rowsFallback = mock(Button.class);
		Button columnsFallback = mock(Button.class);
		SortClient.ScreenState fallbackState = new SortClient.ScreenState(rowsFallback, columnsFallback);
		AbstractContainerScreen<?> fallbackScreen = mock(AbstractContainerScreen.class,
				withSettings().extraInterfaces(ContainerScreenAccessor.class));
		ContainerScreenAccessor fallbackAccessor = (ContainerScreenAccessor) fallbackScreen;
		when(fallbackAccessor.getLeftPos()).thenReturn(125);
		when(fallbackAccessor.getTopPos()).thenReturn(9);
		when(fallbackAccessor.getImageWidth()).thenReturn(176);
		setField(fallbackScreen, "width", 426);
		invokeUpdatePositions(fallbackState, fallbackScreen);
		verify(rowsFallback).setPosition(303, 9);
		verify(columnsFallback).setPosition(325, 9);
	}

	private static void invokeUpdatePositions(SortClient.ScreenState state, AbstractContainerScreen<?> screen)
			throws Exception {
		Method method = SortClient.class.getDeclaredMethod(
				"updatePositions", SortClient.ScreenState.class, AbstractContainerScreen.class);
		method.setAccessible(true);
		method.invoke(null, state, screen);
	}

	private static void setField(Object target, String name, Object value) throws Exception {
		Class<?> type = target.getClass();
		while (type != null) {
			try {
				Field field = type.getDeclaredField(name);
				field.setAccessible(true);
				field.set(target, value);
				return;
			} catch (NoSuchFieldException ignored) {
				type = type.getSuperclass();
			}
		}
		throw new NoSuchFieldException(name + " on " + target.getClass().getName());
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
