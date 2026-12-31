package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Pure container sorting rules shared by client (eligibility) and server (authoritative sort). */
public final class SortRules {
	private SortRules() {
	}

	/** Grid geometry of a supported vanilla storage container. */
	public record ContainerScope(int slots, int columns, int rows) {
	}

	public static ContainerScope containerScope(AbstractContainerMenu menu) {
		return null;
	}

	public static List<ItemStack> sort(List<ItemStack> stacks, ContainerScope scope, SortMode mode) {
		return new ArrayList<>(stacks);
	}
}
