package dev.masterlxz.oficina.simplebutbetter;

import dev.masterlxz.oficina.simplebutbetter.mixin.AbstractVillagerAccessor;
import dev.masterlxz.oficina.simplebutbetter.mixin.ContainerScreenAccessor;
import dev.masterlxz.oficina.simplebutbetter.mixin.MerchantMenuAccessor;
import dev.masterlxz.oficina.simplebutbetter.mixin.MerchantScreenAccessor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.Merchant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;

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

	@Test
	void mixinAnnotationsMatchTargetMembers() throws Exception {
		// Explicit map: @Mixin is not read by reflection here; a new mixin accessor/invoker must be added here.
		Map<Class<?>, Class<?>> targets = Map.of(
				MerchantMenuAccessor.class, MerchantMenu.class,
				MerchantScreenAccessor.class, MerchantScreen.class,
				ContainerScreenAccessor.class, AbstractContainerScreen.class,
				AbstractVillagerAccessor.class, AbstractVillager.class);
		int checked = 0;
		for (Map.Entry<Class<?>, Class<?>> entry : targets.entrySet()) {
			Class<?> accessorType = entry.getKey();
			Class<?> targetType = entry.getValue();
			int methodsInInterface = 0;
			for (Method method : accessorType.getDeclaredMethods()) {
				String label = accessorType.getSimpleName() + "." + method.getName();
				Accessor accessor = method.getAnnotation(Accessor.class);
				Invoker invoker = method.getAnnotation(Invoker.class);
				assertTrue((accessor == null) != (invoker == null), label);
				assertFalse(Modifier.isStatic(method.getModifiers()), label);
				if (accessor != null) {
					String name = accessor.value();
					// Every accessor/invoker in this module names its target explicitly.
					assertFalse(name.isEmpty(), label);
					Field field = targetType.getDeclaredField(name);
					assertFalse(Modifier.isStatic(field.getModifiers()), label);
					assertTrue(method.getReturnType().isAssignableFrom(field.getType()), label);
				} else {
					String name = invoker.value();
					assertFalse(name.isEmpty(), label);
					Method target = targetType.getDeclaredMethod(name, method.getParameterTypes());
					assertEquals(method.getReturnType(), target.getReturnType(), label);
					assertFalse(Modifier.isStatic(target.getModifiers()), label);
				}
				methodsInInterface++;
				checked++;
			}
			assertTrue(methodsInInterface > 0, accessorType.getSimpleName());
		}
		assertEquals(7, checked);
	}
}
