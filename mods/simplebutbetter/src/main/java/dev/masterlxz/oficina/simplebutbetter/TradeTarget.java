package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;

import java.util.Objects;

/** Snapshot of a merchant offer used as the auto-reroll target. */
public final class TradeTarget {
	public enum Mode {
		RESULT_ONLY,
		RESULT_AT_MOST_PRICE,
		EXACT_OFFER
	}

	private final Mode mode;
	private final ItemStack result;
	private final ItemStack baseCostA;
	private final ItemStack costB;

	private TradeTarget(Mode mode, ItemStack result, ItemStack baseCostA, ItemStack costB) {
		this.mode = mode;
		this.result = result;
		this.baseCostA = baseCostA;
		this.costB = costB;
	}

	public static TradeTarget capture(MerchantOffer offer, Mode mode) {
		Objects.requireNonNull(offer, "offer");
		Objects.requireNonNull(mode, "mode");
		return new TradeTarget(
				mode,
				offer.getResult().copy(),
				offer.getBaseCostA().copy(),
				offer.getCostB().copy());
	}

	public Mode mode() {
		return mode;
	}

	public boolean matches(MerchantOffer offer) {
		if (offer == null || !ItemStack.matches(result, offer.getResult())) {
			return false;
		}
		return switch (mode) {
			case RESULT_ONLY -> ItemStack.matches(baseCostA, offer.getBaseCostA());
			case RESULT_AT_MOST_PRICE -> ItemStack.isSameItemSameComponents(baseCostA, offer.getBaseCostA())
					&& offer.getBaseCostA().getCount() <= baseCostA.getCount()
					&& ItemStack.matches(costB, offer.getCostB());
			case EXACT_OFFER -> ItemStack.matches(baseCostA, offer.getBaseCostA())
					&& ItemStack.matches(costB, offer.getCostB());
		};
	}
}
