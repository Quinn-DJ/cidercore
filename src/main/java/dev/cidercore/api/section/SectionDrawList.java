package dev.cidercore.api.section;

import net.minecraft.client.renderer.state.level.LevelRenderState;

/**
 * The per-frame list of sections to draw, grouped by material bucket.
 *
 * <p>Rebuilt every frame: {@link #clear()}, then one {@link #add} per visible section, then
 * {@link SectionRenderer#draw}. The renderer packs the instance records and the indirect commands and issues one
 * {@code drawIndexedIndirect} per non-empty group, so the draw-call count is the number of groups, not the number of
 * sections.</p>
 *
 * <p>Threads: render thread only.</p>
 */
public interface SectionDrawList {
	/** Starts a new frame; keeps the backing arrays for reuse. */
	void clear();

	/**
	 * Sets this frame's camera from the level render state: position plus vanilla's cull frustum. Call after
	 * {@link #clear()} and before {@link #addCulled}; without it {@code addCulled} throws. {@link #add} never culls.
	 */
	void camera(LevelRenderState state);

	/**
	 * Adds one section to this frame.
	 *
	 * @param section    a live buffer from the same renderer's {@link SectionArena}
	 * @param group      material bucket; one indirect draw is issued per bucket (design target: at most 8)
	 * @param x          section origin X in block coordinates (shader adds it to section-local positions)
	 * @param y          section origin Y in block coordinates
	 * @param z          section origin Z in block coordinates
	 * @param visibility 0..1 multiplier handed to the shader (0 skips nothing; it is the shader's value to use)
	 */
	void add(SectionBuffer section, int group, int x, int y, int z, float visibility);

	/**
	 * Frustum- and distance-culls one section with a single geometry level, then adds it.
	 *
	 * @param size         edge length of the section's cubic bounds, in blocks
	 * @param maxDistance  camera distance beyond which the section is culled ({@link Float#MAX_VALUE} to keep all)
	 * @return true when the section was added, false when culled
	 */
	boolean addCulled(SectionBuffer section, int group, int x, int y, int z, float size, float visibility, float maxDistance);

	/**
	 * Same as {@link #addCulled(SectionBuffer, int, int, int, int, float, float, float)} for a section with several LOD
	 * variants: the core picks the first level whose {@code maxDistancePerLod} covers the camera distance (levels must be
	 * ordered near to far) and adds only that buffer. Both arrays are caller-owned and may be reused across frames.
	 *
	 * @return the LOD index added, or {@code -1} when the section was culled
	 */
	int addCulled(SectionBuffer[] byLod, int group, int x, int y, int z, float size, float visibility, float[] maxDistancePerLod);

	/** Statistics of the most recent {@link SectionRenderer#draw}. */
	SectionStats stats();
}
