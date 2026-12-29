package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.RerollRequestPayload;
import dev.masterlxz.oficina.simplebutbetter.RerollRules;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import java.util.Map;
import java.util.WeakHashMap;

/** Adds the icon-only reroll button to merchant screens, shown only while reroll is allowed. */
public final class SimpleButBetterClient implements ClientModInitializer {
	private static final int GUI_WIDTH = 276;
	private static final int GUI_HEIGHT = 166;
	private static final int BUTTON_SIZE = 20;
	private static final Map<Screen, Button> BUTTONS = new WeakHashMap<>();

	@Override
	public void onInitializeClient() {
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof MerchantScreen merchantScreen)) {
				return;
			}

			Button button = BUTTONS.get(screen);
			if (button == null) {
				button = Button.builder(
								Component.literal("\u21C4"),
								b -> ClientPlayNetworking.send(RerollRequestPayload.INSTANCE))
						.bounds(0, 0, BUTTON_SIZE, BUTTON_SIZE)
						.build();
				BUTTONS.put(screen, button);
			}
			if (!Screens.getWidgets(screen).contains(button)) {
				Screens.getWidgets(screen).add(button);
			}

			Button activeButton = button;
			Runnable update = () -> updateButton(merchantScreen, activeButton);
			update.run();
			ScreenEvents.beforeExtract(screen).register((ignored, graphics) -> update.run());
		});
	}

	private static void updateButton(MerchantScreen screen, Button button) {
		int left = (screen.width - GUI_WIDTH) / 2;
		int top = (screen.height - GUI_HEIGHT) / 2;
		button.setPosition(left + 250, top + 6);

		MerchantMenu menu = screen.getMenu();
		MerchantOffers offers = menu.getOffers();
		boolean show = RerollRules.canShowButton(
				menu.getTraderLevel(),
				menu.getTraderXp(),
				anyOfferUsed(offers),
				!offers.isEmpty());
		button.setVisible(show);
		button.active = show;
	}

	private static boolean anyOfferUsed(MerchantOffers offers) {
		for (MerchantOffer offer : offers) {
			if (offer.getUses() > 0) {
				return true;
			}
		}
		return false;
	}
}
