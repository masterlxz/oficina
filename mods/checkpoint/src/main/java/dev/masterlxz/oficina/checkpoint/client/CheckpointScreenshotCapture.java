package dev.masterlxz.oficina.checkpoint.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import dev.masterlxz.oficina.checkpoint.CheckpointMod;
import dev.masterlxz.oficina.checkpoint.CheckpointStore;
import dev.masterlxz.oficina.checkpoint.RemoteScreenshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

/** Captures the rendered world before the GUI is drawn, for a checkpoint screenshot. */
public final class CheckpointScreenshotCapture {
	public interface Callback {
		void accept(byte[] png, Throwable error);
	}

	private static final AtomicReference<Callback> PENDING = new AtomicReference<>();

	private CheckpointScreenshotCapture() {
	}

	/** Requests a capture on the next rendered frame; returns false if one is already pending. */
	public static boolean request(Callback callback) {
		return PENDING.compareAndSet(null, callback);
	}

	/** Drops a capture request that did not run in time. */
	public static void cancel() {
		PENDING.set(null);
	}

	/** Crops and scales a captured screenshot to the fixed remote preview size. */
	public static byte[] prepareRemoteScreenshot(byte[] png) {
		if (png == null) {
			throw new IllegalArgumentException("The screenshot came back empty.");
		}
		try (NativeImage full = NativeImage.read(png)) {
			ScreenshotGeometry.Crop crop = ScreenshotGeometry.centerCrop(full.getWidth(), full.getHeight(),
					RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT);
			NativeImage preview = new NativeImage(RemoteScreenshot.WIDTH, RemoteScreenshot.HEIGHT, false);
			Path temp = null;
			try {
				full.resizeSubRectTo(crop.x(), crop.y(), crop.width(), crop.height(), preview);
				temp = Files.createTempFile("checkpoint-remote-screenshot-", ".png");
				preview.writeToFile(temp);
				byte[] bytes = Files.readAllBytes(temp);
				RemoteScreenshot.validate(bytes);
				return bytes;
			} catch (IOException e) {
				throw new IllegalStateException("Could not encode the checkpoint screenshot", e);
			} finally {
				preview.close();
				if (temp != null) {
					try {
						Files.deleteIfExists(temp);
					} catch (IOException ignored) {
					}
				}
			}
		} catch (IOException e) {
			throw new IllegalArgumentException("The checkpoint screenshot is not a valid PNG image.", e);
		}
	}

	/** Called by the GameRenderer mixin right before the GUI is drawn. */
	public static void beforeGuiRender() {
		Callback callback = PENDING.getAndSet(null);
		if (callback == null) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.level == null || client.gameRenderer == null) {
			callback.accept(null, new IllegalStateException("There is no open world to capture."));
			return;
		}
		try {
			RenderTarget target = client.gameRenderer.mainRenderTarget();
			if (target == null || target.getColorTexture() == null) {
				throw new IllegalStateException("The game framebuffer is not ready.");
			}
			Screenshot.takeScreenshot(target, image -> encodeAsync(image, callback));
		} catch (Throwable t) {
			callback.accept(null, t);
		}
	}

	private static void encodeAsync(NativeImage image, Callback callback) {
		if (image == null) {
			callback.accept(null, new IllegalStateException("The screenshot came back empty."));
			return;
		}
		Thread.ofVirtual().start(() -> {
			Path temp = null;
			try (NativeImage shot = image) {
				temp = Files.createTempFile("checkpoint-screenshot-", ".png");
				shot.writeToFile(temp);
				if (Files.size(temp) > CheckpointStore.MAX_SCREENSHOT_BYTES) {
					throw new IllegalArgumentException("The screenshot is too big.");
				}
				byte[] png = Files.readAllBytes(temp);
				callback.accept(png, null);
			} catch (Throwable t) {
				CheckpointMod.LOGGER.warn("Could not encode the checkpoint screenshot", t);
				callback.accept(null, t);
			} finally {
				if (temp != null) {
					try {
						Files.deleteIfExists(temp);
					} catch (IOException ignored) {
					}
				}
			}
		});
	}
}
