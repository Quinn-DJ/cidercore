package dev.cidercore.api.section;

/**
 * Statistics of one {@link SectionRenderer#draw} call.
 *
 * @param sections   sections submitted this frame (after the caller's own culling)
 * @param groups     non-empty material groups, i.e. indirect draws issued
 * @param commands   indirect commands packed (equals {@code sections})
 * @param buildNanos CPU time spent packing instance records and commands, in nanoseconds
 * @param drawnBytes vertex + index bytes touched by the submitted sections
 */
public record SectionStats(int sections, int groups, int commands, long buildNanos, long drawnBytes) {
	public static final SectionStats EMPTY = new SectionStats(0, 0, 0, 0L, 0L);

	/** The per-section CPU cost of the pack step, in microseconds. */
	public double buildMicros() {
		return this.buildNanos / 1000.0;
	}
}
