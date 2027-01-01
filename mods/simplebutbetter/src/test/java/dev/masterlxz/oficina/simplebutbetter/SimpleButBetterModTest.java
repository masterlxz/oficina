package dev.masterlxz.oficina.simplebutbetter;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings({"rawtypes", "unchecked"})
class SimpleButBetterModTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void onInitializeRegistersPayloadTypesAndReceivers() {
		try (MockedStatic<PayloadTypeRegistry> registryStatic = mockStatic(PayloadTypeRegistry.class);
				MockedStatic<ServerPlayNetworking> networking = mockStatic(ServerPlayNetworking.class)) {
			PayloadTypeRegistry registry = mock(PayloadTypeRegistry.class);
			registryStatic.when(PayloadTypeRegistry::serverboundPlay).thenReturn(registry);
			new SimpleButBetterMod().onInitialize();
			verify(registry).register(RerollRequestPayload.TYPE, RerollRequestPayload.CODEC);
			verify(registry).register(SortRequestPayload.TYPE, SortRequestPayload.CODEC);
			ArgumentCaptor<ServerPlayNetworking.PlayPayloadHandler> handlers =
					ArgumentCaptor.forClass(ServerPlayNetworking.PlayPayloadHandler.class);
			networking.verify(() -> ServerPlayNetworking.registerGlobalReceiver(eq(RerollRequestPayload.TYPE), handlers.capture()));
			networking.verify(() -> ServerPlayNetworking.registerGlobalReceiver(eq(SortRequestPayload.TYPE), handlers.capture()));
			assertEquals(2, handlers.getAllValues().size());
		}
	}

	@Test
	void rerollReceiverSchedulesHandleOnServerThread() {
		ServerPlayNetworking.Context context = mock(ServerPlayNetworking.Context.class);
		ServerPlayer player = mock(ServerPlayer.class);
		when(context.player()).thenReturn(player);
		MinecraftServer server = mock(MinecraftServer.class);
		when(context.server()).thenReturn(server);
		Runnable[] scheduled = new Runnable[1];
		doAnswer(invocation -> {
			scheduled[0] = invocation.getArgument(0);
			return null;
		}).when(server).execute(any(Runnable.class));

		try (MockedStatic<PayloadTypeRegistry> registryStatic = mockStatic(PayloadTypeRegistry.class);
				MockedStatic<ServerPlayNetworking> networking = mockStatic(ServerPlayNetworking.class);
				MockedStatic<RerollServer> reroll = mockStatic(RerollServer.class)) {
			PayloadTypeRegistry registry = mock(PayloadTypeRegistry.class);
			registryStatic.when(PayloadTypeRegistry::serverboundPlay).thenReturn(registry);
			new SimpleButBetterMod().onInitialize();
			ServerPlayNetworking.PlayPayloadHandler<RerollRequestPayload> handler =
					captureHandler(networking, RerollRequestPayload.TYPE);
			handler.receive(RerollRequestPayload.INSTANCE, context);
			verify(server).execute(any(Runnable.class));
			assertNotNull(scheduled[0]);
			reroll.verify(() -> RerollServer.handle(player), never());
			scheduled[0].run();
			reroll.verify(() -> RerollServer.handle(player));
		}
	}

	@Test
	void sortReceiverSchedulesHandleWithPayloadMode() {
		ServerPlayNetworking.Context context = mock(ServerPlayNetworking.Context.class);
		ServerPlayer player = mock(ServerPlayer.class);
		when(context.player()).thenReturn(player);
		MinecraftServer server = mock(MinecraftServer.class);
		when(context.server()).thenReturn(server);
		List<Runnable> scheduled = new ArrayList<>();
		doAnswer(invocation -> {
			scheduled.add(invocation.getArgument(0));
			return null;
		}).when(server).execute(any(Runnable.class));

		try (MockedStatic<PayloadTypeRegistry> registryStatic = mockStatic(PayloadTypeRegistry.class);
				MockedStatic<ServerPlayNetworking> networking = mockStatic(ServerPlayNetworking.class);
				MockedStatic<SortServer> sort = mockStatic(SortServer.class)) {
			PayloadTypeRegistry registry = mock(PayloadTypeRegistry.class);
			registryStatic.when(PayloadTypeRegistry::serverboundPlay).thenReturn(registry);
			new SimpleButBetterMod().onInitialize();
			ServerPlayNetworking.PlayPayloadHandler<SortRequestPayload> handler =
					captureHandler(networking, SortRequestPayload.TYPE);
			handler.receive(new SortRequestPayload(SortMode.ROWS), context);
			handler.receive(new SortRequestPayload(SortMode.COLUMNS), context);
			verify(server, times(2)).execute(any(Runnable.class));
			assertEquals(2, scheduled.size());
			sort.verify(() -> SortServer.handle(player, SortMode.ROWS), never());
			sort.verify(() -> SortServer.handle(player, SortMode.COLUMNS), never());
			scheduled.get(0).run();
			sort.verify(() -> SortServer.handle(player, SortMode.ROWS));
			sort.verify(() -> SortServer.handle(player, SortMode.COLUMNS), never());
			scheduled.get(1).run();
			sort.verify(() -> SortServer.handle(player, SortMode.COLUMNS));
		}
	}

	private static <T extends CustomPacketPayload> ServerPlayNetworking.PlayPayloadHandler<T> captureHandler(
			MockedStatic<ServerPlayNetworking> networking, CustomPacketPayload.Type<T> type) {
		ArgumentCaptor<ServerPlayNetworking.PlayPayloadHandler> captor =
				ArgumentCaptor.forClass(ServerPlayNetworking.PlayPayloadHandler.class);
		networking.verify(() -> ServerPlayNetworking.registerGlobalReceiver(eq(type), captor.capture()));
		return (ServerPlayNetworking.PlayPayloadHandler<T>) captor.getValue();
	}
}
