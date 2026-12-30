package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class RerollRequestPayloadTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void typeIdUsesModNamespaceAndRerollPath() {
		assertEquals("simplebutbetter:reroll", RerollRequestPayload.TYPE.id().toString());
	}

	@Test
	void payloadTypeIsTheRegisteredType() {
		assertSame(RerollRequestPayload.TYPE, RerollRequestPayload.INSTANCE.type());
	}

	@Test
	void codecWritesAndReadsNothingAndDecodesTheSingleton() {
		RegistryFriendlyByteBuf buffer = mock(RegistryFriendlyByteBuf.class);
		RerollRequestPayload.CODEC.encode(buffer, RerollRequestPayload.INSTANCE);
		assertSame(RerollRequestPayload.INSTANCE, RerollRequestPayload.CODEC.decode(buffer));
		verifyNoInteractions(buffer);
	}
}
