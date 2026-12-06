package dev.cidercore.api.section;

/**
 * Statistics of one {@link SectionRenderer#draw} call.
 *
 * @param sections   sections submitted this frame (after culling; this is the command count)
 * @param culled     candidates rejected by {@link SectionDrawList#addCulled} this frame
 * @param groups     non-empty material groups, i.e. indirect draws issued
 * @param commands   indirect commands packed (equals {@code sections})
 * @param buildNanos CPU time spent in the culling calls plus packing instances and commands, in nanoseconds
 * @param drawnBytes vertex + index bytes touched by the submitted sections
 */
public record SectionStats(int sections, int culled, int groups, int commands, long buildNanos, long drawnBytes) {
	public static final SectionStats EMPTY = new SectionStats(0, 0, 0, 0, 0L, 0L);

	/** The per-section CPU cost of culling + packing, in microseconds. */
	public double buildMicros() {
		return this.buildNanos / 1000.0;
	}
}
