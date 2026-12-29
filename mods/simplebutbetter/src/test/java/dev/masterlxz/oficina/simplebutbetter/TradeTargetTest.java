package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TradeTargetTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void exactOfferMatchesSameResultAndBaseCosts() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.EXACT_OFFER);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.baseCostACopy, base)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(true);

			assertEquals(TradeTarget.Mode.EXACT_OFFER, target.mode());
			assertTrue(target.matches(offer(result, base, bonus)));
		}
	}

	@Test
	void exactOfferRejectsDifferentResultComponents() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.EXACT_OFFER);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(false);
			items.when(() -> ItemStack.matches(c.baseCostACopy, base)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(true);

			assertFalse(target.matches(offer(result, base, bonus)));
		}
	}

	@Test
	void exactOfferRejectsDifferentBaseCostACount() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.EXACT_OFFER);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.baseCostACopy, base)).thenReturn(false);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(true);

			assertFalse(target.matches(offer(result, base, bonus)));
		}
	}

	@Test
	void exactOfferRejectsDifferentCostB() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.EXACT_OFFER);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.baseCostACopy, base)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(false);

			assertFalse(target.matches(offer(result, base, bonus)));
		}
	}

	@Test
	void maxPriceMatchesSameResultAndCheaperBaseCost() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			when(c.baseCostACopy.getCount()).thenReturn(40);
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.RESULT_AT_MOST_PRICE);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			when(base.getCount()).thenReturn(30);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);
			items.when(() -> ItemStack.isSameItemSameComponents(c.baseCostACopy, base)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(true);

			assertTrue(target.matches(offer(result, base, bonus)));
		}
	}

	@Test
	void maxPriceMatchesEqualBaseCost() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			when(c.baseCostACopy.getCount()).thenReturn(40);
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.RESULT_AT_MOST_PRICE);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			when(base.getCount()).thenReturn(40);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);
			items.when(() -> ItemStack.isSameItemSameComponents(c.baseCostACopy, base)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(true);

			assertTrue(target.matches(offer(result, base, bonus)));
		}
	}

	@Test
	void maxPriceRejectsMoreExpensiveBaseCost() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			when(c.baseCostACopy.getCount()).thenReturn(40);
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.RESULT_AT_MOST_PRICE);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			when(base.getCount()).thenReturn(41);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);
			items.when(() -> ItemStack.isSameItemSameComponents(c.baseCostACopy, base)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(true);

			assertFalse(target.matches(offer(result, base, bonus)));
		}
	}

	@Test
	void maxPriceRejectsDifferentBaseCostItem() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			when(c.baseCostACopy.getCount()).thenReturn(40);
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.RESULT_AT_MOST_PRICE);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			when(base.getCount()).thenReturn(30);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);
			items.when(() -> ItemStack.isSameItemSameComponents(c.baseCostACopy, base)).thenReturn(false);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(true);

			assertFalse(target.matches(offer(result, base, bonus)));
		}
	}

	@Test
	void maxPriceRejectsDifferentCostB() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			when(c.baseCostACopy.getCount()).thenReturn(40);
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.RESULT_AT_MOST_PRICE);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			when(base.getCount()).thenReturn(30);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);
			items.when(() -> ItemStack.isSameItemSameComponents(c.baseCostACopy, base)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(false);

			assertFalse(target.matches(offer(result, base, bonus)));
		}
	}

	@Test
	void resultOnlyMatchesSameResultDespiteDifferentCosts() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.RESULT_ONLY);
			ItemStack result = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);

			assertTrue(target.matches(offer(result, mock(ItemStack.class), mock(ItemStack.class))));
		}
	}

	@Test
	void resultOnlyRejectsDifferentCountOrComponents() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.RESULT_ONLY);
			ItemStack result = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(false);

			assertFalse(target.matches(offer(result, c.baseCostACopy, c.costBCopy)));
		}
	}

	@Test
	void matchesNullOfferIsFalse() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.EXACT_OFFER);

			assertFalse(target.matches(null));
		}
	}

	@Test
	void captureCopiesStacksIndependentlyFromOriginalOffer() {
		try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
			Captured c = new Captured();
			TradeTarget target = TradeTarget.capture(c.source, TradeTarget.Mode.EXACT_OFFER);
			ItemStack result = mock(ItemStack.class);
			ItemStack base = mock(ItemStack.class);
			ItemStack bonus = mock(ItemStack.class);
			items.when(() -> ItemStack.matches(c.resultCopy, result)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.baseCostACopy, base)).thenReturn(true);
			items.when(() -> ItemStack.matches(c.costBCopy, bonus)).thenReturn(true);

			assertTrue(target.matches(offer(result, base, bonus)));
			verify(c.result).copy();
			verify(c.baseCostA).copy();
			verify(c.costB).copy();
		}
	}

	private static final class Captured {
		final ItemStack result = mock(ItemStack.class);
		final ItemStack baseCostA = mock(ItemStack.class);
		final ItemStack costB = mock(ItemStack.class);
		final ItemStack resultCopy = mock(ItemStack.class);
		final ItemStack baseCostACopy = mock(ItemStack.class);
		final ItemStack costBCopy = mock(ItemStack.class);
		final MerchantOffer source;

		Captured() {
			when(result.copy()).thenReturn(resultCopy);
			when(baseCostA.copy()).thenReturn(baseCostACopy);
			when(costB.copy()).thenReturn(costBCopy);
			source = offer(result, baseCostA, costB);
		}
	}

	private static MerchantOffer offer(ItemStack result, ItemStack baseCostA, ItemStack costB) {
		MerchantOffer offer = mock(MerchantOffer.class);
		when(offer.getResult()).thenReturn(result);
		when(offer.getBaseCostA()).thenReturn(baseCostA);
		when(offer.getCostB()).thenReturn(costB);
		return offer;
	}
}
