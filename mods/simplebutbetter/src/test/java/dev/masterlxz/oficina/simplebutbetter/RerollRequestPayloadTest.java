package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class RerollRequestPayloadTest {
	@Test
	void typeIdUsesModNamespaceAndRerollPath() {
		assertEquals(Identifier.fromNamespaceAndPath(SimpleButBetterMod.MOD_ID, "reroll"), RerollRequestPayload.TYPE.id());
	}

	@Test
	void codecWritesNothingAndDecodesTheSingleton() {
		RegistryFriendlyByteBuf buffer = mock(RegistryFriendlyByteBuf.class);
		RerollRequestPayload.CODEC.encode(buffer, RerollRequestPayload.INSTANCE);
		verifyNoInteractions(buffer);
		assertSame(RerollRequestPayload.INSTANCE, RerollRequestPayload.CODEC.decode(buffer));
	}
}
