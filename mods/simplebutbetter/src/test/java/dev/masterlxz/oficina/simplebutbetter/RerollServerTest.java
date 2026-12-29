package dev.masterlxz.oficina.simplebutbetter;

import dev.masterlxz.oficina.simplebutbetter.mixin.AbstractVillagerAccessor;
import dev.masterlxz.oficina.simplebutbetter.mixin.MerchantMenuAccessor;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class RerollServerTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@BeforeEach
	void clearCooldownState() throws Exception {
		Field lastReroll = RerollServer.class.getDeclaredField("LAST_REROLL_TICK");
		lastReroll.setAccessible(true);
		((Map<?, ?>) lastReroll.get(null)).clear();
	}

	@Test
	void nonMerchantMenuIsIgnored() {
		Setup setup = new Setup();
		AbstractContainerMenu other = mock(AbstractContainerMenu.class);
		setup.player.containerMenu = other;
		RerollServer.handle(setup.player);
		verifyNoInteractions(other);
		verify(setup.menu, never()).stillValid(any());
		verify(setup.slot2, never()).set(any());
		verifyNoInteractions(setup.inventory);
	}

	@Test
	void staleMenuIsIgnored() {
		Setup setup = new Setup();
		Villager villager = setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		when(setup.menu.stillValid(setup.player)).thenReturn(false);
		RerollServer.handle(setup.player);
		verify(setup.menuAccessor(), never()).getTrader();
		verify(villager, never()).getOffers();
		verify(villager, never()).setOffers(any());
		verify(setup.slot2, never()).set(any());
		verifyNoInteractions(setup.inventory);
	}

	@Test
	void nonVillagerMerchantIsIgnored() {
		Setup setup = new Setup();
		when(setup.menuAccessor().getTrader()).thenReturn(mock(Merchant.class));
		RerollServer.handle(setup.player);
		verify(setup.slot2, never()).set(any());
		verifyNoInteractions(setup.inventory);
	}

	@Test
	void traderOwnedByAnotherPlayerIsIgnored() {
		Setup setup = new Setup();
		Villager villager = setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		when(villager.getTradingPlayer()).thenReturn(mock(ServerPlayer.class));
		RerollServer.handle(setup.player);
		verify(villager, never()).getOffers();
		verify(villager, never()).setOffers(any());
		verify(setup.player, never()).sendMerchantOffers(anyInt(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
		verify(setup.slot2, never()).set(any());
		verifyNoInteractions(setup.inventory);
	}

	@Test
	void villagerWithNullLevelIsIgnored() {
		assertVillagerOutsideServerLevelIsIgnored(null);
	}

	@Test
	void villagerInNonServerLevelIsIgnored() {
		assertVillagerOutsideServerLevelIsIgnored(mock(Level.class));
	}

	private static void assertVillagerOutsideServerLevelIsIgnored(Level level) {
		Setup setup = new Setup();
		Villager villager = setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		when(villager.level()).thenReturn(level);
		RerollServer.handle(setup.player);
		verify(villager, never()).getOffers();
		verify(villager, never()).setOffers(any());
		verify(setup.slot2, never()).set(any());
		verifyNoInteractions(setup.inventory);
	}

	@Test
	void abstractVillagerThatIsNeitherVillagerNorWanderingTraderIsIgnored() {
		Setup setup = new Setup();
		AbstractVillager villager = mock(AbstractVillager.class);
		MerchantOffers offers = Setup.offers(0);
		when(villager.getOffers()).thenReturn(offers);
		when(villager.getTradingPlayer()).thenReturn(setup.player);
		when(villager.level()).thenReturn(setup.serverLevel);
		when(setup.menuAccessor().getTrader()).thenReturn(villager);
		RerollServer.handle(setup.player);
		verify(villager, times(1)).getOffers();
		verify(setup.player, never()).sendMerchantOffers(anyInt(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
		verify(setup.slot2, never()).set(any());
		verifyNoInteractions(setup.inventory);
	}

	@Test
	void villagerWithNoneProfessionIsIgnored() {
		assertVillagerCannotReroll(Setup.profession(VillagerProfession.NONE), 1, 0, 0);
	}

	@Test
	void villagerWithNitwitProfessionIsIgnored() {
		assertVillagerCannotReroll(Setup.profession(VillagerProfession.NITWIT), 1, 0, 0);
	}

	@Test
	void villagerWithoutProfessionKeyIsIgnored() {
		assertVillagerCannotReroll(Setup.profession(null), 1, 0, 0);
	}

	@Test
	void villagerAtLevelTwoIsIgnored() {
		assertVillagerCannotReroll(Setup.profession(VillagerProfession.FARMER), 2, 0, 0);
	}

	@Test
	void villagerWithXpIsIgnored() {
		assertVillagerCannotReroll(Setup.profession(VillagerProfession.FARMER), 1, 5, 0);
	}

	@Test
	void villagerWithSecondOfferUsedIsIgnored() {
		assertVillagerCannotReroll(Setup.profession(VillagerProfession.FARMER), 1, 0, 0, 1);
	}

	@Test
	void villagerWithFirstOfferUsedIsIgnored() {
		assertVillagerCannotReroll(Setup.profession(VillagerProfession.FARMER), 1, 0, 1, 0);
	}

	private static void assertVillagerCannotReroll(
			Holder<VillagerProfession> profession, int level, int xp, int... offerUses) {
		Setup setup = new Setup();
		Villager villager = setup.villager(profession, level, xp, Setup.offers(offerUses));
		RerollServer.handle(setup.player);
		verify(villager, times(1)).getOffers();
		verify(villager, never()).setOffers(any());
		verify(setup.player, never()).sendMerchantOffers(anyInt(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
		verify(setup.slot2, never()).set(any());
		verifyNoInteractions(setup.inventory);
	}

	@Test
	void wanderingTraderWithSecondOfferUsedIsIgnored() {
		assertWanderingTraderWithUsedOfferIsIgnored(0, 1);
	}

	@Test
	void wanderingTraderWithFirstOfferUsedIsIgnored() {
		assertWanderingTraderWithUsedOfferIsIgnored(1, 0);
	}

	private static void assertWanderingTraderWithUsedOfferIsIgnored(int... offerUses) {
		Setup setup = new Setup();
		MerchantOffers offers = Setup.offers(offerUses);
		WanderingTrader trader = setup.wanderingTrader(offers, 0, false, true);
		RerollServer.handle(setup.player);
		verify(trader, times(1)).getOffers();
		verify(offers, never()).clear();
		verify((AbstractVillagerAccessor) trader, never()).invokeUpdateTrades(any());
		verify(setup.menu, never()).updateSellItem();
		verify(setup.player, never()).sendMerchantOffers(anyInt(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
		verify(setup.slot2, never()).set(any());
		verifyNoInteractions(setup.inventory);
	}

	@Test
	void freshVillagerRerollsInOrderThroughVanillaSetOffersAndGetOffers() {
		Setup setup = new Setup();
		Villager villager = setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0, 0));
		RerollServer.handle(setup.player);
		InOrder order = inOrder(villager);
		order.verify(villager).getOffers();
		order.verify(villager).setOffers(isNull());
		order.verify(villager).getOffers();
		verify(setup.slot2).set(ItemStack.EMPTY);
		verify(setup.menu, never()).updateSellItem();
		verify(setup.player, never()).sendMerchantOffers(anyInt(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
	}

	@Test
	void paymentSlotsAreReturnedAsCopiesAndResultIsClearedBeforeOffersChange() {
		Setup setup = new Setup();
		ItemStack payment0 = mock(ItemStack.class);
		ItemStack copy0 = mock(ItemStack.class);
		when(payment0.isEmpty()).thenReturn(false);
		when(payment0.copy()).thenReturn(copy0);
		when(setup.slot0.getItem()).thenReturn(payment0);

		ItemStack payment1 = mock(ItemStack.class);
		ItemStack copy1 = mock(ItemStack.class);
		when(payment1.isEmpty()).thenReturn(false);
		when(payment1.copy()).thenReturn(copy1);
		when(setup.slot1.getItem()).thenReturn(payment1);

		Villager villager = setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		RerollServer.handle(setup.player);

		InOrder order = inOrder(setup.slot0, setup.slot1, setup.slot2, setup.inventory, villager);
		order.verify(setup.slot0).set(ItemStack.EMPTY);
		order.verify(setup.inventory).placeItemBackInInventory(copy0, Prediction.SERVER_ONLY);
		order.verify(setup.slot1).set(ItemStack.EMPTY);
		order.verify(setup.inventory).placeItemBackInInventory(copy1, Prediction.SERVER_ONLY);
		order.verify(setup.slot2).set(ItemStack.EMPTY);
		order.verify(villager).setOffers(isNull());
		verifyNoMoreInteractions(setup.inventory);
	}

	@Test
	void emptyPaymentSlotsAreNotReturnedButResultIsCleared() {
		Setup setup = new Setup();
		setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		RerollServer.handle(setup.player);
		verifyNoInteractions(setup.inventory);
		verify(setup.slot0, never()).set(any());
		verify(setup.slot1, never()).set(any());
		verify(setup.slot2).set(ItemStack.EMPTY);
	}

	@Test
	void wanderingTraderRerollsAndSendsLevelOnePacketWithTraderValues() {
		Setup setup = new Setup();
		MerchantOffers offers = Setup.offers(0, 0);
		WanderingTrader trader = setup.wanderingTrader(offers, 42, true, false);
		RerollServer.handle(setup.player);

		AbstractVillagerAccessor accessor = (AbstractVillagerAccessor) trader;
		InOrder order = inOrder(setup.slot2, offers, accessor, setup.menu, setup.player);
		order.verify(setup.slot2).set(ItemStack.EMPTY);
		order.verify(offers).clear();
		order.verify(accessor).invokeUpdateTrades(setup.serverLevel);
		order.verify(setup.menu).updateSellItem();
		order.verify(setup.player).sendMerchantOffers(7, offers, 1, 42, true, false);
	}

	@Test
	void wanderingTraderPacketUsesFalseProgressAndTrueRestockFromTrader() {
		Setup setup = new Setup();
		MerchantOffers offers = Setup.offers(0);
		setup.wanderingTrader(offers, 9, false, true);
		RerollServer.handle(setup.player);
		verify(setup.player).sendMerchantOffers(7, offers, 1, 9, false, true);
	}

	@Test
	void secondRerollWithinCooldownIsIgnored() {
		Setup setup = new Setup();
		Villager villager = setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		RerollServer.handle(setup.player);
		RerollServer.handle(setup.player);
		verify(setup.slot2, times(1)).set(ItemStack.EMPTY);
		verify(villager, times(1)).setOffers(isNull());
	}

	@Test
	void rerollIsAllowedExactlyAtMinimumInterval() {
		Setup setup = new Setup();
		setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		RerollServer.handle(setup.player);
		when(setup.serverLevel.getGameTime()).thenReturn(103L);
		RerollServer.handle(setup.player);
		verify(setup.slot2, times(1)).set(ItemStack.EMPTY);
		when(setup.serverLevel.getGameTime()).thenReturn(104L);
		RerollServer.handle(setup.player);
		verify(setup.slot2, times(2)).set(ItemStack.EMPTY);
	}

	@Test
	void cooldownAppliesWhenFirstRerollHappensAtTickZero() {
		Setup setup = new Setup();
		when(setup.serverLevel.getGameTime()).thenReturn(0L);
		Villager villager = setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		RerollServer.handle(setup.player);
		when(setup.serverLevel.getGameTime()).thenReturn(1L);
		RerollServer.handle(setup.player);
		verify(setup.slot2, times(1)).set(ItemStack.EMPTY);
		verify(villager, times(1)).setOffers(isNull());
	}

	@Test
	void cooldownIsPerPlayer() {
		Setup first = new Setup();
		first.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		RerollServer.handle(first.player);

		Setup second = new Setup();
		second.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		RerollServer.handle(second.player);

		verify(first.slot2, times(1)).set(ItemStack.EMPTY);
		verify(second.slot2, times(1)).set(ItemStack.EMPTY);
	}

	@Test
	void refusedAttemptDoesNotStartCooldown() {
		Setup setup = new Setup();
		setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0, 1));
		RerollServer.handle(setup.player);
		verify(setup.slot2, never()).set(any());

		setup.villager(Setup.profession(VillagerProfession.FARMER), 1, 0, Setup.offers(0));
		RerollServer.handle(setup.player);
		verify(setup.slot2).set(ItemStack.EMPTY);
	}

	private static final class Setup {
		final ServerPlayer player = mock(ServerPlayer.class);
		final MerchantMenu menu = mock(MerchantMenu.class, withSettings().extraInterfaces(MerchantMenuAccessor.class));
		final ServerLevel serverLevel = mock(ServerLevel.class);
		final Inventory inventory = mock(Inventory.class);
		final Slot slot0 = mock(Slot.class);
		final Slot slot1 = mock(Slot.class);
		final Slot slot2 = mock(Slot.class);

		Setup() {
			player.containerMenu = menu;
			setFieldValue(menu, AbstractContainerMenu.class, "containerId", 7);
			when(player.getInventory()).thenReturn(inventory);
			when(menu.stillValid(player)).thenReturn(true);
			when(menu.getSlot(0)).thenReturn(slot0);
			when(menu.getSlot(1)).thenReturn(slot1);
			when(menu.getSlot(2)).thenReturn(slot2);
			when(slot0.getItem()).thenReturn(ItemStack.EMPTY);
			when(slot1.getItem()).thenReturn(ItemStack.EMPTY);
			when(serverLevel.getGameTime()).thenReturn(100L);
		}

		private static void setFieldValue(Object target, Class<?> declaringClass, String name, Object value) {
			try {
				var field = declaringClass.getDeclaredField(name);
				field.setAccessible(true);
				field.set(target, value);
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		}

		MerchantMenuAccessor menuAccessor() {
			return (MerchantMenuAccessor) menu;
		}

		Villager villager(Holder<VillagerProfession> profession, int levelNumber, int xp, MerchantOffers offers) {
			Villager villager = mock(Villager.class);
			VillagerData data = mock(VillagerData.class);
			when(data.level()).thenReturn(levelNumber);
			when(data.profession()).thenReturn(profession);
			when(villager.getVillagerData()).thenReturn(data);
			when(villager.getVillagerXp()).thenReturn(xp);
			when(villager.getOffers()).thenReturn(offers);
			when(villager.getTradingPlayer()).thenReturn(player);
			when(villager.level()).thenReturn(serverLevel);
			when(menuAccessor().getTrader()).thenReturn(villager);
			return villager;
		}

		WanderingTrader wanderingTrader(MerchantOffers offers, int xp, boolean showProgressBar, boolean canRestock) {
			WanderingTrader trader = mock(WanderingTrader.class, withSettings().extraInterfaces(AbstractVillagerAccessor.class));
			when(trader.getOffers()).thenReturn(offers);
			when(trader.getVillagerXp()).thenReturn(xp);
			when(trader.showProgressBar()).thenReturn(showProgressBar);
			when(trader.canRestock()).thenReturn(canRestock);
			when(trader.getTradingPlayer()).thenReturn(player);
			when(trader.level()).thenReturn(serverLevel);
			when(menuAccessor().getTrader()).thenReturn(trader);
			return trader;
		}

		@SuppressWarnings("unchecked")
		static Holder<VillagerProfession> profession(ResourceKey<VillagerProfession> key) {
			Holder.Reference<VillagerProfession> holder = mock(Holder.Reference.class);
			when(holder.unwrapKey()).thenReturn(Optional.ofNullable(key));
			return holder;
		}

		static MerchantOffers offers(int... uses) {
			MerchantOffers offers = mock(MerchantOffers.class);
			List<MerchantOffer> list = new ArrayList<>();
			for (int use : uses) {
				MerchantOffer offer = mock(MerchantOffer.class);
				when(offer.getUses()).thenReturn(use);
				list.add(offer);
			}
			when(offers.iterator()).thenAnswer(invocation -> list.iterator());
			when(offers.isEmpty()).thenReturn(list.isEmpty());
			return offers;
		}
	}
}
