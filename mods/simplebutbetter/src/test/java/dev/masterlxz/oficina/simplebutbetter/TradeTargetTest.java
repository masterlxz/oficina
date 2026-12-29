package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TradeTargetTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void exactOfferMatchesSameResultAndBaseCosts() {
		ItemStack result = stack(Items.BOOK, 1);
		TradeTarget target = TradeTarget.capture(
				offer(result, stack(Items.EMERALD, 5), stack(Items.DIAMOND, 1)),
				TradeTarget.Mode.EXACT_OFFER);

		assertEquals(TradeTarget.Mode.EXACT_OFFER, target.mode());
		assertTrue(target.matches(offer(stack(Items.BOOK, 1), stack(Items.EMERALD, 5), stack(Items.DIAMOND, 1))));
	}

	@Test
	void exactOfferRejectsDifferentBaseCostACount() {
		TradeTarget target = TradeTarget.capture(
				offer(stack(Items.BOOK, 1), stack(Items.EMERALD, 5), ItemStack.EMPTY),
				TradeTarget.Mode.EXACT_OFFER);

		assertFalse(target.matches(offer(stack(Items.BOOK, 1), stack(Items.EMERALD, 6), ItemStack.EMPTY)));
	}

	@Test
	void exactOfferRejectsDifferentCostB() {
		TradeTarget target = TradeTarget.capture(
				offer(stack(Items.BOOK, 1), stack(Items.EMERALD, 5), stack(Items.DIAMOND, 1)),
				TradeTarget.Mode.EXACT_OFFER);

		assertFalse(target.matches(offer(stack(Items.BOOK, 1), stack(Items.EMERALD, 5), stack(Items.DIAMOND, 2))));
	}

	@Test
	void exactOfferRejectsDifferentResultComponents() {
		ItemStack named = stack(Items.BOOK, 1);
		named.set(DataComponents.CUSTOM_NAME, Component.literal("Mending"));
		TradeTarget target = TradeTarget.capture(
				offer(named, stack(Items.EMERALD, 5), ItemStack.EMPTY),
				TradeTarget.Mode.EXACT_OFFER);

		ItemStack plain = stack(Items.BOOK, 1);
		plain.set(DataComponents.CUSTOM_NAME, Component.literal("Other"));
		assertFalse(target.matches(offer(plain, stack(Items.EMERALD, 5), ItemStack.EMPTY)));
	}

	@Test
	void maxPriceMatchesSameResultAndCheaperBaseCost() {
		ItemStack named = namedBook("Mending");
		TradeTarget target = TradeTarget.capture(
				offer(named, stack(Items.EMERALD, 40), stack(Items.DIAMOND, 1)),
				TradeTarget.Mode.RESULT_AT_MOST_PRICE);

		assertTrue(target.matches(offer(namedBook("Mending"), stack(Items.EMERALD, 30), stack(Items.DIAMOND, 1))));
	}

	@Test
	void maxPriceRejectsMoreExpensiveBaseCost() {
		TradeTarget target = TradeTarget.capture(
				offer(namedBook("Mending"), stack(Items.EMERALD, 40), ItemStack.EMPTY),
				TradeTarget.Mode.RESULT_AT_MOST_PRICE);

		assertFalse(target.matches(offer(namedBook("Mending"), stack(Items.EMERALD, 41), ItemStack.EMPTY)));
	}

	@Test
	void maxPriceRejectsDifferentBaseCostItem() {
		TradeTarget target = TradeTarget.capture(
				offer(namedBook("Mending"), stack(Items.EMERALD, 40), ItemStack.EMPTY),
				TradeTarget.Mode.RESULT_AT_MOST_PRICE);

		assertFalse(target.matches(offer(namedBook("Mending"), stack(Items.DIAMOND, 40), ItemStack.EMPTY)));
	}

	@Test
	void maxPriceRejectsDifferentCostB() {
		TradeTarget target = TradeTarget.capture(
				offer(namedBook("Mending"), stack(Items.EMERALD, 40), stack(Items.DIAMOND, 1)),
				TradeTarget.Mode.RESULT_AT_MOST_PRICE);

		assertFalse(target.matches(offer(namedBook("Mending"), stack(Items.EMERALD, 30), ItemStack.EMPTY)));
	}

	@Test
	void resultOnlyMatchesSameResultDespiteDifferentCosts() {
		TradeTarget target = TradeTarget.capture(
				offer(namedBook("Mending"), stack(Items.EMERALD, 32), ItemStack.EMPTY),
				TradeTarget.Mode.RESULT_ONLY);

		assertTrue(target.matches(offer(namedBook("Mending"), stack(Items.EMERALD, 64), stack(Items.DIAMOND, 5))));
	}

	@Test
	void resultOnlyRejectsDifferentCountOrComponents() {
		TradeTarget target = TradeTarget.capture(
				offer(namedBook("Mending"), stack(Items.EMERALD, 32), ItemStack.EMPTY),
				TradeTarget.Mode.RESULT_ONLY);

		assertFalse(target.matches(offer(stack(Items.BOOK, 2), stack(Items.EMERALD, 32), ItemStack.EMPTY)));
		TradeTarget named = TradeTarget.capture(
				offer(namedBook("Mending"), stack(Items.EMERALD, 32), ItemStack.EMPTY),
				TradeTarget.Mode.RESULT_ONLY);
		assertFalse(named.matches(offer(namedBook("Silk Touch"), stack(Items.EMERALD, 32), ItemStack.EMPTY)));
	}

	@Test
	void captureCopiesStacksIndependentlyFromOriginalOffer() {
		ItemStack result = stack(Items.BOOK, 1);
		ItemStack base = stack(Items.EMERALD, 3);
		TradeTarget target = TradeTarget.capture(
				offer(result, base, ItemStack.EMPTY),
				TradeTarget.Mode.EXACT_OFFER);

		result.setCount(9);
		base.setCount(7);

		assertFalse(target.matches(offer(result, base, ItemStack.EMPTY)));
		assertTrue(target.matches(offer(stack(Items.BOOK, 1), stack(Items.EMERALD, 3), ItemStack.EMPTY)));
	}

	private static ItemStack namedBook(String name) {
		ItemStack stack = stack(Items.BOOK, 1);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
		return stack;
	}

	private static ItemStack stack(Item item, int count) {
		return new ItemStack(item, count);
	}

	private static MerchantOffer offer(ItemStack result, ItemStack baseCostA, ItemStack costB) {
		MerchantOffer offer = mock(MerchantOffer.class);
		when(offer.getResult()).thenReturn(result);
		when(offer.getBaseCostA()).thenReturn(baseCostA);
		when(offer.getCostB()).thenReturn(costB);
		return offer;
	}
}
