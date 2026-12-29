package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.world.item.trading.MerchantOffer;

/** Snapshot of a merchant offer used as the auto-reroll target. */
public final class TradeTarget {
	public enum Mode {
		RESULT_ONLY,
		RESULT_AT_MOST_PRICE,
		EXACT_OFFER
	}

	private final Mode mode;

	private TradeTarget(Mode mode) {
		this.mode = mode;
	}

	public static TradeTarget capture(MerchantOffer offer, Mode mode) {
		return new TradeTarget(mode);
	}

	public Mode mode() {
		return mode;
	}

	public boolean matches(MerchantOffer offer) {
		return false;
	}
}
