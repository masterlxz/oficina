package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.SortMode;
import dev.masterlxz.oficina.simplebutbetter.SortRequestPayload;
import dev.masterlxz.oficina.simplebutbetter.SortRules;
import dev.masterlxz.oficina.simplebutbetter.mixin.ContainerScreenAccessor;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;

import java.util.Map;
import java.util.WeakHashMap;

/** Adds the 20x20 sort buttons to vanilla storage container screens. */
public final class SortClient {
	static final int BUTTON_SIZE = 20;
	static final int GAP = 2;
	static final String ROWS_GLYPH = "\u21C4";
	static final String COLUMNS_GLYPH = "\u21C5";

	private static final Map<Screen, ScreenState> STATES = new WeakHashMap<>();

	private SortClient() {
	}

	static final class ScreenState {
		final Button rowsButton;
		final Button columnsButton;

		ScreenState(Button rowsButton, Button columnsButton) {
			this.rowsButton = rowsButton;
			this.columnsButton = columnsButton;
		}
	}

	public static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}
			if (SortRules.containerScope(containerScreen.getMenu()) == null || containerScreen.getMenu() instanceof net.minecraft.world.inventory.ChestMenu) {
				return;
			}
			ScreenState state = STATES.get(containerScreen);
			if (state == null) {
				state = createState();
				STATES.put(containerScreen, state);
			}
			addWidget(containerScreen, state.rowsButton);
			addWidget(containerScreen, state.columnsButton);
			updatePositions(state, containerScreen);
			// The per-screen events are recreated on every init/resize; register on the current one.
			ScreenEvents.beforeExtract(screen).register((ignored, graphics) -> {
				ScreenState current = STATES.get(screen);
				if (current != null) {
					updatePositions(current, containerScreen);
				}
			});
			ScreenEvents.remove(screen).register(s -> STATES.remove(s));
		});
	}

	static ScreenState createState() {
		Button rows = Button.builder(Component.literal(ROWS_GLYPH), button -> sendSort(SortMode.ROWS))
				.bounds(0, 0, BUTTON_SIZE, BUTTON_SIZE)
				.build();
		Button columns = Button.builder(Component.literal(COLUMNS_GLYPH), button -> sendSort(SortMode.COLUMNS))
				.bounds(0, 0, BUTTON_SIZE, BUTTON_SIZE)
				.build();
		return new ScreenState(rows, columns);
	}

	private static void addWidget(Screen screen, Button button) {
		if (!Screens.getWidgets(screen).contains(button)) {
			Screens.getWidgets(screen).add(button);
		}
	}

	private static void updatePositions(ScreenState state, AbstractContainerScreen<?> screen) {
		ContainerScreenAccessor accessor = (ContainerScreenAccessor) screen;
		int[] positions = buttonPositions(
				accessor.getLeftPos(), accessor.getTopPos(), accessor.getImageWidth(), screen.width);
		state.rowsButton.setPosition(positions[0], positions[1]);
		state.columnsButton.setPosition(positions[2], positions[3]);
	}

	static int[] buttonPositions(int left, int top, int imageWidth, int screenWidth) {
		int buttonsWidth = 2 * BUTTON_SIZE + GAP;
		int aboveY = top - BUTTON_SIZE - GAP;
		if (aboveY >= 0) {
			int rowsX = left + imageWidth - buttonsWidth;
			return new int[] {rowsX, aboveY, rowsX + BUTTON_SIZE + GAP, aboveY};
		}
		int rightX = left + imageWidth + GAP;
		if (rightX + buttonsWidth <= screenWidth) {
			return new int[] {rightX, top, rightX + BUTTON_SIZE + GAP, top};
		}
		int rowsX = left + imageWidth - buttonsWidth;
		return new int[] {rowsX, 0, rowsX + BUTTON_SIZE + GAP, 0};
	}

	static void sendSort(SortMode mode) {
		ClientPlayNetworking.send(new SortRequestPayload(mode));
	}
}
