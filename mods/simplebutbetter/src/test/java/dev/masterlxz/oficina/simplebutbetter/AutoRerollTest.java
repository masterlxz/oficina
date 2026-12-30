package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AutoRerollTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	private final MerchantOffer offerA = mock(MerchantOffer.class);
	private final MerchantOffer offerB = mock(MerchantOffer.class);
	private final MerchantOffers oldOffers = offers(offerA);
	private final MerchantOffers newOffers = offers(offerB);

	@Test
	void startRejectsNullTargetOrOffers() {
		AutoReroll auto = new AutoReroll();

		assertFalse(auto.start(null, oldOffers));
		assertFalse(auto.start(mock(TradeTarget.class), null));
		assertFalse(auto.isActive());
	}

	@Test
	void startStoresTargetAndFirstTickSendsRequestWithoutMatchingOldOffers() {
		TradeTarget target = mock(TradeTarget.class);
		when(target.matches(any())).thenReturn(true);
		AutoReroll auto = new AutoReroll();

		assertTrue(auto.start(target, oldOffers));
		assertSame(target, auto.target());
		assertEquals(AutoReroll.Step.SEND_REQUEST, auto.tick(oldOffers, true));
		verify(target, never()).matches(any());
		assertTrue(auto.isActive());
	}

	@Test
	void requestsRepeatEveryFourTicks() {
		AutoReroll auto = new AutoReroll();
		assertTrue(auto.start(mock(TradeTarget.class), oldOffers));

		assertEquals(AutoReroll.Step.SEND_REQUEST, auto.tick(oldOffers, true));
		assertEquals(AutoReroll.Step.NONE, auto.tick(oldOffers, true));
		assertEquals(AutoReroll.Step.NONE, auto.tick(oldOffers, true));
		assertEquals(AutoReroll.Step.NONE, auto.tick(oldOffers, true));
		assertEquals(AutoReroll.Step.SEND_REQUEST, auto.tick(oldOffers, true));
	}

	@Test
	void newMatchingOffersStopLoop() {
		TradeTarget target = mock(TradeTarget.class);
		when(target.matches(offerB)).thenReturn(true);
		AutoReroll auto = new AutoReroll();
		assertTrue(auto.start(target, oldOffers));

		assertEquals(AutoReroll.Step.MATCHED, auto.tick(newOffers, true));
		assertFalse(auto.isActive());
		assertNull(auto.target());
		assertEquals(AutoReroll.Step.NONE, auto.tick(newOffers, true));
	}

	@Test
	void newOffersWithoutMatchKeepLooping() {
		TradeTarget target = mock(TradeTarget.class);
		AutoReroll auto = new AutoReroll();
		assertTrue(auto.start(target, oldOffers));

		assertEquals(AutoReroll.Step.SEND_REQUEST, auto.tick(oldOffers, true));
		assertEquals(AutoReroll.Step.NONE, auto.tick(newOffers, true));
		assertEquals(AutoReroll.Step.NONE, auto.tick(newOffers, true));
		assertEquals(AutoReroll.Step.NONE, auto.tick(newOffers, true));
		assertEquals(AutoReroll.Step.SEND_REQUEST, auto.tick(newOffers, true));
		assertTrue(auto.isActive());
	}

	@Test
	void matchesEveryOfferInNewList() {
		MerchantOffers twoOffers = offers(offerA, offerB);
		TradeTarget target = mock(TradeTarget.class);
		when(target.matches(offerB)).thenReturn(true);
		AutoReroll auto = new AutoReroll();
		assertTrue(auto.start(target, oldOffers));

		assertEquals(AutoReroll.Step.MATCHED, auto.tick(twoOffers, true));
		verify(target).matches(offerA);
		verify(target).matches(offerB);
	}

	@Test
	void ineligibleStopsAuto() {
		TradeTarget target = mock(TradeTarget.class);
		AutoReroll auto = new AutoReroll();
		assertTrue(auto.start(target, oldOffers));

		assertEquals(AutoReroll.Step.STOPPED, auto.tick(oldOffers, false));
		assertFalse(auto.isActive());
		verify(target, never()).matches(any());
		assertEquals(AutoReroll.Step.NONE, auto.tick(oldOffers, true));
	}

	@Test
	void tickWithNullOffersStopsAuto() {
		TradeTarget target = mock(TradeTarget.class);
		AutoReroll auto = new AutoReroll();
		assertTrue(auto.start(target, oldOffers));

		assertEquals(AutoReroll.Step.STOPPED, auto.tick(null, true));
		assertFalse(auto.isActive());
		verify(target, never()).matches(any());
	}

	@Test
	void stopClearsState() {
		TradeTarget target = mock(TradeTarget.class);
		AutoReroll auto = new AutoReroll();
		assertTrue(auto.start(target, oldOffers));

		auto.stop();

		assertFalse(auto.isActive());
		assertNull(auto.target());
		assertEquals(AutoReroll.Step.NONE, auto.tick(oldOffers, true));
		verify(target, never()).matches(any());
	}

	private static MerchantOffers offers(MerchantOffer... offers) {
		MerchantOffers list = mock(MerchantOffers.class);
		List<MerchantOffer> items = List.of(offers);
		when(list.iterator()).thenAnswer(invocation -> items.iterator());
		return list;
	}
}
