package dev.masterlxz.oficina.simplebutbetter;

/** Pure eligibility rules for rerolling trades. */
public final class RerollRules {
	private RerollRules() {
	}

	public static boolean canRerollVillager(boolean hasProfession, int level, int xp, boolean anyOfferUsed) {
		return false;
	}

	public static boolean canRerollWanderingTrader(int xp, boolean anyOfferUsed) {
		return false;
	}

	public static boolean canShowButton(int level, int xp, boolean anyOfferUsed, boolean hasOffers) {
		return false;
	}
}
