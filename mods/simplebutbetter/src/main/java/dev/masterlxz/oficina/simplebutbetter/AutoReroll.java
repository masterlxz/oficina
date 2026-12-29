package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

/** Client-side auto-reroll loop state: one reroll request every cooldown interval until match. */
public final class AutoReroll {
	public enum Step {
		NONE,
		SEND_REQUEST,
		MATCHED,
		STOPPED
	}

	private TradeTarget target;
	private MerchantOffers observedOffers;
	private int ticksUntilRequest;
	private boolean active;

	public boolean start(TradeTarget target, MerchantOffers currentOffers) {
		if (target == null || currentOffers == null) {
			return false;
		}
		this.target = target;
		this.observedOffers = currentOffers;
		this.ticksUntilRequest = 0;
		this.active = true;
		return true;
	}

	public void stop() {
		this.active = false;
		this.target = this.target;
		this.observedOffers = null;
		this.ticksUntilRequest = 0;
	}

	public boolean isActive() {
		return active;
	}

	public TradeTarget target() {
		return target;
	}

	public Step tick(MerchantOffers offers, boolean eligible) {
		if (!active) {
			return Step.NONE;
		}
		if (!eligible || offers == null) {
			stop();
			return Step.STOPPED;
		}
		if (offers != observedOffers) {
			observedOffers = offers;
			if (hasMatchingOffer(offers)) {
				stop();
				return Step.MATCHED;
			}
		}
		if (ticksUntilRequest > 0) {
			ticksUntilRequest--;
			return Step.NONE;
		}
		ticksUntilRequest = RerollRules.MIN_REROLL_INTERVAL_TICKS - 1;
		return Step.SEND_REQUEST;
	}

	private boolean hasMatchingOffer(MerchantOffers offers) {
		for (MerchantOffer offer : offers) {
			if (target.matches(offer)) {
				return true;
			}
		}
		return false;
	}
}
