package dev.cidercore.api.section;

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

	/** Statistics of the most recent {@link SectionRenderer#draw}. */
	SectionStats stats();
}
