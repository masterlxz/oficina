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
		assertFalse(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.allow(0);
		assertEquals(RemoteCapability.Access.ALLOWED, capability.access());
		assertTrue(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.deny(1);
		assertEquals(RemoteCapability.Access.DENIED, capability.access());
		assertFalse(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.legacy();
		assertEquals(RemoteCapability.Access.LEGACY, capability.access());
		assertTrue(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.allow(1);
		capability.reset();
		assertEquals(RemoteCapability.Access.UNKNOWN, capability.access());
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
		capability.allow(1 | 2 | 4);
		assertTrue(capability.hasFeature(4));
		assertTrue(capability.hasFeature(1 | 2 | 4));
		capability.allow(1);
		assertTrue(capability.hasFeature(1));
		assertFalse(capability.hasFeature(1 | 2));
		assertFalse(capability.hasFeature(4));

		capability.legacy();
		assertFalse(capability.hasFeature(1 | 2));

		capability.deny(1 | 2);
		assertFalse(capability.hasFeature(1 | 2));

		capability.allow(-1);
		assertFalse(capability.hasFeature(1));
	}

	@Test
	void applyMapsResponsesAndErrorsToTheAccessState() {
		RemoteCapability capability = new RemoteCapability();
		capability.apply(RemoteProtocol.Response.capability(true, 5), null);
		assertEquals(RemoteCapability.Access.ALLOWED, capability.access());
		assertTrue(capability.visible());
		assertTrue(capability.hasFeature(1 | 4));
		assertFalse(capability.hasFeature(2));

		capability.apply(RemoteProtocol.Response.capability(false, 3), null);
		assertEquals(RemoteCapability.Access.DENIED, capability.access());
		assertFalse(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.apply(RemoteProtocol.Response.error("You need cheats to use Checkpoints."), null);
		assertEquals(RemoteCapability.Access.DENIED, capability.access());
		assertFalse(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.apply(RemoteProtocol.Response.error("unknown error"), "unknown error");
		assertEquals(RemoteCapability.Access.LEGACY, capability.access());
		assertTrue(capability.visible());
		assertFalse(capability.hasFeature(1));

		capability.apply(null, null);
		assertEquals(RemoteCapability.Access.LEGACY, capability.access());
		assertTrue(capability.visible());

		capability.apply(null, "timeout");
		assertEquals(RemoteCapability.Access.LEGACY, capability.access());
		assertTrue(capability.visible());
	}
}
