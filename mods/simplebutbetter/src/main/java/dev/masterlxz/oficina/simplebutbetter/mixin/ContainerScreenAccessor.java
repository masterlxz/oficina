package dev.masterlxz.oficina.simplebutbetter.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenAccessor {
	@Accessor(value = "leftPos", remap = false)
	int getLeftPos();

	@Accessor(value = "topPos", remap = false)
	int getTopPos();

	@Accessor(value = "imageWidth", remap = false)
	int getImageWidth();
}
