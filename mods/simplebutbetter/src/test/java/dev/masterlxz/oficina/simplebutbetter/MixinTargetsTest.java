package dev.masterlxz.oficina.simplebutbetter;

import dev.masterlxz.oficina.simplebutbetter.mixin.ContainerScreenAccessor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.Merchant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the Minecraft member names the mixin accessors/invokers rely on. */
class MixinTargetsTest {
	@BeforeAll
	static void bootstrapMinecraft() {
		MinecraftTestSupport.bootStrap();
	}

	@Test
	void merchantMenuHasTraderFieldUsedByAccessor() throws Exception {
		Field trader = MerchantMenu.class.getDeclaredField("trader");
		assertTrue(Merchant.class.isAssignableFrom(trader.getType()), trader.getGenericType().toString());
	}

	@Test
	void abstractVillagerHasUpdateTradesMethodUsedByInvoker() throws Exception {
		Method updateTrades = AbstractVillager.class.getDeclaredMethod("updateTrades", ServerLevel.class);
		assertEquals(void.class, updateTrades.getReturnType());
	}

	@Test
	void abstractContainerScreenHasFieldsUsedByClientAccessor() throws Exception {
		int checked = 0;
		for (Method method : ContainerScreenAccessor.class.getDeclaredMethods()) {
			Accessor accessor = method.getAnnotation(Accessor.class);
			if (accessor == null) {
				continue;
			}
			assertFalse(accessor.value().isEmpty(), method.getName());
			Field field = AbstractContainerScreen.class.getDeclaredField(accessor.value());
			assertEquals(int.class, field.getType(), accessor.value());
			assertFalse(Modifier.isStatic(field.getModifiers()), accessor.value());
			checked++;
		}
		assertEquals(ContainerScreenAccessor.class.getDeclaredMethods().length, checked);
		assertEquals(3, checked);
	}

	@Test
	void merchantScreenHasSelectionFieldsUsedByClientAccessor() throws Exception {
		Field selectedOfferIndex = MerchantScreen.class.getDeclaredField("selectedOfferIndex");
		assertEquals(int.class, selectedOfferIndex.getType());
		assertFalse(Modifier.isStatic(selectedOfferIndex.getModifiers()));
		Field hasSelectedTrade = MerchantScreen.class.getDeclaredField("hasSelectedTrade");
		assertEquals(boolean.class, hasSelectedTrade.getType());
		assertFalse(Modifier.isStatic(hasSelectedTrade.getModifiers()));
	}
}
