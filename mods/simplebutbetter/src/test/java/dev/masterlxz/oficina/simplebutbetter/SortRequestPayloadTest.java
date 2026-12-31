package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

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
	void payloadTypeIsTheDeclaredType() {
		assertSame(SortRequestPayload.TYPE, new SortRequestPayload(SortMode.ROWS).type());
	}

	@Test
	void codecRoundTripsRowsAndColumns() {
		assertEquals(SortMode.ROWS, roundTrip(SortMode.ROWS, false));
		assertEquals(SortMode.COLUMNS, roundTrip(SortMode.COLUMNS, true));
	}

	private static SortMode roundTrip(SortMode mode, boolean expectedWire) {
		RegistryFriendlyByteBuf buffer = mock(RegistryFriendlyByteBuf.class);
		SortRequestPayload.CODEC.encode(buffer, new SortRequestPayload(mode));
		ArgumentCaptor<Boolean> written = ArgumentCaptor.forClass(Boolean.class);
		verify(buffer).writeBoolean(written.capture());
		assertEquals(expectedWire, written.getValue().booleanValue());
		when(buffer.readBoolean()).thenReturn(written.getValue());
		return SortRequestPayload.CODEC.decode(buffer).mode();
	}
}
