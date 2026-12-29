package dev.masterlxz.oficina.simplebutbetter;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RerollRulesTest {
	@Test
	void freshNoviceVillagerCanReroll() {
		assertTrue(RerollRules.canRerollVillager(true, 1, 0, false));
	}

	@Test
	void tradedVillagerCannotReroll() {
		assertFalse(RerollRules.canRerollVillager(true, 1, 1, false));
		assertFalse(RerollRules.canRerollVillager(true, 1, -1, false));
		assertFalse(RerollRules.canRerollVillager(true, 1, 0, true));
		assertFalse(RerollRules.canRerollVillager(true, 0, 0, false));
		assertFalse(RerollRules.canRerollVillager(true, 2, 0, false));
	}

	@Test
	void villagerWithoutValidProfessionCannotReroll() {
		assertFalse(RerollRules.canRerollVillager(false, 1, 0, false));
	}

	@Test
	void freshWanderingTraderCanReroll() {
		assertTrue(RerollRules.canRerollWanderingTrader(false));
	}

	@Test
	void tradedWanderingTraderCannotReroll() {
		assertFalse(RerollRules.canRerollWanderingTrader(true));
	}

	@Test
	void buttonShowsOnlyWhenFreshAndHasOffers() {
		assertTrue(RerollRules.canShowButton(1, 0, false, true));
		assertFalse(RerollRules.canShowButton(1, 0, false, false));
		assertFalse(RerollRules.canShowButton(0, 0, false, true));
		assertFalse(RerollRules.canShowButton(2, 0, false, true));
		assertFalse(RerollRules.canShowButton(1, 1, false, true));
		assertFalse(RerollRules.canShowButton(1, -1, false, true));
		assertFalse(RerollRules.canShowButton(1, 0, true, true));
	}

	@Test
	void rerollHasMinimumIntervalPerPlayer() {
		assertFalse(RerollRules.withinCooldown(100, -1));
		assertFalse(RerollRules.withinCooldown(100, 96));
		assertFalse(RerollRules.withinCooldown(100, 95));
		assertTrue(RerollRules.withinCooldown(100, 97));
		assertTrue(RerollRules.withinCooldown(100, 99));
	}

	@Test
	void cooldownAppliesAtTickZero() {
		assertTrue(RerollRules.withinCooldown(0, 0));
		assertTrue(RerollRules.withinCooldown(1, 0));
		assertFalse(RerollRules.withinCooldown(4, 0));
	}
}
