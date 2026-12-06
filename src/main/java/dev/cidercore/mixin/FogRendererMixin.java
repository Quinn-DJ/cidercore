package dev.cidercore.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import dev.cidercore.backend.CidercoreFog;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies the core "disable vanilla fog" toggle to the game's fog uniform lookup.
 *
 * <p>{@code FogRenderer} has a private static {@code fogEnabled}; when it is false,
 * {@code getBuffer(FogMode.WORLD)} returns the zeroed {@code emptyBuffer}, i.e. the same "no fog"
 * uniform vanilla itself uses for unfogged passes. Setting it from the core setting at the head of
 * {@code getBuffer} makes the toggle apply on the very next frame and keeps it authoritative even if
 * a debug path calls {@code toggleFog()}. The fog data is still computed by {@code setupFog}; only
 * the buffer handed to the render passes changes, so the mixin stays compatible with Ciderlight's
 * shader-side fog handling (it receives the empty "no fog" buffer).</p>
 */
@Mixin(FogRenderer.class)
public class FogRendererMixin {
	@Shadow
	private static boolean fogEnabled;

	@Inject(method = "getBuffer", at = @At("HEAD"))
	private void cidercore$applyVanillaFogToggle(final CallbackInfoReturnable<GpuBufferSlice> cir) {
		fogEnabled = !CidercoreFog.disabled();
	}

	/**
	 * LOD fog extension: when a module asks for a longer fog range, stretch the render-distance fog so vanilla
	 * terrain fades at the same distance as the LOD geometry (the boundary otherwise shows as a hard square where
	 * the vanilla chunk region ends). The final values are captured for the LOD pipeline.
	 */
	@Inject(method = "setupFog", at = @At("RETURN"))
	private void cidercore$applyLodFog(final CallbackInfoReturnable<net.minecraft.client.renderer.fog.FogData> cir) {
		net.minecraft.client.renderer.fog.FogData data = cir.getReturnValue();
		if (data == null) {
			return;
		}
		if (CidercoreFog.disabled()) {
			// Vanilla fog is off for this user: the LOD shader must not fog either, otherwise distant LOD turns into
			// a flat sky-coloured wall.
			data.renderDistanceStart = 0.0F;
			data.renderDistanceEnd = 0.0F;
			CidercoreFog.captureFrameFog(data.color.x, data.color.y, data.color.z, data.color.w, 0.0F, 0.0F);
			return;
		}
		if (CidercoreFog.lodActive()) {
			data.renderDistanceStart = CidercoreFog.lodStart();
			data.renderDistanceEnd = CidercoreFog.lodEnd();
			CidercoreFog.captureFrameFog(data.color.x, data.color.y, data.color.z, data.color.w,
				data.renderDistanceStart, data.renderDistanceEnd);
			return;
		}
		CidercoreFog.captureFrameFog(data.color.x, data.color.y, data.color.z, data.color.w,
			data.renderDistanceStart, data.renderDistanceEnd);
	}
}
