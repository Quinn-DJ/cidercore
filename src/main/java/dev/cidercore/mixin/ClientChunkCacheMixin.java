package dev.cidercore.mixin;

import dev.cidercore.backend.ColoredLightsService;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Drops the cached colored-light sections of a chunk when the client receives (or loses) that chunk.
 *
 * <p>A chunk arrives as bulk packet data, not as per-block updates, so without this the volume would keep the
 * empty/previous material it read while the chunk was still loading — the light would be missing until the camera
 * walked far enough to restage the sections.</p>
 */
@Mixin(ClientChunkCache.class)
abstract class ClientChunkCacheMixin {
	@Inject(method = "replaceWithPacketData", at = @At("RETURN"))
	private void cidercore$coloredLightChunkLoaded(final int x, final int z, final ClientboundLevelChunkPacketData data,
	                                              final CallbackInfoReturnable<LevelChunk> ci) {
		ColoredLightsService.onChunkReplaced(x, z);
	}

	@Inject(method = "drop", at = @At("HEAD"))
	private void cidercore$coloredLightChunkDropped(final ChunkPos pos, final CallbackInfo ci) {
		ColoredLightsService.onChunkReplaced(pos.x(), pos.z());
	}
}
