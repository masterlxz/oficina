package dev.masterlxz.oficina.simplebutbetter;

import dev.masterlxz.oficina.simplebutbetter.mixin.AbstractVillagerAccessor;
import dev.masterlxz.oficina.simplebutbetter.mixin.MerchantMenuAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import java.util.Map;
import java.util.WeakHashMap;

/** Authoritative reroll: only accepts a fresh merchant screen opened by this player. */
public final class RerollServer {
	private static final Map<ServerPlayer, Long> LAST_REROLL_TICK = new WeakHashMap<>();

	private RerollServer() {
	}

	public static void handle(ServerPlayer player) {
		if (!(player.containerMenu instanceof MerchantMenu menu)) {
			return;
		}
		if (!menu.stillValid(player)) {
			return;
		}

		Merchant trader = ((MerchantMenuAccessor) menu).getTrader();
		if (!(trader instanceof AbstractVillager villager)) {
			return;
		}
		if (villager.getTradingPlayer() != player) {
			return;
		}
		if (!(villager.level() instanceof ServerLevel level)) {
			return;
		}
		if (!canReroll(villager)) {
			LAST_REROLL_TICK.put(player, level.getGameTime());
			return;
		}
		long nowTick = level.getGameTime();
		if (RerollRules.withinCooldown(nowTick, LAST_REROLL_TICK.getOrDefault(player, -1L))) {
			return;
		}

		returnTradeInputs(menu, player);

		if (villager instanceof Villager normal) {
			normal.setOffers(null);
			normal.getOffers();
		} else if (villager instanceof WanderingTrader wandering) {
			MerchantOffers offers = wandering.getOffers();
			offers.clear();
			((AbstractVillagerAccessor) wandering).invokeUpdateTrades(level);
			menu.updateSellItem();
			// The server MerchantMenu keeps 0/false defaults; vanilla opens wandering traders at level 1.
			player.sendMerchantOffers(
					menu.containerId,
					offers,
					1,
					wandering.getVillagerXp(),
					wandering.showProgressBar(),
					wandering.canRestock());
		}
		LAST_REROLL_TICK.put(player, nowTick);
	}

	private static boolean canReroll(AbstractVillager villager) {
		boolean anyUsed = anyOfferUsed(villager.getOffers());
		if (villager instanceof Villager normal) {
			return RerollRules.canRerollVillager(
					hasProfession(normal),
					normal.getVillagerData().level(),
					normal.getVillagerXp(),
					anyUsed);
		}
		if (villager instanceof WanderingTrader) {
			return RerollRules.canRerollWanderingTrader(anyUsed);
		}
		return false;
	}

	private static boolean hasProfession(Villager villager) {
		var key = villager.getVillagerData().profession().unwrapKey().orElse(null);
		return key != null && !key.equals(VillagerProfession.NONE) && !key.equals(VillagerProfession.NITWIT);
	}

	private static boolean anyOfferUsed(MerchantOffers offers) {
		for (MerchantOffer offer : offers) {
			if (offer.getUses() > 0) {
				return true;
			}
		}
		return false;
	}

	/** Returns payment slot items before the offers disappear, so nothing is lost or duplicated. */
	private static void returnTradeInputs(MerchantMenu menu, ServerPlayer player) {
		for (int slotIndex = 0; slotIndex < 2; slotIndex++) {
			ItemStack stack = menu.getSlot(slotIndex).getItem();
			if (!stack.isEmpty()) {
				ItemStack copy = stack.copy();
				menu.getSlot(slotIndex).set(ItemStack.EMPTY);
				player.getInventory().placeItemBackInInventory(copy, Prediction.SERVER_ONLY);
			}
		}
		menu.getSlot(2).set(ItemStack.EMPTY);
	}
}
