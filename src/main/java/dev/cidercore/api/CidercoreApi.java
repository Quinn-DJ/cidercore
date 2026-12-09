package dev.cidercore.api;

import dev.cidercore.api.section.SectionRenderer;
import dev.cidercore.backend.CidercoreFrameStages;
import dev.cidercore.backend.CidercorePipelines;
import dev.cidercore.backend.CidercorePipelineReload;
import dev.cidercore.backend.CidercoreRenderTypes;
import org.jspecify.annotations.Nullable;

/**
 * Entry point of the public {@code dev.cidercore.api} surface.
 *
 * <p>Children declare {@code depends: {"cidercore": ">=... <..."}} in their fabric.mod.json and should also check
 * {@link #API_VERSION} (and, when using individual v2 features, {@link #supports(int)}) at runtime, failing with a
 * clean log message instead of a mixin crash on mismatch. See {@code cidercore/docs/render-extension-api.md} for the
 * staged API versions.</p>
 *
 * <p>API history: v1 added the settings hub and the pipeline reload machinery; <b>v2</b> added the render-extension
 * surface ({@link #pipelines()}, {@link #renderTypes()}, {@link #frameStages()}) that lets a module register custom
 * renderpearl pipelines with their GLSL, create custom {@code RenderType}s and hook the level frame. The
 * colored-light service ({@link #coloredLights()}) was additive in 0.3.0. <b>v3</b> (0.4.0) adds the section draw
 * path ({@link #sections()}) for LOD-style modules: pooled section geometry, per-instance placement and one indirect
 * draw per material group; the v2 surface is unchanged. <b>v4</b> (0.5.0, MC 26.4) updates {@link dev.cidercore.api.frame.TerrainDraw}
 * to expose the pulled {@code TerrainVertexBuffer} texel view and length alongside Slot 0 {@code CHUNK_DATA_INSTANCED}.</p>
 */
public final class CidercoreApi {
    /** Bumped on every breaking change to the surface below. */
    public static final int API_VERSION = 4;

    /** {@link #supports(int)} bit: the module pipeline registry ({@link #pipelines()}). */
    public static final int CAPABILITY_PIPELINE_REGISTRAR = 1;
    /** {@link #supports(int)} bit: custom {@code RenderType} creation ({@link #renderTypes()}). */
    public static final int CAPABILITY_RENDER_TYPE_FACTORY = 1 << 1;
    /** {@link #supports(int)} bit: the level frame stages ({@link #frameStages()}). */
    public static final int CAPABILITY_FRAME_STAGES = 1 << 2;
    /** {@link #supports(int)} bit: module lang files are merged into the game's language ({@link Translations}). */
    public static final int CAPABILITY_TRANSLATIONS = 1 << 3;
    /** {@link #supports(int)} bit: the colored-light service ({@link #coloredLights()}), added in 0.3.0. */
    public static final int CAPABILITY_COLORED_LIGHTS = 1 << 4;
    /** {@link #supports(int)} bit: the section draw path ({@link #sections()}), added in 0.4.0 (API v3). */
    public static final int CAPABILITY_SECTION_DRAW = 1 << 5;

    /** Every capability this core implements; see {@link #supports(int)}. */
    public static final int CAPABILITIES = CAPABILITY_PIPELINE_REGISTRAR | CAPABILITY_RENDER_TYPE_FACTORY | CAPABILITY_FRAME_STAGES
        | CAPABILITY_TRANSLATIONS | CAPABILITY_COLORED_LIGHTS | CAPABILITY_SECTION_DRAW;

    private CidercoreApi() {
    }

    /**
     * Whether this core implements every bit in {@code capabilityMask} (a combination of the
     * {@code CAPABILITY_*} constants). Modules that need one v2 feature should check its bit before using it and
     * disable just that path with a clean log message otherwise.
     */
    public static boolean supports(final int capabilityMask) {
        return (CAPABILITIES & capabilityMask) == capabilityMask;
    }

    /** The core-owned pipeline reload machinery (hot apply, progress, rollback). */
    public static PipelineReload pipelineReload() {
        return CidercorePipelineReload.instance();
    }

    /** The core settings hub: module-contributed pages, key binds and config files. */
    public static Settings settings() {
        return dev.cidercore.backend.CidercoreSettings.instance();
    }

    /** A module's {@code config/<moduleId>.properties} file, created/read on first use. */
    public static ConfigFile config(final String moduleId) {
        return dev.cidercore.backend.ConfigFiles.of(moduleId);
    }

    // ---- API v2: render extensions ----

    /**
     * Registers custom render pipelines and their GLSL with the game's shader reload; see {@link PipelineRegistrar}.
     * Register during client initialisation, before the first shader reload.
     */
    public static PipelineRegistrar pipelines() {
        return CidercorePipelines.instance();
    }

    /** Creates custom {@code RenderType}s through the game's package-private factory; see {@link RenderTypeFactory}. */
    public static RenderTypeFactory renderTypes() {
        return CidercoreRenderTypes.instance();
    }

    /** Hooks the level frame (before the frame graph, and after opaque geometry inside the main pass). */
    public static FrameStage frameStages() {
        return CidercoreFrameStages.instance();
    }

    // ---- colored light (additive in 0.3.0) ----

    /**
     * The core-side colored-light service. Additive: the API version is unchanged, so modules must check
     * {@link #supports(int) supports(CAPABILITY_COLORED_LIGHTS)} before calling this and keep a warm/monochrome
     * fallback for cores that predate 0.3.0. A shader module calls {@link ColoredLights#prepareFrame} once per main
     * pass and binds {@link ColoredLights#textureHandle()} into its pipeline.
     */
    public static ColoredLights coloredLights() {
        return dev.cidercore.backend.ColoredLightsService.instance();
    }

    // ---- API v3: section draw path ----

    /**
     * The core-owned section draw path (pooled geometry, per-instance placement, one indirect draw per material
     * group); see {@link dev.cidercore.api.section.SectionRenderer}. Returns {@code null} until the Metal device exists
     * (i.e. before the first frame) or when the backend is unavailable, so callers should keep a fallback. Gate on
     * {@link #supports(int) supports(CAPABILITY_SECTION_DRAW)} for older cores.
     */
    public static @Nullable SectionRenderer sections() {
        return dev.cidercore.backend.section.MetalSectionRenderer.acquire();
    }

    // ---- additive 0.4.x: module-owned GPU resources ----

    /**
     * Creates a texture directly on the backend, including 2D array textures ({@code layers > 1}), which the game's
     * frontend currently rejects. Returns {@code null} when no Metal device exists.
     */
    public static com.mojang.renderpearl.api.textures.@Nullable GpuTexture createTexture(final String label,
        @com.mojang.renderpearl.api.textures.GpuTexture.Usage final int usage, final com.mojang.renderpearl.api.GpuFormat format,
        final int width, final int height, final int layers, final int mipLevels) {
        dev.cidercore.backend.MetalDevice device = dev.cidercore.backend.MetalDevice.current;
        return device == null ? null : device.createTexture(label, usage, format, width, height, layers, mipLevels);
    }

    /** A view covering every mip level of a texture created through {@link #createTexture}. */
    public static com.mojang.renderpearl.api.textures.@Nullable GpuTextureView createTextureView(
        final com.mojang.renderpearl.api.textures.GpuTexture texture) {
        dev.cidercore.backend.MetalDevice device = dev.cidercore.backend.MetalDevice.current;
        return device == null || texture == null ? null : device.createTextureView(texture, 0, texture.getMipLevels());
    }

    /** A sampler for a module texture. */
    public static com.mojang.renderpearl.api.textures.@Nullable GpuSampler createSampler(
        final com.mojang.renderpearl.api.textures.AddressMode addressU,
        final com.mojang.renderpearl.api.textures.AddressMode addressV,
        final com.mojang.renderpearl.api.textures.FilterMode minFilter,
        final com.mojang.renderpearl.api.textures.FilterMode magFilter, final int maxAnisotropy,
        final java.util.OptionalDouble maxLod) {
        dev.cidercore.backend.MetalDevice device = dev.cidercore.backend.MetalDevice.current;
        return device == null ? null : device.createSampler(addressU, addressV, minFilter, magFilter, maxAnisotropy, maxLod);
    }

    /** A GPU buffer initialised from {@code data}. */
    public static com.mojang.renderpearl.api.buffers.@Nullable GpuBuffer createBuffer(final String label,
        @com.mojang.renderpearl.api.buffers.GpuBuffer.Usage final int usage, final java.nio.ByteBuffer data) {
        dev.cidercore.backend.MetalDevice device = dev.cidercore.backend.MetalDevice.current;
        return device == null ? null : device.createBuffer(() -> label, usage, data);
    }

    /** A batched uploader for module textures (call {@link TextureUploader#submit()} before the frame). */
    /** Creates a worker-pool build queue with a render-thread completion drain. */
    public static SectionBuildQueue createBuildQueue(final String name, final int threads) {
        return new SectionBuildQueue(name, threads);
    }

    public static @Nullable TextureUploader createUploader() {
        dev.cidercore.backend.MetalDevice device = dev.cidercore.backend.MetalDevice.current;
        if (device == null) {
            return null;
        }
        dev.cidercore.backend.MetalCommandEncoder encoder = device.createCommandEncoder();
        return new TextureUploader() {
            @Override
            public void upload(final com.mojang.renderpearl.api.textures.GpuTexture texture, final java.nio.ByteBuffer rgba,
                final int mipLevel, final int layer, final int x, final int y, final int width, final int height) {
                encoder.writeToTexture(texture, rgba, mipLevel, layer, x, y, width, height);
            }

            @Override
            public void submit() {
                encoder.submit();
            }
        };
    }
}
