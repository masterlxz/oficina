package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SortRulesTest {
	private static final SortRules.ContainerScope LINEAR_9 = new SortRules.ContainerScope(9, 9, 1);
	private static final SortRules.ContainerScope CHEST_9X3 = new SortRules.ContainerScope(27, 9, 3);
	private static final SortRules.ContainerScope CHEST_9X6 = new SortRules.ContainerScope(54, 9, 6);
	private static final SortRules.ContainerScope DISPENSER_3X3 = new SortRules.ContainerScope(9, 3, 3);

	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void emptyContainerStaysEmpty() {
		List<ItemStack> sorted = SortRules.sort(emptySlots(9), LINEAR_9, SortMode.ROWS);

		assertEquals(9, sorted.size());
		assertTrue(sorted.stream().allMatch(ItemStack::isEmpty));
	}

	@Test
	void mergesAndSortsByItemId() {
		List<ItemStack> input = emptySlots(9);
		input.set(0, stack(Items.DIRT, 3));
		input.set(1, stack(Items.STONE, 5));
		input.set(2, stack(Items.DIRT, 10));

		List<ItemStack> sorted = SortRules.sort(input, LINEAR_9, SortMode.ROWS);

		List<ItemStack> expected = emptySlots(9);
		expected.set(0, stack(Items.DIRT, 13));
		expected.set(1, stack(Items.STONE, 5));
		assertStacks(expected, sorted);
	}

	@Test
	void splitsAtMaxStackSize() {
		List<ItemStack> input = emptySlots(9);
		input.set(0, stack(Items.STONE, 40));
		input.set(1, stack(Items.DIRT, 1));
		input.set(2, stack(Items.STONE, 40));

		List<ItemStack> sorted = SortRules.sort(input, LINEAR_9, SortMode.ROWS);

		List<ItemStack> expected = emptySlots(9);
		expected.set(0, stack(Items.DIRT, 1));
		expected.set(1, stack(Items.STONE, 64));
		expected.set(2, stack(Items.STONE, 16));
		assertStacks(expected, sorted);
	}

	@Test
	void sameItemDifferentComponentsStaySeparateAndStable() {
		ItemStack pickDamaged = new ItemStack(Items.DIAMOND_PICKAXE);
		pickDamaged.setDamageValue(1);
		ItemStack pickWorn = new ItemStack(Items.DIAMOND_PICKAXE);
		pickWorn.setDamageValue(2);
		List<ItemStack> input = emptySlots(9);
		input.set(0, pickDamaged);
		input.set(1, stack(Items.STONE, 2));
		input.set(2, pickWorn);

		List<ItemStack> sorted = SortRules.sort(input, LINEAR_9, SortMode.ROWS);

		List<ItemStack> expected = emptySlots(9);
		expected.set(0, pickDamaged);
		expected.set(1, pickWorn);
		expected.set(2, stack(Items.STONE, 2));
		assertStacks(expected, sorted);
	}

	@Test
	void nonStackableNeverMergeAboveOne() {
		List<ItemStack> input = emptySlots(9);
		input.set(0, new ItemStack(Items.DIAMOND_SWORD));
		input.set(1, new ItemStack(Items.DIAMOND_SWORD));

		List<ItemStack> sorted = SortRules.sort(input, LINEAR_9, SortMode.ROWS);

		List<ItemStack> expected = emptySlots(9);
		expected.set(0, new ItemStack(Items.DIAMOND_SWORD));
		expected.set(1, new ItemStack(Items.DIAMOND_SWORD));
		assertStacks(expected, sorted);
	}

	@Test
	void sortsByFullItemId() {
		List<ItemStack> input = emptySlots(9);
		input.set(0, stack(Items.STONE, 1));
		input.set(1, stack(Items.APPLE, 1));
		input.set(2, stack(Items.DIRT, 1));
		input.set(3, stack(Items.OAK_PLANKS, 1));
		input.set(4, stack(Items.OAK_LOG, 1));

		List<ItemStack> sorted = SortRules.sort(input, LINEAR_9, SortMode.ROWS);

		List<ItemStack> expected = emptySlots(9);
		expected.set(0, stack(Items.APPLE, 1));
		expected.set(1, stack(Items.DIRT, 1));
		expected.set(2, stack(Items.OAK_LOG, 1));
		expected.set(3, stack(Items.OAK_PLANKS, 1));
		expected.set(4, stack(Items.STONE, 1));
		assertStacks(expected, sorted);
	}

	@Test
	void preservesTotalsAndFillsFromStart() {
		ItemStack pickDamaged = new ItemStack(Items.DIAMOND_PICKAXE);
		pickDamaged.setDamageValue(1);
		ItemStack pickWorn = new ItemStack(Items.DIAMOND_PICKAXE);
		pickWorn.setDamageValue(2);
		List<ItemStack> input = emptySlots(27);
		input.set(4, stack(Items.DIRT, 20));
		input.set(9, stack(Items.STONE, 5));
		input.set(12, stack(Items.DIRT, 30));
		input.set(15, stack(Items.APPLE, 64));
		input.set(20, stack(Items.APPLE, 10));
		input.set(21, pickDamaged);
		input.set(22, pickWorn);
		input.set(26, stack(Items.OAK_LOG, 7));

		List<ItemStack> sorted = SortRules.sort(input, CHEST_9X3, SortMode.ROWS);

		assertEquals(27, sorted.size());
		assertEquals(74, totalOf(sorted, Items.APPLE));
		assertEquals(50, totalOf(sorted, Items.DIRT));
		assertEquals(7, totalOf(sorted, Items.OAK_LOG));
		assertEquals(5, totalOf(sorted, Items.STONE));
		assertEquals(1, countOfExact(sorted, pickDamaged));
		assertEquals(1, countOfExact(sorted, pickWorn));
		int firstEmpty = -1;
		for (int i = 0; i < sorted.size(); i++) {
			if (sorted.get(i).isEmpty()) {
				if (firstEmpty < 0) {
					firstEmpty = i;
				}
			} else {
				assertTrue(firstEmpty < 0, "occupied slot after an empty one at " + i);
			}
		}
	}

	@Test
	void rowsFillsRowMajor() {
		List<ItemStack> sorted = SortRules.sort(distinctInReverse(27), CHEST_9X3, SortMode.ROWS);

		List<ItemStack> expected = emptySlots(27);
		List<Item> ordered = sortedDistinctItems();
		for (int i = 0; i < ordered.size(); i++) {
			expected.set(i, stack(ordered.get(i), 1));
		}
		assertStacks(expected, sorted);
	}

	@Test
	void columnsFillsColumnMajor() {
		List<ItemStack> sorted = SortRules.sort(distinctInReverse(27), CHEST_9X3, SortMode.COLUMNS);

		List<ItemStack> expected = emptySlots(27);
		List<Integer> expectedSlots = List.of(0, 9, 18, 1, 10, 19, 2, 11, 20);
		List<Item> ordered = sortedDistinctItems();
		for (int k = 0; k < ordered.size(); k++) {
			expected.set(expectedSlots.get(k), stack(ordered.get(k), 1));
		}
		assertStacks(expected, sorted);
	}

	@Test
	void columnsUsesDoubleChestSixRows() {
		List<ItemStack> sorted = SortRules.sort(distinctInReverse(54), CHEST_9X6, SortMode.COLUMNS);

		List<ItemStack> expected = emptySlots(54);
		List<Integer> expectedSlots = List.of(0, 9, 18, 27, 36, 45, 1, 10, 19);
		List<Item> ordered = sortedDistinctItems();
		for (int k = 0; k < ordered.size(); k++) {
			expected.set(expectedSlots.get(k), stack(ordered.get(k), 1));
		}
		assertStacks(expected, sorted);
	}

	@Test
	void columnsUsesThreeByThreeGeometry() {
		List<ItemStack> input = emptySlots(9);
		input.set(0, stack(Items.DIRT, 1));
		input.set(1, stack(Items.COAL, 1));
		input.set(2, stack(Items.APPLE, 1));
		input.set(3, stack(Items.DIAMOND, 1));

		List<ItemStack> sorted = SortRules.sort(input, DISPENSER_3X3, SortMode.COLUMNS);

		List<ItemStack> expected = emptySlots(9);
		expected.set(0, stack(Items.APPLE, 1));
		expected.set(3, stack(Items.COAL, 1));
		expected.set(6, stack(Items.DIAMOND, 1));
		expected.set(1, stack(Items.DIRT, 1));
		assertStacks(expected, sorted);
	}

	@Test
	void overstackedInputIsReturnedUnchanged() {
		ItemStack overstacked = new ItemStack(Items.DIAMOND_SWORD);
		overstacked.setCount(2);
		List<ItemStack> input = emptySlots(9);
		input.set(0, stack(Items.STONE, 5));
		input.set(1, overstacked);

		List<ItemStack> sorted = SortRules.sort(input, LINEAR_9, SortMode.ROWS);

		assertStacks(input, sorted);
	}

	@Test
	void nullModeIsRejected() {
		assertThrows(IllegalArgumentException.class,
				() -> SortRules.sort(emptySlots(9), LINEAR_9, null));
	}

	@Test
	void invalidScopeGeometryIsRejected() {
		assertThrows(IllegalArgumentException.class, () -> new SortRules.ContainerScope(9, 9, 0));
		assertThrows(IllegalArgumentException.class, () -> new SortRules.ContainerScope(10, 3, 3));
		assertThrows(IllegalArgumentException.class, () -> new SortRules.ContainerScope(0, 3, 3));
	}

	@Test
	void scopesMatchSupportedVanillaMenus() {
		ChestMenu single = mock(ChestMenu.class);
		when(single.getRowCount()).thenReturn(3);
		ChestMenu doubled = mock(ChestMenu.class);
		when(doubled.getRowCount()).thenReturn(6);

		assertEquals(new SortRules.ContainerScope(27, 9, 3), SortRules.containerScope(single));
		assertEquals(new SortRules.ContainerScope(54, 9, 6), SortRules.containerScope(doubled));
		assertEquals(new SortRules.ContainerScope(27, 9, 3), SortRules.containerScope(mock(ShulkerBoxMenu.class)));
		assertEquals(new SortRules.ContainerScope(5, 5, 1), SortRules.containerScope(mock(HopperMenu.class)));
		assertEquals(new SortRules.ContainerScope(9, 3, 3), SortRules.containerScope(mock(DispenserMenu.class)));
		assertNull(SortRules.containerScope(mock(MerchantMenu.class)));
		ChestMenu invalid = mock(ChestMenu.class);
		when(invalid.getRowCount()).thenReturn(0);
		assertNull(SortRules.containerScope(invalid));
	}

	private static List<ItemStack> emptySlots(int count) {
		List<ItemStack> list = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			list.add(ItemStack.EMPTY);
		}
		return list;
	}

	private static ItemStack stack(Item item, int count) {
		return new ItemStack(item, count);
	}

	private static List<ItemStack> distinctInReverse(int slots) {
		List<ItemStack> input = emptySlots(slots);
		List<Item> ordered = sortedDistinctItems();
		for (int i = 0; i < ordered.size(); i++) {
			input.set(i, stack(ordered.get(ordered.size() - 1 - i), 1));
		}
		return input;
	}

	private static List<Item> sortedDistinctItems() {
		return List.of(
				Items.APPLE,
				Items.COAL,
				Items.DIAMOND,
				Items.DIRT,
				Items.EMERALD,
				Items.GOLD_INGOT,
				Items.IRON_INGOT,
				Items.OAK_LOG,
				Items.STONE);
	}

	private static int totalOf(List<ItemStack> stacks, Item item) {
		int total = 0;
		for (ItemStack stack : stacks) {
			if (stack.getItem() == item) {
				total += stack.getCount();
			}
		}
		return total;
	}

	private static int countOfExact(List<ItemStack> stacks, ItemStack expected) {
		int count = 0;
		for (ItemStack stack : stacks) {
			if (!stack.isEmpty() && ItemStack.matches(expected, stack)) {
				count += stack.getCount();
			}
		}
		return count;
	}

	private static void assertStacks(List<ItemStack> expected, List<ItemStack> actual) {
		assertEquals(expected.size(), actual.size());
		for (int i = 0; i < expected.size(); i++) {
			ItemStack want = expected.get(i);
			ItemStack got = actual.get(i);
			if (want.isEmpty()) {
				assertTrue(got.isEmpty(), "slot " + i + " expected empty but was " + got);
			} else {
				assertTrue(ItemStack.matches(want, got),
						"slot " + i + " expected " + want + " but was " + got);
			}
		}
	}
}
