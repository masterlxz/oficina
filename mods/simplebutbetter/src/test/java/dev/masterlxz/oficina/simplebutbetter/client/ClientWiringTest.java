package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.MinecraftTestSupport;
import dev.masterlxz.oficina.simplebutbetter.RerollRequestPayload;
import dev.masterlxz.oficina.simplebutbetter.mixin.ContainerScreenAccessor;
import dev.masterlxz.oficina.simplebutbetter.mixin.MerchantScreenAccessor;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.impl.client.screen.ScreenExtensions;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Drives the real ScreenEvents.AFTER_INIT registered once by the client entrypoint. Fabric has no
 * unregister, so only this class registers/invokes those events in the module tests (the handlers
 * are dispatched directly; ScreenMixin itself is not exercised here).
 */
class ClientWiringTest {
	@BeforeAll
	static void initializeClientEntrypoint() {
		MinecraftTestSupport.bootStrap();
		new SimpleButBetterClient().onInitializeClient();
	}

	@Test
	void afterInitAddsRerollControlsAndScreenEventsToMerchantScreen() throws Exception {
		MerchantFixture f = new MerchantFixture(1, 0, offers(freshOffer()), 0, true);

		afterInit(f.screen, 279, 169);

		assertEquals(3, f.widgets.size());
		Button manual = button(f.widgets, 0);
		Button mode = button(f.widgets, 1);
		Button auto = button(f.widgets, 2);
		assertEquals("\u21C4", manual.getMessage().getString());
		assertEquals("=", mode.getMessage().getString());
		assertEquals("\u25B6", auto.getMessage().getString());
		assertTrue(manual.isVisible());
		assertTrue(mode.isVisible());
		assertTrue(auto.isVisible());
		assertTrue(manual.isActive());
		assertTrue(mode.isActive());
		assertTrue(auto.isActive());
		assertEquals(251, manual.getX());
		assertEquals(7, manual.getY());
		assertEquals(251, mode.getX());
		assertEquals(29, mode.getY());
		assertEquals(251, auto.getX());
		assertEquals(51, auto.getY());
		assertEquals(1, f.beforeExtract.listeners.size());
		assertEquals(1, f.afterForeground.listeners.size());
		assertEquals(1, f.afterTick.listeners.size());
		assertEquals(1, f.remove.listeners.size());
		try (MockedStatic<ClientPlayNetworking> networking = mockStatic(ClientPlayNetworking.class)) {
			press(manual);
			networking.verify(() -> ClientPlayNetworking.send(RerollRequestPayload.INSTANCE));
		}
	}

	@Test
	void afterInitIgnoresScreensThatAreNotMerchantScreens() {
		Screen screen = mock(Screen.class, withSettings().extraInterfaces(ScreenExtensions.class));

		afterInit(screen, 279, 169);

		verifyNoInteractions((ScreenExtensions) screen);
	}

	@Test
	void resizeKeepsMerchantStateAndReRegistersEventsOnTheNewScreenEvents() throws Exception {
		MerchantFixture f = new MerchantFixture(1, 0, offers(freshOffer()), 0, true);
		afterInit(f.screen, 279, 169);
		Button manual = button(f.widgets, 0);
		Button mode = button(f.widgets, 1);
		Button auto = button(f.widgets, 2);
		press(mode);
		f.beforeExtract.listeners.get(0).beforeExtract(f.screen, mock(GuiGraphicsExtractor.class));
		assertEquals("\u2264", mode.getMessage().getString());

		f.reinitialize(500, 400);
		afterInit(f.screen, 500, 400);

		assertEquals(3, f.widgets.size());
		assertSame(manual, button(f.widgets, 0));
		assertSame(mode, button(f.widgets, 1));
		assertSame(auto, button(f.widgets, 2));
		assertEquals("\u2264", mode.getMessage().getString());
		assertEquals(362, manual.getX());
		assertEquals(123, manual.getY());
		assertEquals(362, mode.getX());
		assertEquals(145, mode.getY());
		assertEquals(362, auto.getX());
		assertEquals(167, auto.getY());
		assertEquals(1, f.beforeExtract.listeners.size());
		assertEquals(1, f.afterForeground.listeners.size());
		assertEquals(1, f.afterTick.listeners.size());
		assertEquals(1, f.remove.listeners.size());

		when(f.menu.getTraderLevel()).thenReturn(2);
		f.beforeExtract.listeners.get(0).beforeExtract(f.screen, mock(GuiGraphicsExtractor.class));
		assertFalse(manual.isVisible());
		when(f.menu.getTraderLevel()).thenReturn(1);
		f.beforeExtract.listeners.get(0).beforeExtract(f.screen, mock(GuiGraphicsExtractor.class));
		assertTrue(manual.isVisible());

		press(auto);
		f.remove.listeners.get(0).onRemove(f.screen);
		try (MockedStatic<ClientPlayNetworking> networking = mockStatic(ClientPlayNetworking.class)) {
			f.afterTick.listeners.get(0).afterTick(f.screen);
			networking.verify(() -> ClientPlayNetworking.send(RerollRequestPayload.INSTANCE), never());
		}
	}

	@Test
	void beforeExtractHandlerRecomputesMerchantControlsFromLiveScreen() throws Exception {
		MerchantFixture f = new MerchantFixture(1, 0, offers(freshOffer()), 0, true);
		afterInit(f.screen, 279, 169);
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		when(f.menu.getTraderLevel()).thenReturn(2);
		f.beforeExtract.listeners.get(0).beforeExtract(f.screen, graphics);

		for (int i = 0; i < 3; i++) {
			assertFalse(button(f.widgets, i).isVisible());
			assertFalse(button(f.widgets, i).isActive());
		}

		when(f.menu.getTraderLevel()).thenReturn(1);
		f.beforeExtract.listeners.get(0).beforeExtract(f.screen, graphics);

		for (int i = 0; i < 3; i++) {
			assertTrue(button(f.widgets, i).isVisible());
			assertTrue(button(f.widgets, i).isActive());
		}
	}

	@Test
	void afterForegroundHandlerDrawsControlsChromeOnlyWhenEligible() throws Exception {
		MerchantFixture eligible = new MerchantFixture(1, 0, offers(freshOffer()), 0, true);
		afterInit(eligible.screen, 279, 169);
		GuiGraphicsExtractor visibleGraphics = mock(GuiGraphicsExtractor.class);

		eligible.afterForeground.listeners.get(0).afterForeground(eligible.screen, visibleGraphics);

		InOrder order = inOrder(visibleGraphics);
		order.verify(visibleGraphics).outline(248, 4, 26, 70, SimpleButBetterColors.FRAME);
		order.verify(visibleGraphics).fill(248, 4, 250, 74, SimpleButBetterColors.ACCENT);
		verifyNoMoreInteractions(visibleGraphics);

		MerchantFixture locked = new MerchantFixture(2, 0, offers(freshOffer()), 0, true);
		afterInit(locked.screen, 279, 169);
		GuiGraphicsExtractor hiddenGraphics = mock(GuiGraphicsExtractor.class);

		locked.afterForeground.listeners.get(0).afterForeground(locked.screen, hiddenGraphics);

		verifyNoInteractions(hiddenGraphics);
	}

	@Test
	void afterTickHandlerSendsRerollOnlyWhileAutoIsActive() throws Exception {
		MerchantFixture f = new MerchantFixture(1, 0, offers(freshOffer()), 0, true);
		afterInit(f.screen, 279, 169);
		try (MockedStatic<ClientPlayNetworking> networking = mockStatic(ClientPlayNetworking.class)) {
			f.afterTick.listeners.get(0).afterTick(f.screen);
			networking.verify(() -> ClientPlayNetworking.send(RerollRequestPayload.INSTANCE), never());

			press(button(f.widgets, 2));
			f.afterTick.listeners.get(0).afterTick(f.screen);

			networking.verify(() -> ClientPlayNetworking.send(RerollRequestPayload.INSTANCE));
		}
	}

	@Test
	void removeHandlerStopsMerchantAutoAndForgetsScreenState() throws Exception {
		MerchantFixture f = new MerchantFixture(1, 0, offers(freshOffer()), 0, true);
		afterInit(f.screen, 279, 169);
		Button manual = button(f.widgets, 0);
		press(button(f.widgets, 1));
		press(button(f.widgets, 2));
		ScreenEvents.AfterTick oldTick = f.afterTick.listeners.get(0);

		f.remove.listeners.get(0).onRemove(f.screen);

		try (MockedStatic<ClientPlayNetworking> networking = mockStatic(ClientPlayNetworking.class)) {
			oldTick.afterTick(f.screen);
			networking.verify(() -> ClientPlayNetworking.send(RerollRequestPayload.INSTANCE), never());
		}

		f.reinitialize(279, 169);
		f.widgets.clear();
		afterInit(f.screen, 279, 169);
		assertEquals(3, f.widgets.size());
		assertNotSame(manual, button(f.widgets, 0));
		assertEquals("=", button(f.widgets, 1).getMessage().getString());
		assertEquals("\u25B6", button(f.widgets, 2).getMessage().getString());
	}

	@Test
	void afterInitAddsSortButtonsOnlyForSupportedContainerScreens() throws Exception {
		Screen plain = mock(Screen.class, withSettings().extraInterfaces(ScreenExtensions.class));
		afterInit(plain, 320, 240);
		verifyNoInteractions((ScreenExtensions) plain);

		ContainerFixture unsupported = new ContainerFixture(mock(AbstractContainerMenu.class), 10, 30, 176, 320);
		afterInit(unsupported.screen, 320, 240);
		assertTrue(unsupported.widgets.isEmpty());
		assertEquals(0, unsupported.beforeExtract.listeners.size());
		assertEquals(0, unsupported.remove.listeners.size());

		ContainerFixture chest = new ContainerFixture(chestMenu(3), 10, 30, 176, 320);
		afterInit(chest.screen, 320, 240);
		assertEquals(2, chest.widgets.size());
		Button rows = button(chest.widgets, 0);
		Button columns = button(chest.widgets, 1);
		assertEquals("\u21C4", rows.getMessage().getString());
		assertEquals("\u21C5", columns.getMessage().getString());
		assertEquals(20, rows.getWidth());
		assertEquals(20, rows.getHeight());
		assertEquals(20, columns.getWidth());
		assertEquals(20, columns.getHeight());
		assertEquals(144, rows.getX());
		assertEquals(8, rows.getY());
		assertEquals(166, columns.getX());
		assertEquals(8, columns.getY());
		assertEquals(1, chest.beforeExtract.listeners.size());
		assertEquals(1, chest.remove.listeners.size());
	}

	@Test
	void sortBeforeExtractRecomputesPositionsUntilScreenIsRemoved() throws Exception {
		ContainerFixture f = new ContainerFixture(chestMenu(3), 10, 30, 176, 320);
		afterInit(f.screen, 320, 240);
		Button rows = button(f.widgets, 0);
		Button columns = button(f.widgets, 1);
		assertEquals(144, rows.getX());
		assertEquals(8, rows.getY());
		assertEquals(166, columns.getX());
		assertEquals(8, columns.getY());
		ScreenEvents.BeforeExtract beforeExtract = f.beforeExtract.listeners.get(0);
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);

		f.setAccessor(20, 40, 176);
		beforeExtract.beforeExtract(f.screen, graphics);

		assertEquals(154, rows.getX());
		assertEquals(18, rows.getY());
		assertEquals(176, columns.getX());
		assertEquals(18, columns.getY());

		f.remove.listeners.get(0).onRemove(f.screen);
		f.setAccessor(30, 50, 176);
		beforeExtract.beforeExtract(f.screen, graphics);

		assertEquals(154, rows.getX());
		assertEquals(18, rows.getY());
		assertEquals(176, columns.getX());
		assertEquals(18, columns.getY());
	}

	@Test
	void resizeKeepsSortStateAndReRegistersBeforeExtractOnNewScreenEvents() throws Exception {
		ContainerFixture f = new ContainerFixture(chestMenu(3), 10, 30, 176, 320);
		afterInit(f.screen, 320, 240);
		Button rows = button(f.widgets, 0);
		Button columns = button(f.widgets, 1);

		f.reinitialize(125, 9, 176, 426);
		afterInit(f.screen, 426, 240);

		assertEquals(2, f.widgets.size());
		assertSame(rows, button(f.widgets, 0));
		assertSame(columns, button(f.widgets, 1));
		assertEquals(303, rows.getX());
		assertEquals(9, rows.getY());
		assertEquals(325, columns.getX());
		assertEquals(9, columns.getY());
		assertEquals(1, f.beforeExtract.listeners.size());

		ScreenEvents.BeforeExtract beforeExtract = f.beforeExtract.listeners.get(0);
		f.setAccessor(20, 40, 176);
		beforeExtract.beforeExtract(f.screen, mock(GuiGraphicsExtractor.class));
		assertEquals(154, rows.getX());
		assertEquals(18, rows.getY());
		assertEquals(176, columns.getX());
		assertEquals(18, columns.getY());
	}

	@Test
	void resizeReRegistersSortRemoveOnNewScreenEvents() throws Exception {
		ContainerFixture f = new ContainerFixture(chestMenu(3), 10, 30, 176, 320);
		afterInit(f.screen, 320, 240);

		f.reinitialize(125, 9, 176, 426);
		afterInit(f.screen, 426, 240);

		assertEquals(1, f.remove.listeners.size());
		assertEquals(1, f.beforeExtract.listeners.size());
		ScreenEvents.BeforeExtract beforeExtract = f.beforeExtract.listeners.get(0);
		Button rows = button(f.widgets, 0);
		Button columns = button(f.widgets, 1);
		f.setAccessor(20, 40, 176);
		beforeExtract.beforeExtract(f.screen, mock(GuiGraphicsExtractor.class));
		assertEquals(154, rows.getX());
		assertEquals(18, rows.getY());
		assertEquals(176, columns.getX());
		assertEquals(18, columns.getY());

		f.remove.listeners.get(0).onRemove(f.screen);
		f.setAccessor(30, 50, 176);
		beforeExtract.beforeExtract(f.screen, mock(GuiGraphicsExtractor.class));
		assertEquals(154, rows.getX());
		assertEquals(18, rows.getY());
		assertEquals(176, columns.getX());
		assertEquals(18, columns.getY());
	}

	private static void afterInit(Screen screen, int width, int height) {
		// Direct dispatch to the registered listeners (not ScreenMixin); neither reads the client.
		ScreenEvents.AFTER_INIT.invoker().afterInit(null, screen, width, height);
	}

	private static Button button(List<AbstractWidget> widgets, int index) {
		return (Button) widgets.get(index);
	}

	private static final class MerchantFixture {
		final MerchantScreen screen;
		final MerchantMenu menu;
		final MerchantScreenAccessor accessor;
		final ScreenExtensions extensions;
		List<AbstractWidget> widgets = new ArrayList<>();
		RecordedEvent<ScreenEvents.BeforeExtract> beforeExtract = new RecordedEvent<>();
		RecordedEvent<ScreenEvents.AfterForeground> afterForeground = new RecordedEvent<>();
		RecordedEvent<ScreenEvents.AfterTick> afterTick = new RecordedEvent<>();
		RecordedEvent<ScreenEvents.Remove> remove = new RecordedEvent<>();

		MerchantFixture(
				int traderLevel, int traderXp, MerchantOffers offers,
				int selectedIndex, boolean hasSelectedTrade) throws Exception {
			screen = mock(MerchantScreen.class,
					withSettings().extraInterfaces(MerchantScreenAccessor.class, ScreenExtensions.class));
			menu = mock(MerchantMenu.class);
			accessor = (MerchantScreenAccessor) screen;
			extensions = (ScreenExtensions) screen;
			setField(screen, "width", 279);
			setField(screen, "height", 169);
			when(screen.getMenu()).thenReturn(menu);
			when(menu.getTraderLevel()).thenReturn(traderLevel);
			when(menu.getTraderXp()).thenReturn(traderXp);
			when(menu.getOffers()).thenReturn(offers);
			when(accessor.getSelectedOfferIndex()).thenReturn(selectedIndex);
			when(accessor.hasSelectedTrade()).thenReturn(hasSelectedTrade);
			wire();
		}

		void wire() {
			when(extensions.fabric_getButtons()).thenReturn(widgets);
			when(extensions.fabric_getBeforeExtractEvent()).thenReturn(beforeExtract.event);
			when(extensions.fabric_getAfterForegroundEvent()).thenReturn(afterForeground.event);
			when(extensions.fabric_getAfterTickEvent()).thenReturn(afterTick.event);
			when(extensions.fabric_getRemoveEvent()).thenReturn(remove.event);
		}

		void reinitialize(int width, int height) throws Exception {
			// Resize keeps the screen's renderables but recreates the per-screen events.
			beforeExtract = new RecordedEvent<>();
			afterForeground = new RecordedEvent<>();
			afterTick = new RecordedEvent<>();
			remove = new RecordedEvent<>();
			setField(screen, "width", width);
			setField(screen, "height", height);
			wire();
		}
	}

	private static final class ContainerFixture {
		final AbstractContainerScreen<?> screen;
		final ContainerScreenAccessor accessor;
		final ScreenExtensions extensions;
		List<AbstractWidget> widgets = new ArrayList<>();
		RecordedEvent<ScreenEvents.BeforeExtract> beforeExtract = new RecordedEvent<>();
		RecordedEvent<ScreenEvents.Remove> remove = new RecordedEvent<>();

		ContainerFixture(AbstractContainerMenu menu, int left, int top, int imageWidth, int screenWidth)
				throws Exception {
			screen = mock(AbstractContainerScreen.class,
					withSettings().extraInterfaces(ContainerScreenAccessor.class, ScreenExtensions.class));
			accessor = (ContainerScreenAccessor) screen;
			extensions = (ScreenExtensions) screen;
			doReturn(menu).when(screen).getMenu();
			setAccessor(left, top, imageWidth);
			setField(screen, "width", screenWidth);
			wire();
		}

		void setAccessor(int left, int top, int imageWidth) {
			when(accessor.getLeftPos()).thenReturn(left);
			when(accessor.getTopPos()).thenReturn(top);
			when(accessor.getImageWidth()).thenReturn(imageWidth);
		}

		void wire() {
			when(extensions.fabric_getButtons()).thenReturn(widgets);
			when(extensions.fabric_getBeforeExtractEvent()).thenReturn(beforeExtract.event);
			when(extensions.fabric_getRemoveEvent()).thenReturn(remove.event);
		}

		void reinitialize(int left, int top, int imageWidth, int screenWidth) throws Exception {
			// Resize keeps the screen's renderables but recreates the per-screen events.
			beforeExtract = new RecordedEvent<>();
			remove = new RecordedEvent<>();
			setAccessor(left, top, imageWidth);
			setField(screen, "width", screenWidth);
			wire();
		}
	}

	private static final class RecordedEvent<T> {
		final Event<T> event;
		final List<T> listeners = new ArrayList<>();

		@SuppressWarnings("unchecked")
		RecordedEvent() {
			event = (Event<T>) mock(Event.class);
			doAnswer(invocation -> {
				listeners.add((T) invocation.getArgument(0));
				return null;
			}).when(event).register(any());
		}
	}

	private static ChestMenu chestMenu(int rows) {
		ChestMenu menu = mock(ChestMenu.class);
		when(menu.getRowCount()).thenReturn(rows);
		return menu;
	}

	private static MerchantOffer freshOffer() {
		MerchantOffer offer = mock(MerchantOffer.class);
		ItemStack result = mockStack();
		ItemStack baseCostA = mockStack();
		ItemStack costB = mockStack();
		when(offer.getUses()).thenReturn(0);
		when(offer.getResult()).thenReturn(result);
		when(offer.getBaseCostA()).thenReturn(baseCostA);
		when(offer.getCostB()).thenReturn(costB);
		return offer;
	}

	private static ItemStack mockStack() {
		ItemStack stack = mock(ItemStack.class);
		when(stack.copy()).thenReturn(stack);
		return stack;
	}

	private static MerchantOffers offers(MerchantOffer... offers) {
		MerchantOffers list = mock(MerchantOffers.class);
		List<MerchantOffer> items = new ArrayList<>(List.of(offers));
		when(list.isEmpty()).thenReturn(items.isEmpty());
		when(list.size()).thenReturn(items.size());
		when(list.iterator()).thenAnswer(invocation -> items.iterator());
		when(list.get(anyInt())).thenAnswer(invocation -> items.get(invocation.getArgument(0, Integer.class)));
		return list;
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
}
