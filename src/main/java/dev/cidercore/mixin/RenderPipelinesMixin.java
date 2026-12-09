package dev.cidercore.mixin;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.cidercore.backend.CidercorePipelines;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Has module-registered pipelines compiled while resources load, appended to {@code RenderPipelines.staticPipelinesToPrecompile()}.
 */
@Mixin(RenderPipelines.class)
public class RenderPipelinesMixin {
    @Inject(method = "staticPipelinesToPrecompile", at = @At("RETURN"), cancellable = true)
    private static void cidercore$addExtraPipelines(final CallbackInfoReturnable<Stream<PipelineCache.Key>> cir) {
        List<RenderPipeline> extra = CidercorePipelines.instance().pipelines();
        if (extra.isEmpty()) {
            return;
        }
        Stream<PipelineCache.Key> moduleKeys = extra.stream().map(pipeline -> new PipelineCache.Key(
            pipeline,
            (pipeline.getDepthStencilState() != null ? RenderPassLayouts.COLOR_DEPTH : RenderPassLayouts.COLOR_ONLY).subpass(0)
        ));
        cir.setReturnValue(Stream.concat(cir.getReturnValue(), moduleKeys));
    }
}
