package dev.masterlxz.oficina.simplebutbetter.client;

import dev.masterlxz.oficina.simplebutbetter.AutoReroll;
import dev.masterlxz.oficina.simplebutbetter.RerollRequestPayload;
import dev.masterlxz.oficina.simplebutbetter.RerollRules;
import dev.masterlxz.oficina.simplebutbetter.TradeTarget;
import dev.masterlxz.oficina.simplebutbetter.mixin.MerchantScreenAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/** Adds the reroll button, mode selector and auto-reroll controls to merchant screens. */
public final class SimpleButBetterClient implements ClientModInitializer {
	private static final int GUI_WIDTH = 276;
	private static final int GUI_HEIGHT = 166;
	private static final int BUTTON_SIZE = 20;
	private static final int BUTTON_X = 250;
	private static final int MANUAL_BUTTON_Y = 6;
	private static final int MODE_BUTTON_Y = 28;
	private static final int AUTO_BUTTON_Y = 50;
	private static final String MANUAL_GLYPH = "\u21C4";
	private static final String AUTO_START_GLYPH = "\u25B6";
	private static final String AUTO_STOP_GLYPH = "\u25A0";
	private static final String TOOLTIP_EXACT = "Reroll until this exact trade appears";
	private static final String TOOLTIP_MAX_PRICE = "Reroll until the same item costs this price or less";
	private static final String TOOLTIP_RESULT_ONLY = "Reroll until the same item appears";
	private static final String TOOLTIP_CHANGE_MODE = "Change match mode";
	private static final String TOOLTIP_AUTO = "Start/stop auto-reroll";
	private static final Map<Screen, ScreenState> STATES = new WeakHashMap<>();

	static final class ScreenState {
		final AutoReroll auto = new AutoReroll();
		Button manualButton;
		Button modeButton;
		Button autoButton;
		TradeTarget.Mode mode = TradeTarget.Mode.EXACT_OFFER;
		boolean controlsVisible;
	}

	@Override
	public void onInitializeClient() {
		SortClient.register();
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof MerchantScreen merchantScreen)) {
				throw new IllegalStateException("unexpected");
			}

			ScreenState state = STATES.get(screen);
			if (state == null) {
				state = createState(merchantScreen);
				STATES.put(screen, state);
			}
			addWidget(screen, state.manualButton);
			addWidget(screen, state.modeButton);
			addWidget(screen, state.autoButton);

			ScreenState activeState = state;
			Runnable update = () -> updateFromScreen(activeState, merchantScreen);
			update.run();
			ScreenEvents.beforeExtract(screen).register((ignored, graphics) -> update.run());
			ScreenEvents.afterForeground(screen).register((ignored, graphics) -> {
				if (activeState.controlsVisible) {
					drawControlsChrome(graphics, merchantScreen);
				}
			});
			ScreenEvents.afterTick(screen).register(
					s -> tick(activeState, merchantScreen, SimpleButBetterClient::sendReroll));
			ScreenEvents.remove(screen).register(s -> {
				activeState.auto.stop();
				STATES.remove(s);
			});
		});
	}

	private static ScreenState createState(MerchantScreen screen) {
		ScreenState state = new ScreenState();
		state.manualButton = Button.builder(
						Component.literal(MANUAL_GLYPH),
						b -> sendReroll())
				.bounds(0, 0, BUTTON_SIZE, BUTTON_SIZE)
				.build();
		state.modeButton = Button.builder(
						Component.literal(modeGlyph(state.mode)),
						b -> cycleMode(state))
				.bounds(0, 0, BUTTON_SIZE, BUTTON_SIZE)
				.build();
		WeakReference<MerchantScreen> screenRef = new WeakReference<>(screen);
		state.autoButton = Button.builder(
						Component.literal(AUTO_START_GLYPH),
						b -> {
							MerchantScreen activeScreen = screenRef.get();
							if (activeScreen != null) {
								toggleAuto(state, activeScreen);
							}
						})
				.bounds(0, 0, BUTTON_SIZE, BUTTON_SIZE)
				.build();
		return state;
	}

	private static void addWidget(Screen screen, Button button) {
		if (!Screens.getWidgets(screen).contains(button)) {
			Screens.getWidgets(screen).add(button);
		}
	}

	private static void sendReroll() {
		ClientPlayNetworking.send(RerollRequestPayload.INSTANCE);
	}

	private static void updateFromScreen(ScreenState state, MerchantScreen screen) {
		MerchantScreenAccessor accessor = (MerchantScreenAccessor) screen;
		updateButtons(state, screen, accessor.getSelectedOfferIndex(), accessor.hasSelectedTrade());
	}

	static void updateButtons(ScreenState state, MerchantScreen screen, int selectedIndex, boolean hasSelectedTrade) {
		int left = (screen.width - GUI_WIDTH) / 2;
		int top = (screen.height - GUI_HEIGHT) / 2;
		state.manualButton.setPosition(left + BUTTON_X, top + MANUAL_BUTTON_Y);
		state.modeButton.setPosition(left + BUTTON_X, top + MODE_BUTTON_Y);
		state.autoButton.setPosition(left + BUTTON_X, top + AUTO_BUTTON_Y);

		MerchantMenu menu = screen.getMenu();
		MerchantOffers offers = menu.getOffers();
		boolean show = RerollRules.canShowButton(
				menu.getTraderLevel(),
				menu.getTraderXp(),
				anyOfferUsed(offers),
				!offers.isEmpty());
		state.controlsVisible = show;
		if (!show) {
			state.auto.stop();
		}
		boolean selectionValid = hasSelectedTrade && selectedIndex >= 0 && selectedIndex < offers.size();

		state.manualButton.setVisible(show);
		state.manualButton.active = show;
		state.modeButton.setVisible(show);
		state.modeButton.active = show;
		state.autoButton.setVisible(show);
		state.autoButton.active = show && (state.auto.isActive() || selectionValid);

		state.modeButton.setMessage(Component.literal(modeGlyph(state.mode)));
		state.modeButton.setTooltip(Tooltip.create(Component.literal(modeTooltip(state.mode))));
		state.autoButton.setMessage(Component.literal(state.auto.isActive() ? AUTO_STOP_GLYPH : AUTO_START_GLYPH));
		state.autoButton.setTooltip(Tooltip.create(Component.literal(autoTooltip())));
	}

	static void cycleMode(ScreenState state) {
		state.auto.stop();
		state.mode = switch (state.mode) {
			case EXACT_OFFER -> TradeTarget.Mode.RESULT_AT_MOST_PRICE;
			case RESULT_AT_MOST_PRICE -> TradeTarget.Mode.RESULT_ONLY;
			case RESULT_ONLY -> TradeTarget.Mode.EXACT_OFFER;
		};
	}

	static boolean toggleAuto(ScreenState state, MerchantScreen screen) {
		if (state.auto.isActive()) {
			state.auto.stop();
			return false;
		}

		MerchantMenu menu = screen.getMenu();
		MerchantOffers offers = menu.getOffers();
		MerchantScreenAccessor accessor = (MerchantScreenAccessor) screen;
		int selectedIndex = accessor.getSelectedOfferIndex();
		if (!accessor.hasSelectedTrade() || selectedIndex < 0 || selectedIndex >= offers.size()) {
			return false;
		}
		boolean eligible = RerollRules.canShowButton(
				menu.getTraderLevel(),
				menu.getTraderXp(),
				anyOfferUsed(offers),
				!offers.isEmpty());
		if (!eligible) {
			return false;
		}
		TradeTarget target = TradeTarget.capture(offers.get(selectedIndex), state.mode);
		return state.auto.start(target, offers);
	}

	static void tick(ScreenState state, MerchantScreen screen, Runnable sendRequest) {
		MerchantMenu menu = screen.getMenu();
		MerchantOffers offers = menu.getOffers();
		boolean eligible = RerollRules.canShowButton(
				menu.getTraderLevel(),
				menu.getTraderXp(),
				anyOfferUsed(offers),
				!offers.isEmpty());
		if (state.auto.tick(offers, eligible) == AutoReroll.Step.SEND_REQUEST) {
			sendRequest.run();
		}
	}

	static String modeGlyph(TradeTarget.Mode mode) {
		return switch (mode) {
			case EXACT_OFFER -> "=";
			case RESULT_AT_MOST_PRICE -> "\u2264";
			case RESULT_ONLY -> "*";
		};
	}

	static String autoTooltip() {
		return TOOLTIP_AUTO;
	}

	static int[] controlsFrame(int guiLeft, int guiTop) {
		int padding = 3;
		int x = guiLeft + BUTTON_X - padding;
		int y = guiTop + MANUAL_BUTTON_Y - padding;
		int width = BUTTON_SIZE + 2 * padding;
		int height = AUTO_BUTTON_Y - MANUAL_BUTTON_Y + BUTTON_SIZE + 2 * padding;
		return new int[] {x, y, width, height};
	}

	static void drawControlsChrome(GuiGraphicsExtractor graphics, MerchantScreen screen) {
		int[] frame = controlsFrame((screen.width - GUI_WIDTH) / 2, (screen.height - GUI_HEIGHT) / 2);
		int x = frame[0];
		int y = frame[1];
		int width = frame[2];
		int height = frame[3];
		graphics.outline(x, y, width, height, SimpleButBetterColors.FRAME);
		graphics.fill(x, y, x + 2, y + height, SimpleButBetterColors.ACCENT);
	}

	static String modeTooltip(TradeTarget.Mode mode) {
		String description = switch (mode) {
			case EXACT_OFFER -> TOOLTIP_EXACT;
			case RESULT_AT_MOST_PRICE -> TOOLTIP_MAX_PRICE;
			case RESULT_ONLY -> TOOLTIP_RESULT_ONLY;
		};
		return description + "\n" + TOOLTIP_CHANGE_MODE;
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
