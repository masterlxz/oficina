package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Pure container sorting rules shared by client (eligibility) and server (authoritative sort). */
public final class SortRules {
	private SortRules() {
	}

	/** Grid geometry of a supported vanilla storage container. */
	public record ContainerScope(int slots, int columns, int rows) {
		public ContainerScope {
			if (slots < 1 || columns < 1 || rows < 1 || (long) columns * rows != slots) {
				throw new IllegalArgumentException(
						"Invalid container scope: " + slots + " slots for " + columns + "x" + rows);
			}
		}
	}

	public static ContainerScope containerScope(AbstractContainerMenu menu) {
		if (menu instanceof ChestMenu chest) {
			int rows = chest.getRowCount();
			return new ContainerScope(rows * 9, 9, rows);
		}
		if (menu instanceof ShulkerBoxMenu) {
			return new ContainerScope(27, 9, 3);
		}
		if (menu instanceof HopperMenu) {
			return new ContainerScope(5, 5, 1);
		}
		if (menu instanceof DispenserMenu) {
			return new ContainerScope(9, 3, 3);
		}
		return null;
	}

	public static List<ItemStack> sort(List<ItemStack> stacks, ContainerScope scope, SortMode mode) {
		if (mode == null) {
			throw new IllegalArgumentException("Missing sort mode.");
		}
		if (stacks.size() != scope.slots()) {
			throw new IllegalArgumentException(
					"Expected " + scope.slots() + " stacks but got " + stacks.size());
		}
		List<Group> groups = new ArrayList<>();
		for (ItemStack stack : stacks) {
			if (stack == null || stack.isEmpty()) {
				continue;
			}
			int max = Math.max(1, stack.getMaxStackSize());
			if (stack.getCount() > max) {
				return new ArrayList<>(stacks);
			}
			Group match = null;
			for (Group group : groups) {
				if (ItemStack.isSameItemSameComponents(group.prototype, stack)) {
					match = group;
					break;
				}
			}
			if (match == null) {
				ItemStack prototype = stack.copy();
				prototype.setCount(1);
				match = new Group(prototype);
				groups.add(match);
			}
			match.total += stack.getCount();
		}
		long needed = 0;
		for (Group group : groups) {
			int max = Math.max(1, group.prototype.getMaxStackSize());
			needed += (group.total + max - 1L) / max;
		}
		if (needed > scope.slots()) {
			return new ArrayList<>(stacks);
		}
		groups.sort(Comparator.comparing(group -> itemId(group.prototype)));

		List<ItemStack> filled = new ArrayList<>();
		for (Group group : groups) {
			int max = Math.max(1, group.prototype.getMaxStackSize());
			int remaining = group.total;
			while (remaining > 0) {
				int count = Math.min(max, remaining);
				ItemStack out = group.prototype.copy();
				out.setCount(count);
				filled.add(out);
				remaining -= count;
			}
		}

		List<ItemStack> result = new ArrayList<>(scope.slots());
		for (int i = 0; i < scope.slots(); i++) {
			result.add(ItemStack.EMPTY);
		}
		if (mode == SortMode.ROWS) {
			for (int i = 0; i < filled.size(); i++) {
				result.set(i, filled.get(i));
			}
		} else {
			for (int k = 0; k < filled.size(); k++) {
				int row = k % scope.rows();
				int column = k / scope.rows();
				result.set(row * scope.columns() + column, filled.get(k));
			}
		}
		return result;
	}

	private static String itemId(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
	}

	private static final class Group {
		final ItemStack prototype;
		int total;

		Group(ItemStack prototype) {
			this.prototype = prototype;
		}
	}
}
