package dev.masterlxz.oficina.checkpoint.remote;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteCapabilityTest {
	@Test
	void startsUnknownAndBecomesVisibleOnlyWhenAllowedOrLegacy() {
		RemoteCapability capability = new RemoteCapability();
		assertEquals(RemoteCapability.Access.UNKNOWN, capability.access());
		assertFalse(capability.decided());
		assertFalse(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.allow(0);
		assertEquals(RemoteCapability.Access.ALLOWED, capability.access());
		assertTrue(capability.decided());
		assertTrue(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.deny(1);
		assertEquals(RemoteCapability.Access.DENIED, capability.access());
		assertTrue(capability.decided());
		assertFalse(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.legacy();
		assertEquals(RemoteCapability.Access.LEGACY, capability.access());
		assertTrue(capability.decided());
		assertTrue(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.allow(1);
		capability.reset();
		assertEquals(RemoteCapability.Access.UNKNOWN, capability.access());
		assertFalse(capability.decided());
		assertFalse(capability.visible());
		assertFalse(capability.hasFeature(1));
	}

	@Test
	void featuresAreReportedOnlyWhenAllowedAndMaskedTogether() {
		RemoteCapability capability = new RemoteCapability();
		capability.allow(1 | 2);
		assertTrue(capability.hasFeature(1));
		assertTrue(capability.hasFeature(2));
		assertTrue(capability.hasFeature(1 | 2));
		assertFalse(capability.hasFeature(4));
		assertFalse(capability.hasFeature(0));

		capability.legacy();
		assertFalse(capability.hasFeature(1 | 2));

		capability.deny(1 | 2);
		assertFalse(capability.hasFeature(1 | 2));

		capability.allow(-1);
		assertFalse(capability.hasFeature(1));
	}
}
