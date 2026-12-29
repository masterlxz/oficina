package dev.masterlxz.oficina.simplebutbetter;

/** Pure eligibility rules for rerolling trades. */
public final class RerollRules {
	public static final int MIN_REROLL_INTERVAL_TICKS = 4;

	private RerollRules() {
	}

	public static boolean withinCooldown(long nowTick, long lastRerollTick) {
		return lastRerollTick >= 0 && nowTick - lastRerollTick < MIN_REROLL_INTERVAL_TICKS;
	}

	public static boolean canRerollVillager(boolean hasProfession, int level, int xp, boolean anyOfferUsed) {
		return hasProfession && level == 1 && xp == 0 && !anyOfferUsed;
	}

	/** Vanilla has no villager XP for a wandering trader; offer usage is the only lock. */
	public static boolean canRerollWanderingTrader(boolean anyOfferUsed) {
		return !anyOfferUsed;
	}

	public static boolean canShowButton(int level, int xp, boolean anyOfferUsed, boolean hasOffers) {
		return hasOffers && level == 1 && xp <= 0 && !anyOfferUsed;
	}
}
