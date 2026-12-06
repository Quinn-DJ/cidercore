package dev.cidercore.backend.section;

import dev.cidercore.api.section.SectionBuffer;
import dev.cidercore.api.section.SectionDrawList;
import dev.cidercore.api.section.SectionStats;
import java.util.Arrays;

/** The per-frame section list: growable primitive arrays, no boxing, reused across frames. */
final class MetalSectionDrawList implements SectionDrawList {
	static final int MAX_GROUPS = 64;

	int size;
	SectionBuffer[] sections = new SectionBuffer[1024];
	int[] groups = new int[1024];
	int[] xs = new int[1024];
	int[] ys = new int[1024];
	int[] zs = new int[1024];
	float[] visibility = new float[1024];
	private SectionStats stats = SectionStats.EMPTY;

	@Override
	public void clear() {
		Arrays.fill(this.sections, 0, this.size, null);
		this.size = 0;
	}

	@Override
	public void add(final SectionBuffer section, final int group, final int x, final int y, final int z, final float visibility) {
		if (section == null) {
			throw new NullPointerException("section");
		}
		if (group < 0 || group >= MAX_GROUPS) {
			throw new IllegalArgumentException("group out of range 0.." + (MAX_GROUPS - 1) + ": " + group);
		}
		if (this.size == this.sections.length) {
			int capacity = this.sections.length * 2;
			this.sections = Arrays.copyOf(this.sections, capacity);
			this.groups = Arrays.copyOf(this.groups, capacity);
			this.xs = Arrays.copyOf(this.xs, capacity);
			this.ys = Arrays.copyOf(this.ys, capacity);
			this.zs = Arrays.copyOf(this.zs, capacity);
			this.visibility = Arrays.copyOf(this.visibility, capacity);
		}
		this.sections[this.size] = section;
		this.groups[this.size] = group;
		this.xs[this.size] = x;
		this.ys[this.size] = y;
		this.zs[this.size] = z;
		this.visibility[this.size] = visibility;
		this.size++;
	}

	@Override
	public SectionStats stats() {
		return this.stats;
	}

	void stats(final SectionStats stats) {
		this.stats = stats;
	}
}
