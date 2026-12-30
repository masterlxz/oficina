package dev.masterlxz.oficina.checkpoint.client.mixin;

import dev.masterlxz.oficina.checkpoint.client.CheckpointScreenshotCapture;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hooks the world render before the GUI is drawn to capture a clean screenshot. */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
	@Inject(
			method = "render()V",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V",
					shift = At.Shift.BEFORE))
	private void checkpoint$captureScreenshot(CallbackInfo info) {
		CheckpointScreenshotCapture.beforeGuiRender();
	}
}
