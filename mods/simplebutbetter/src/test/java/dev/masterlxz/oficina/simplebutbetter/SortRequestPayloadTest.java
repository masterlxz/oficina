package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SortRequestPayloadTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void typeIdUsesModNamespaceAndSortPath() {
		assertEquals("simplebutbetter:sort", SortRequestPayload.TYPE.id().toString());
	}

	@Test
	void payloadTypeIsTheRegisteredType() {
		assertSame(SortRequestPayload.TYPE, new SortRequestPayload(SortMode.ROWS).type());
	}

	@Test
	void codecWritesColumnsAsTrueAndDecodesIt() {
		RegistryFriendlyByteBuf buffer = mock(RegistryFriendlyByteBuf.class);

		SortRequestPayload.CODEC.encode(buffer, new SortRequestPayload(SortMode.COLUMNS));

		verify(buffer).writeBoolean(true);
		when(buffer.readBoolean()).thenReturn(true);
		assertEquals(SortMode.COLUMNS, SortRequestPayload.CODEC.decode(buffer).mode());
	}

	@Test
	void codecWritesRowsAsFalseAndDecodesThem() {
		RegistryFriendlyByteBuf buffer = mock(RegistryFriendlyByteBuf.class);

		SortRequestPayload.CODEC.encode(buffer, new SortRequestPayload(SortMode.ROWS));

		verify(buffer).writeBoolean(false);
		when(buffer.readBoolean()).thenReturn(false);
		assertEquals(SortMode.ROWS, SortRequestPayload.CODEC.decode(buffer).mode());
	}
}
