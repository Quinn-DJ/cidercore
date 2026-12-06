package dev.cidercore.api;

import com.mojang.renderpearl.api.textures.GpuTexture;
import java.nio.ByteBuffer;

/**
 * Batched texture uploads outside a render pass: write texels, then {@link #submit()} once before the frame.
 * Obtained from {@link CidercoreApi#createUploader()}; only valid for the current device.
 */
public interface TextureUploader {
	/** Writes one mip level (and array layer) from an RGBA8 buffer. */
	void upload(GpuTexture texture, ByteBuffer rgba, int mipLevel, int layer, int x, int y, int width, int height);

	/** Submits every queued write. */
	void submit();
}
