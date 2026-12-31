package dev.masterlxz.oficina.simplebutbetter;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SortServerTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void nonStorageMenuIsIgnored() {
		MerchantMenu menu = mock(MerchantMenu.class);
		ServerPlayer player = mock(ServerPlayer.class);
		player.containerMenu = menu;

		SortServer.handle(player, SortMode.ROWS);

		verifyNoInteractions(menu);
	}

	@Test
	void staleMenuIsIgnored() {
		ChestMenu menu = mock(ChestMenu.class);
		doReturn(3).when(menu).getRowCount();
		ServerPlayer player = mock(ServerPlayer.class);
		player.containerMenu = menu;
		doReturn(false).when(menu).stillValid(player);

		SortServer.handle(player, SortMode.ROWS);

		verify(menu).stillValid(player);
		verify(menu, never()).getSlot(anyInt());
		verify(menu, never()).broadcastChanges();
	}

	@Test
	void sortsSingleChestContainerSlotsOnly() {
		ChestMenu menu = mock(ChestMenu.class);
		doReturn(3).when(menu).getRowCount();
		ServerPlayer player = playerWith(menu);
		ItemStack[] initial = initial(27);
		initial[0] = stack(Items.DIRT, 3);
		initial[1] = stack(Items.STONE, 5);
		initial[2] = stack(Items.DIRT, 10);
		Slot[] slots = stubSlots(menu, 27, initial);

		SortServer.handle(player, SortMode.ROWS);

		assertSet(slots[0], stack(Items.DIRT, 13));
		assertSet(slots[1], stack(Items.STONE, 5));
		assertSet(slots[2], ItemStack.EMPTY);
		verify(menu).broadcastChanges();
		verify(menu, never()).getSlot(27);
	}

	@Test
	void sortsDoubleChestUpTo53() {
		ChestMenu menu = mock(ChestMenu.class);
		doReturn(6).when(menu).getRowCount();
		ServerPlayer player = playerWith(menu);
		ItemStack[] initial = initial(54);
		for (int i = 0; i < 53; i++) {
			initial[i] = new ItemStack(Items.DIAMOND_SWORD);
		}
		initial[53] = stack(Items.APPLE, 1);
		Slot[] slots = stubSlots(menu, 54, initial);

		SortServer.handle(player, SortMode.ROWS);

		assertSet(slots[0], stack(Items.APPLE, 1));
		assertSet(slots[53], new ItemStack(Items.DIAMOND_SWORD));
		verify(menu).broadcastChanges();
		verify(menu, never()).getSlot(54);
	}

	@Test
	void sortsShulkerBoxFirst27Slots() {
		ShulkerBoxMenu menu = mock(ShulkerBoxMenu.class);
		ServerPlayer player = playerWith(menu);
		ItemStack[] initial = initial(27);
		initial[0] = stack(Items.STONE, 1);
		initial[26] = stack(Items.APPLE, 1);
		Slot[] slots = stubSlots(menu, 27, initial);

		SortServer.handle(player, SortMode.ROWS);

		assertSet(slots[0], stack(Items.APPLE, 1));
		assertSet(slots[1], stack(Items.STONE, 1));
		assertSet(slots[26], ItemStack.EMPTY);
		verify(menu).broadcastChanges();
		verify(menu, never()).getSlot(27);
	}

	@Test
	void sortsHopperFirst5Slots() {
		HopperMenu menu = mock(HopperMenu.class);
		ServerPlayer player = playerWith(menu);
		ItemStack[] initial = initial(5);
		initial[0] = stack(Items.STONE, 1);
		initial[4] = stack(Items.APPLE, 1);
		Slot[] slots = stubSlots(menu, 5, initial);

		SortServer.handle(player, SortMode.ROWS);

		assertSet(slots[0], stack(Items.APPLE, 1));
		assertSet(slots[1], stack(Items.STONE, 1));
		assertSet(slots[4], ItemStack.EMPTY);
		verify(menu).broadcastChanges();
		verify(menu, never()).getSlot(5);
	}

	@Test
	void sortsDispenserFirst9Slots() {
		DispenserMenu menu = mock(DispenserMenu.class);
		ServerPlayer player = playerWith(menu);
		ItemStack[] initial = initial(9);
		initial[0] = stack(Items.STONE, 1);
		initial[8] = stack(Items.APPLE, 1);
		Slot[] slots = stubSlots(menu, 9, initial);

		SortServer.handle(player, SortMode.ROWS);

		assertSet(slots[0], stack(Items.APPLE, 1));
		assertSet(slots[1], stack(Items.STONE, 1));
		assertSet(slots[8], ItemStack.EMPTY);
		verify(menu).broadcastChanges();
		verify(menu, never()).getSlot(9);
	}

	@Test
	void doesNotPullFromPlayerInventory() {
		ChestMenu menu = mock(ChestMenu.class);
		doReturn(3).when(menu).getRowCount();
		ServerPlayer player = playerWith(menu);
		ItemStack[] initial = initial(27);
		initial[0] = stack(Items.DIRT, 10);
		Slot[] slots = stubSlots(menu, 27, initial);

		SortServer.handle(player, SortMode.ROWS);

		assertSet(slots[0], stack(Items.DIRT, 10));
		assertSet(slots[1], ItemStack.EMPTY);
		verify(menu).broadcastChanges();
		verify(menu, never()).getSlot(27);
	}

	@Test
	void columnsModeUsesColumnMajorOrder() {
		DispenserMenu menu = mock(DispenserMenu.class);
		ServerPlayer player = playerWith(menu);
		ItemStack[] initial = initial(9);
		initial[0] = stack(Items.STONE, 1);
		initial[1] = stack(Items.APPLE, 1);
		initial[2] = stack(Items.DIRT, 1);
		initial[3] = stack(Items.COAL, 1);
		Slot[] slots = stubSlots(menu, 9, initial);

		SortServer.handle(player, SortMode.COLUMNS);

		assertSet(slots[0], stack(Items.APPLE, 1));
		assertSet(slots[3], stack(Items.COAL, 1));
		assertSet(slots[6], stack(Items.DIRT, 1));
		assertSet(slots[1], stack(Items.STONE, 1));
		verify(menu).broadcastChanges();
	}

	private static ServerPlayer playerWith(AbstractContainerMenu menu) {
		ServerPlayer player = mock(ServerPlayer.class);
		player.containerMenu = menu;
		doReturn(true).when(menu).stillValid(player);
		return player;
	}

	private static Slot[] stubSlots(AbstractContainerMenu menu, int count, ItemStack[] initial) {
		Slot[] slots = new Slot[count];
		for (int i = 0; i < count; i++) {
			Slot slot = mock(Slot.class);
			when(slot.getItem()).thenReturn(initial[i]);
			doReturn(slot).when(menu).getSlot(i);
			slots[i] = slot;
		}
		return slots;
	}

	private static ItemStack[] initial(int count) {
		ItemStack[] stacks = new ItemStack[count];
		for (int i = 0; i < count; i++) {
			stacks[i] = ItemStack.EMPTY;
		}
		return stacks;
	}

	private static ItemStack stack(Item item, int count) {
		return new ItemStack(item, count);
	}

	private static void assertSet(Slot slot, ItemStack expected) {
		ArgumentCaptor<ItemStack> captor = ArgumentCaptor.forClass(ItemStack.class);
		verify(slot).set(captor.capture());
		ItemStack actual = captor.getValue();
		if (expected.isEmpty()) {
			assertTrue(actual.isEmpty(), "expected empty slot but was " + actual);
		} else {
			assertTrue(ItemStack.matches(expected, actual),
					"expected " + expected + " but was " + actual);
		}
		assertEquals(expected.isEmpty(), actual.isEmpty());
	}
}
