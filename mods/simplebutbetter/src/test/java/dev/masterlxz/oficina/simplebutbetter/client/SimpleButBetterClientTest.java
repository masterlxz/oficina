package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.MinecraftTestSupport;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimpleButBetterClientTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void freshVillagerButtonIsVisibleAtTopRight() throws Exception {
		Button button = update(1, 0, offers(0, 0));

		verify(button).setPosition(251, 7);
		verify(button).setVisible(true);
		assertTrue(button.active);
	}

	@Test
	void buttonIsHiddenWhenSecondOfferIsUsed() throws Exception {
		Button button = update(1, 0, offers(0, 1));

		verify(button).setPosition(251, 7);
		verify(button).setVisible(false);
		assertFalse(button.active);
	}

	@Test
	void buttonIsHiddenWhenFirstOfferIsUsed() throws Exception {
		Button button = update(1, 0, offers(1, 0));

		verify(button).setVisible(false);
		assertFalse(button.active);
	}

	@Test
	void buttonIsHiddenWhenThereAreNoOffers() throws Exception {
		Button button = update(1, 0, offers());

		verify(button).setVisible(false);
		assertFalse(button.active);
	}

	@Test
	void buttonIsHiddenWhenVillagerIsNotNovice() throws Exception {
		Button button = update(2, 0, offers(0));

		verify(button).setVisible(false);
		assertFalse(button.active);
	}

	@Test
	void buttonIsHiddenWhenVillagerHasXp() throws Exception {
		Button button = update(1, 1, offers(0));

		verify(button).setVisible(false);
		assertFalse(button.active);
	}

	@Test
	void buttonIsHiddenWhenVillagerHasNegativeXp() throws Exception {
		Button button = update(1, -1, offers(0));

		verify(button).setVisible(false);
		assertFalse(button.active);
	}

	private static Button update(int traderLevel, int traderXp, MerchantOffers offers) throws Exception {
		MerchantScreen screen = mock(MerchantScreen.class);
		setField(screen, "width", 279);
		setField(screen, "height", 169);
		MerchantMenu menu = mock(MerchantMenu.class);
		when(screen.getMenu()).thenReturn(menu);
		when(menu.getTraderLevel()).thenReturn(traderLevel);
		when(menu.getTraderXp()).thenReturn(traderXp);
		when(menu.getOffers()).thenReturn(offers);
		Button button = mock(Button.class);
		SimpleButBetterClient.updateButton(screen, button);
		return button;
	}

	private static MerchantOffers offers(int... uses) {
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

	private static void setField(Object target, String name, Object value) throws Exception {
		Class<?> type = target.getClass();
		while (type != null) {
			try {
				Field field = type.getDeclaredField(name);
				field.setAccessible(true);
				field.set(target, value);
				return;
			} catch (NoSuchFieldException ignored) {
				type = type.getSuperclass();
			}
		}
		throw new NoSuchFieldException(name + " on " + target.getClass().getName());
	}
}
