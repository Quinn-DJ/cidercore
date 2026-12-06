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

	@Override
	void close();
}
