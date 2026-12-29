package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.world.item.trading.MerchantOffers;

/** Client-side auto-reroll loop state: one reroll request every cooldown interval until match. */
public final class AutoReroll {
	public enum Step {
		NONE,
		SEND_REQUEST,
		MATCHED,
		STOPPED
	}

	public boolean start(TradeTarget target, MerchantOffers currentOffers) {
		return false;
	}

	public void stop() {
	}

	public boolean isActive() {
		return false;
	}

	public TradeTarget target() {
		return null;
	}

	public Step tick(MerchantOffers offers, boolean eligible) {
		return Step.NONE;
	}
}
