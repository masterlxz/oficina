package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.MinecraftTestSupport;
import dev.masterlxz.oficina.simplebutbetter.TradeTarget;
import dev.masterlxz.oficina.simplebutbetter.mixin.MerchantScreenAccessor;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class SimpleButBetterClientTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void freshVillagerButtonsAreVisibleAtExpectedPositions() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer(), freshOffer()), 0, true);

		SimpleButBetterClient.updateButtons(f.state, f.screen, 0, true);

		verify(f.state.manualButton).setPosition(251, 7);
		verify(f.state.modeButton).setPosition(251, 29);
		verify(f.state.autoButton).setPosition(251, 51);
		verify(f.state.manualButton).setVisible(true);
		verify(f.state.modeButton).setVisible(true);
		verify(f.state.autoButton).setVisible(true);
		assertTrue(f.state.manualButton.active);
		assertTrue(f.state.modeButton.active);
		assertTrue(f.state.autoButton.active);
		assertMessage(f.state.modeButton, "=");
		assertMessage(f.state.autoButton, "\u25B6");
		verify(f.state.modeButton).setTooltip(any(Tooltip.class));
		verify(f.state.autoButton).setTooltip(any(Tooltip.class));
		verify(f.state.manualButton, never()).setTooltip(any());
	}

	@Test
	void buttonsAreHiddenWhenSecondOfferIsUsed() throws Exception {
		assertAllHidden(new Fixture(1, 0, offers(freshOffer(), usedOffer()), 0, true));
	}

	@Test
	void buttonsAreHiddenWhenFirstOfferIsUsed() throws Exception {
		assertAllHidden(new Fixture(1, 0, offers(usedOffer(), freshOffer()), 0, true));
	}

	@Test
	void buttonsAreHiddenWhenThereAreNoOffers() throws Exception {
		assertAllHidden(new Fixture(1, 0, offers(), 0, false));
	}

	@Test
	void buttonsAreHiddenWhenVillagerIsNotNovice() throws Exception {
		assertAllHidden(new Fixture(2, 0, offers(freshOffer()), 0, true));
	}

	@Test
	void buttonsAreHiddenWhenVillagerHasXp() throws Exception {
		assertAllHidden(new Fixture(1, 1, offers(freshOffer()), 0, true));
	}

	@Test
	void buttonsAreHiddenWhenVillagerHasNegativeXp() throws Exception {
		assertAllHidden(new Fixture(1, -1, offers(freshOffer()), 0, true));
	}

	@Test
	void autoButtonIsInactiveUntilOfferIsSelected() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, false);

		SimpleButBetterClient.updateButtons(f.state, f.screen, 0, false);

		verify(f.state.autoButton).setVisible(true);
		assertFalse(f.state.autoButton.active);
		assertTrue(f.state.manualButton.active);
		assertTrue(f.state.modeButton.active);
	}

	@Test
	void autoButtonIsInactiveWhenSelectedIndexIsOutOfRange() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 5, true);

		SimpleButBetterClient.updateButtons(f.state, f.screen, 5, true);

		assertFalse(f.state.autoButton.active);
	}

	@Test
	void controlsFrameSurroundsTheThreeButtonsWithPadding() {
		int[] frame = SimpleButBetterClient.controlsFrame(1, 1);

		assertEquals(3, 251 - frame[0]);
		assertEquals(3, 7 - frame[1]);
		assertEquals(26, frame[2]);
		assertEquals(70, frame[3]);
		assertEquals(274, frame[0] + frame[2]);
		assertEquals(74, frame[1] + frame[3]);
	}

	@Test
	void controlsChromeDrawsFrameAndAccentWithOddRemainder() throws Exception {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);
		MerchantScreen screen = screenWithSize(279, 169);

		SimpleButBetterClient.drawControlsChrome(graphics, screen);

		InOrder order = inOrder(graphics);
		order.verify(graphics).outline(248, 4, 26, 70, SimpleButBetterColors.FRAME);
		order.verify(graphics).fill(248, 4, 250, 74, SimpleButBetterColors.ACCENT);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void controlsChromeFollowsLargeEvenOffsetsOnWiderScreen() throws Exception {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);
		MerchantScreen screen = screenWithSize(500, 400);

		SimpleButBetterClient.drawControlsChrome(graphics, screen);

		InOrder order = inOrder(graphics);
		order.verify(graphics).outline(359, 120, 26, 70, SimpleButBetterColors.FRAME);
		order.verify(graphics).fill(359, 120, 361, 190, SimpleButBetterColors.ACCENT);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void controlsChromeTruncatesNegativeOddRemainderOnNarrowScreen() throws Exception {
		GuiGraphicsExtractor graphics = mock(GuiGraphicsExtractor.class);
		MerchantScreen screen = screenWithSize(275, 165);

		SimpleButBetterClient.drawControlsChrome(graphics, screen);

		InOrder order = inOrder(graphics);
		order.verify(graphics).outline(247, 3, 26, 70, SimpleButBetterColors.FRAME);
		order.verify(graphics).fill(247, 3, 249, 73, SimpleButBetterColors.ACCENT);
		verifyNoMoreInteractions(graphics);
	}

	@Test
	void controlsVisibleTracksEligibility() throws Exception {
		Fixture fresh = new Fixture(1, 0, offers(freshOffer()), 0, true);
		SimpleButBetterClient.updateButtons(fresh.state, fresh.screen, 0, true);
		assertTrue(fresh.state.controlsVisible);

		Fixture used = new Fixture(1, 0, offers(usedOffer()), 0, true);
		SimpleButBetterClient.updateButtons(used.state, used.screen, 0, true);
		assertFalse(used.state.controlsVisible);
	}

	@Test
	void modeGlyphsAndTooltipsMatchApprovedText() {
		assertEquals("=", SimpleButBetterClient.modeGlyph(TradeTarget.Mode.EXACT_OFFER));
		assertEquals("\u2264", SimpleButBetterClient.modeGlyph(TradeTarget.Mode.RESULT_AT_MOST_PRICE));
		assertEquals("*", SimpleButBetterClient.modeGlyph(TradeTarget.Mode.RESULT_ONLY));
		assertEquals("Reroll until this exact trade appears\nChange match mode",
				SimpleButBetterClient.modeTooltip(TradeTarget.Mode.EXACT_OFFER));
		assertEquals("Reroll until the same item costs this price or less\nChange match mode",
				SimpleButBetterClient.modeTooltip(TradeTarget.Mode.RESULT_AT_MOST_PRICE));
		assertEquals("Reroll until the same item appears\nChange match mode",
				SimpleButBetterClient.modeTooltip(TradeTarget.Mode.RESULT_ONLY));
		assertEquals("Start/stop auto-reroll", SimpleButBetterClient.autoTooltip());
	}

	@Test
	void modeButtonCyclesExactMaxPriceResultOnlyAndStopsAuto() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, true);
		assertTrue(f.state.auto.start(mock(TradeTarget.class), f.offers));

		assertEquals(TradeTarget.Mode.EXACT_OFFER, f.state.mode);
		SimpleButBetterClient.cycleMode(f.state);
		assertEquals(TradeTarget.Mode.RESULT_AT_MOST_PRICE, f.state.mode);
		assertFalse(f.state.auto.isActive());
		SimpleButBetterClient.cycleMode(f.state);
		assertEquals(TradeTarget.Mode.RESULT_ONLY, f.state.mode);
		SimpleButBetterClient.cycleMode(f.state);
		assertEquals(TradeTarget.Mode.EXACT_OFFER, f.state.mode);
	}

	@Test
	void updateButtonsSetsExactTooltipTextsPerButton() throws Exception {
		Tooltip modeTooltip = mock(Tooltip.class);
		Tooltip autoTooltip = mock(Tooltip.class);
		Deque<Tooltip> tips = new ArrayDeque<>(List.of(modeTooltip, autoTooltip));
		List<String> texts = new ArrayList<>();
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, true);
		f.state.mode = TradeTarget.Mode.RESULT_ONLY;
		try (MockedStatic<Tooltip> tooltips = mockStatic(Tooltip.class)) {
			tooltips.when(() -> Tooltip.create(any(Component.class))).thenAnswer(invocation -> {
				Component text = invocation.getArgument(0);
				texts.add(text.getString());
				return tips.removeFirst();
			});

			SimpleButBetterClient.updateButtons(f.state, f.screen, 0, true);

			assertEquals(List.of(
					"Reroll until the same item appears\nChange match mode",
					"Start/stop auto-reroll"), texts);
			verify(f.state.modeButton).setTooltip(modeTooltip);
			verify(f.state.autoButton).setTooltip(autoTooltip);
		}
	}

	@Test
	void autoButtonStaysActiveWhileAutoRunsEvenWithoutSelection() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, false);
		assertTrue(f.state.auto.start(mock(TradeTarget.class), f.offers));

		SimpleButBetterClient.updateButtons(f.state, f.screen, 0, false);

		verify(f.state.autoButton).setVisible(true);
		assertTrue(f.state.autoButton.active);
	}

	@Test
	void updateButtonsShowsCurrentModeAndAutoStateGlyphs() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, true);
		assertTrue(f.state.auto.start(mock(TradeTarget.class), f.offers));
		f.state.mode = TradeTarget.Mode.RESULT_ONLY;

		SimpleButBetterClient.updateButtons(f.state, f.screen, 0, true);

		assertMessage(f.state.modeButton, "*");
		assertMessage(f.state.autoButton, "\u25A0");
	}

	@Test
	void toggleAutoStartsWithSelectedOfferSnapshotAndCurrentMode() throws Exception {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			OfferBundle first = new OfferBundle();
			OfferBundle second = new OfferBundle();
			items.when(() -> ItemStack.matches(second.result, second.result)).thenReturn(true);
			items.when(() -> ItemStack.isSameItemSameComponents(second.base, second.base)).thenReturn(true);
			items.when(() -> ItemStack.matches(second.bonus, second.bonus)).thenReturn(true);
			Fixture f = new Fixture(1, 0, offers(first.offer, second.offer), 1, true);
			f.state.mode = TradeTarget.Mode.RESULT_AT_MOST_PRICE;

			assertTrue(SimpleButBetterClient.toggleAuto(f.state, f.screen));
			assertTrue(f.state.auto.isActive());
			assertNotNull(f.state.auto.target());
			assertEquals(TradeTarget.Mode.RESULT_AT_MOST_PRICE, f.state.auto.target().mode());
			assertTrue(f.state.auto.target().matches(second.offer));
			assertFalse(f.state.auto.target().matches(first.offer));
		}
	}

	@Test
	void toggleAutoStopsWhenAlreadyActive() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, true);

		assertTrue(SimpleButBetterClient.toggleAuto(f.state, f.screen));
		assertFalse(SimpleButBetterClient.toggleAuto(f.state, f.screen));
		assertFalse(f.state.auto.isActive());
	}

	@Test
	void toggleAutoDoesNothingWithoutValidSelectionOrWhenIneligible() throws Exception {
		Fixture notSelected = new Fixture(1, 0, offers(freshOffer()), 0, false);
		assertFalse(SimpleButBetterClient.toggleAuto(notSelected.state, notSelected.screen));
		Fixture outOfRange = new Fixture(1, 0, offers(freshOffer()), 5, true);
		assertFalse(SimpleButBetterClient.toggleAuto(outOfRange.state, outOfRange.screen));
		Fixture locked = new Fixture(2, 0, offers(freshOffer()), 0, true);
		assertFalse(SimpleButBetterClient.toggleAuto(locked.state, locked.screen));
		assertFalse(notSelected.state.auto.isActive());
		assertFalse(outOfRange.state.auto.isActive());
		assertFalse(locked.state.auto.isActive());
	}

	@Test
	void tickSendsRerollWhenAutoIsActive() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, true);
		assertTrue(f.state.auto.start(mock(TradeTarget.class), f.offers));
		AtomicInteger sends = new AtomicInteger();

		SimpleButBetterClient.tick(f.state, f.screen, sends::incrementAndGet);

		assertEquals(1, sends.get());
	}

	@Test
	void tickDoesNotSendWhenAutoIsInactive() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, true);
		AtomicInteger sends = new AtomicInteger();

		SimpleButBetterClient.tick(f.state, f.screen, sends::incrementAndGet);

		assertEquals(0, sends.get());
	}

	@Test
	void tickStopsAutoWhenNewOffersMatchTarget() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, true);
		TradeTarget target = mock(TradeTarget.class);
		MerchantOffer matching = freshOffer();
		when(target.matches(matching)).thenReturn(true);
		assertTrue(f.state.auto.start(target, f.offers));
		MerchantOffers newOffers = offers(matching);
		when(f.menu.getOffers()).thenReturn(newOffers);
		AtomicInteger sends = new AtomicInteger();

		SimpleButBetterClient.tick(f.state, f.screen, sends::incrementAndGet);

		assertEquals(0, sends.get());
		assertFalse(f.state.auto.isActive());
	}

	@Test
	void updateButtonsStopsAutoWhenScreenBecomesLocked() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, true);
		assertTrue(f.state.auto.start(mock(TradeTarget.class), f.offers));
		when(f.menu.getTraderLevel()).thenReturn(2);

		SimpleButBetterClient.updateButtons(f.state, f.screen, 0, true);

		assertFalse(f.state.auto.isActive());
		verify(f.state.autoButton).setVisible(false);
	}

	@Test
	void tickStopsAutoWhenScreenBecomesIneligible() throws Exception {
		Fixture f = new Fixture(1, 0, offers(freshOffer()), 0, true);
		assertTrue(f.state.auto.start(mock(TradeTarget.class), f.offers));
		when(f.menu.getTraderLevel()).thenReturn(2);
		AtomicInteger sends = new AtomicInteger();

		SimpleButBetterClient.tick(f.state, f.screen, sends::incrementAndGet);

		assertEquals(0, sends.get());
		assertFalse(f.state.auto.isActive());
	}

	private static void assertAllHidden(Fixture f) throws Exception {
		SimpleButBetterClient.updateButtons(f.state, f.screen, 0, true);

		verify(f.state.manualButton).setVisible(false);
		verify(f.state.modeButton).setVisible(false);
		verify(f.state.autoButton).setVisible(false);
		assertFalse(f.state.manualButton.active);
		assertFalse(f.state.modeButton.active);
		assertFalse(f.state.autoButton.active);
	}

	private static void assertMessage(Button button, String expected) {
		ArgumentCaptor<Component> captor = ArgumentCaptor.forClass(Component.class);
		verify(button).setMessage(captor.capture());
		assertEquals(expected, captor.getValue().getString());
	}

	private static final class Fixture {
		final MerchantScreen screen = mock(MerchantScreen.class,
				withSettings().extraInterfaces(MerchantScreenAccessor.class));
		final MerchantMenu menu = mock(MerchantMenu.class);
		final MerchantScreenAccessor accessor = (MerchantScreenAccessor) screen;
		final SimpleButBetterClient.ScreenState state = new SimpleButBetterClient.ScreenState();
		final MerchantOffers offers;

		Fixture(int traderLevel, int traderXp, MerchantOffers offers, int selectedIndex, boolean hasSelectedTrade)
				throws Exception {
			this.offers = offers;
			setField(screen, "width", 279);
			setField(screen, "height", 169);
			when(screen.getMenu()).thenReturn(menu);
			when(menu.getTraderLevel()).thenReturn(traderLevel);
			when(menu.getTraderXp()).thenReturn(traderXp);
			when(menu.getOffers()).thenReturn(offers);
			when(accessor.getSelectedOfferIndex()).thenReturn(selectedIndex);
			when(accessor.hasSelectedTrade()).thenReturn(hasSelectedTrade);
			state.manualButton = mock(Button.class);
			state.modeButton = mock(Button.class);
			state.autoButton = mock(Button.class);
		}
	}

	private static MerchantOffer freshOffer() {
		return offerWithUses(0);
	}

	private static MerchantOffer usedOffer() {
		return offerWithUses(1);
	}

	private static final class OfferBundle {
		final ItemStack result = mockStack();
		final ItemStack base = mockStack();
		final ItemStack bonus = mockStack();
		final MerchantOffer offer;

		OfferBundle() {
			offer = mock(MerchantOffer.class);
			when(offer.getUses()).thenReturn(0);
			when(offer.getResult()).thenReturn(result);
			when(offer.getBaseCostA()).thenReturn(base);
			when(offer.getCostB()).thenReturn(bonus);
		}
	}

	private static MerchantOffer offerWithUses(int uses) {
		MerchantOffer offer = mock(MerchantOffer.class);
		ItemStack result = mockStack();
		ItemStack baseCostA = mockStack();
		ItemStack costB = mockStack();
		when(offer.getUses()).thenReturn(uses);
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

	private static MerchantScreen screenWithSize(int width, int height) throws Exception {
		MerchantScreen screen = mock(MerchantScreen.class);
		setField(screen, "width", width);
		setField(screen, "height", height);
		return screen;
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
