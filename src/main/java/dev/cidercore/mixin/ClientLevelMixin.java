package dev.cidercore.mixin;

import dev.cidercore.backend.ColoredLightsService;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Marks the colored-light section cache dirty when a client-side block change lands in it.
 *
 * <p>Three entry points on purpose: 26.3 applies server block updates through
 * {@code setServerVerifiedBlockState} (which reaches {@code setBlocksDirty} only in some paths), local prediction
 * through {@code setBlock}, and full chunk (re)sends through {@code ClientChunkCache.replaceWithPacketData} (see
 * {@link ClientChunkCacheMixin}). Missing any of them leaves stale light behind an edit.</p>
 */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
	@Inject(method = "setServerVerifiedBlockState", at = @At("HEAD"))
	private void cidercore$coloredLightServerBlock(final BlockPos pos, final BlockState state, final int flags, final CallbackInfo ci) {
		ColoredLightsService.onBlockChanged(pos);
	}

	@Inject(method = "setBlock", at = @At("HEAD"))
	private void cidercore$coloredLightPredictedBlock(final BlockPos pos, final BlockState state, final int flags, final int recursion,
	                                                  final CallbackInfoReturnable<Boolean> ci) {
		ColoredLightsService.onBlockChanged(pos);
	}

	@Inject(method = "setBlocksDirty", at = @At("HEAD"))
	private void cidercore$coloredLightBlockChanged(final BlockPos pos, final BlockState oldState, final BlockState newState,
	                                                final CallbackInfo ci) {
		ColoredLightsService.onBlockChanged(pos);
	}
}
