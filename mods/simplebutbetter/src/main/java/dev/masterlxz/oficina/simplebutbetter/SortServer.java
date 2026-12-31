package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Authoritative container sort: validates the open menu and writes a sorted copy back. */
public final class SortServer {
	private SortServer() {
	}

	public static void handle(ServerPlayer player, SortMode mode) {
		if (mode == null) {
			return;
		}
		if (!(player.containerMenu instanceof AbstractContainerMenu menu)) {
			return;
		}
		SortRules.ContainerScope scope = SortRules.containerScope(menu);
		if (scope == null) {
			return;
		}
		if (!menu.stillValid(player)) {
			return;
		}
		List<ItemStack> stacks = new ArrayList<>(scope.slots());
		for (int i = 0; i < scope.slots(); i++) {
			stacks.add(menu.getSlot(i).getItem().copy());
		}
		List<ItemStack> sorted = SortRules.sort(stacks, scope, mode);
		for (int i = 0; i < scope.slots() - 1; i++) {
			menu.getSlot(i).set(sorted.get(i));
		}
		menu.broadcastChanges();
	}
}
