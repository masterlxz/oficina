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
		assertFalse(RerollRules.canRerollVillager(true, 1, 0, true));
		assertFalse(RerollRules.canRerollVillager(true, 2, 0, false));
	}

	@Test
	void villagerWithoutValidProfessionCannotReroll() {
		assertFalse(RerollRules.canRerollVillager(false, 1, 0, false));
	}

	@Test
	void freshWanderingTraderCanReroll() {
		assertTrue(RerollRules.canRerollWanderingTrader(0, false));
	}

	@Test
	void tradedWanderingTraderCannotReroll() {
		assertFalse(RerollRules.canRerollWanderingTrader(0, true));
		assertFalse(RerollRules.canRerollWanderingTrader(1, false));
	}

	@Test
	void buttonShowsOnlyWhenFreshAndHasOffers() {
		assertTrue(RerollRules.canShowButton(1, 0, false, true));
		assertFalse(RerollRules.canShowButton(1, 0, false, false));
		assertFalse(RerollRules.canShowButton(2, 0, false, true));
		assertFalse(RerollRules.canShowButton(1, 1, false, true));
		assertFalse(RerollRules.canShowButton(1, 0, true, true));
	}
}
