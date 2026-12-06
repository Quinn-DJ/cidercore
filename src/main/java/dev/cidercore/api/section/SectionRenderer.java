package dev.cidercore.api.section;

import com.mojang.renderpearl.api.commands.RenderPass;

/**
 * Core-owned section draw path: a pooled {@link SectionArena}, a per-frame {@link SectionDrawList} and the indirect
 * submission that turns the list into one draw per material group.
 *
 * <p>Obtained from {@code CidercoreApi.sections()} when {@code CidercoreApi.supports(CAPABILITY_SECTION_DRAW)}. The
 * renderer never sets a pipeline or uniforms: the caller selects its own pipeline before {@link #draw}, and that
 * pipeline must declare vertex buffer slot 0 as per-vertex geometry and slot 1 as the per-instance record
 * {@code int x, y, z; float visibility} (16 bytes, step rate 1).</p>
 *
 * <p>Reference shader math (camera-relative, as in the vanilla terrain shader):
 * {@code world = sectionLocalPosition + vec3(x, y, z) - cameraBlockPos + cameraOffset}.</p>
 *
 * <p>Threads: {@link #draw} and the draw list are render-thread only; the arena may be used between frames.</p>
 */
public interface SectionRenderer extends AutoCloseable {
	/** The pooled vertex/index memory. */
	SectionArena arena();

	/** The per-frame draw list. */
	SectionDrawList list();

	/**
	 * Packs the current list and issues one {@code drawIndexedIndirect} per non-empty group with the pipeline currently
	 * set on {@code pass}. Call from a frame stage that runs inside the main pass (for example
	 * {@code FrameStage.Hook.AFTER_OPAQUE}).
	 */
	void draw(RenderPass pass);

	/**
	 * Like {@link #draw}, but first binds the core-owned camera uniform from the frame state. The module's pipeline
	 * declares one uniform block named {@code SectionCamera} at 144 bytes in std140 layout:
	 *
	 * <pre>{@code
	 * layout(std140) uniform SectionCamera {
	 *     mat4 Projection;    // 16 floats, column-major
	 *     mat4 ViewRotation;  // 16 floats, column-major
	 *     vec4 CameraPos;     // camera block position + fractional offset (w = 1)
	 *     vec4 FogColor;      // this frame's world fog colour
	 *     vec4 FogRange;      // x = fog start, y = fog end (blocks), zw reserved
	 * };
	 * }</pre>
	 *
	 * <p>Shader math: {@code gl_Position = Projection * ViewRotation * vec4(sectionLocalPos + SectionPos - CameraPos.xyz, 1)}.
	 * The fog values are the same ones vanilla terrain uses this frame, so distant geometry can fade like vanilla.
	 * A pipeline without that uniform must use {@link #draw(RenderPass)} instead.</p>
	 */
	void draw(RenderPass pass, net.minecraft.client.renderer.state.level.LevelRenderState state);

	@Override
	void close();
}
