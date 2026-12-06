package dev.cidercore.backend.section;

import dev.cidercore.api.section.SectionBuffer;
import dev.cidercore.api.section.SectionDrawList;
import dev.cidercore.api.section.SectionStats;
import java.util.Arrays;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * The per-frame section list: growable primitive arrays, no boxing, reused across frames.
 *
 * <p>Culling ({@link #addCulled}) uses vanilla's prepared cull frustum from the frame's
 * {@code CameraRenderState}; sections are tested as cubes of the caller's {@code size}. A section is culled when its
 * cube is outside the frustum or beyond the LOD level's distance. The culling time is accumulated and reported in
 * {@link SectionStats#buildNanos()} together with the packing time.</p>
 */
final class MetalSectionDrawList implements SectionDrawList {
	static final int MAX_GROUPS = 64;

	int size;
	SectionBuffer[] sections = new SectionBuffer[1024];
	int[] groups = new int[1024];
	int[] xs = new int[1024];
	int[] ys = new int[1024];
	int[] zs = new int[1024];
	float[] visibility = new float[1024];
	int culled;
	long frameStart;
	private @Nullable Frustum frustum;
	private boolean frustumMissing;
	private double cameraX;
	private double cameraY;
	private double cameraZ;
	private SectionStats stats = SectionStats.EMPTY;

	@Override
	public void clear() {
		Arrays.fill(this.sections, 0, this.size, null);
		this.size = 0;
		this.culled = 0;
		this.frameStart = System.nanoTime();
	}

	@Override
	public void camera(final LevelRenderState state) {
		var camera = state.cameraRenderState;
		this.cameraX = camera == null ? 0.0 : camera.pos.x;
		this.cameraY = camera == null ? 0.0 : camera.pos.y;
		this.cameraZ = camera == null ? 0.0 : camera.pos.z;
		this.frustum = camera == null ? null : camera.cullFrustum;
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
	public boolean addCulled(final SectionBuffer section, final int group, final int x, final int y, final int z, final float size, final float visibility, final float maxDistance) {
		return this.cullAndAdd(group, x, y, z, size, visibility, new SectionBuffer[]{section}, new float[]{maxDistance}) >= 0;
	}

	@Override
	public int addCulled(final SectionBuffer[] byLod, final int group, final int x, final int y, final int z, final float size, final float visibility, final float[] maxDistancePerLod) {
		if (byLod == null || maxDistancePerLod == null || byLod.length == 0 || byLod.length != maxDistancePerLod.length) {
			throw new IllegalArgumentException("byLod and maxDistancePerLod must have the same non-zero length");
		}
		return this.cullAndAdd(group, x, y, z, size, visibility, byLod, maxDistancePerLod);
	}

	private int cullAndAdd(final int group, final int x, final int y, final int z, final float size, final float visibility, final SectionBuffer[] byLod, final float[] maxDistancePerLod) {
		{
			Frustum cullFrustum = this.frustum;
			double distanceSq = distanceSq(x, y, z, size);
			int lod = pickLod(byLod, maxDistancePerLod, distanceSq);
			if (cullFrustum == null) {
				if (!this.frustumMissing) {
					this.frustumMissing = true;
					dev.cidercore.CidercoreClient.LOGGER.warn("Cidercore: no cull frustum in the frame state; addCulled draws every in-range section");
				}
				if (lod < 0) {
					this.culled++;
					return -1;
				}
				this.add(byLod[lod], group, x, y, z, visibility);
				return lod;
			}
			if (lod < 0) {
				this.culled++;
				return -1;
			}
			if (!cullFrustum.isVisible(new AABB(x, y, z, x + (double) size, y + (double) size, z + (double) size))) {
				this.culled++;
				return -1;
			}
			this.add(byLod[lod], group, x, y, z, visibility);
			return lod;
		}
	}

	/** Index of the first LOD level whose distance covers {@code distanceSq}, or -1 when none does. */
	private static int pickLod(final SectionBuffer[] byLod, final float[] maxDistancePerLod, final double distanceSq) {
		for (int lod = 0; lod < byLod.length; lod++) {
			double max = maxDistancePerLod[lod];
			if (max >= Float.MAX_VALUE || distanceSq <= max * max) {
				return lod;
			}
		}
		return -1;
	}

	private double distanceSq(final int x, final int y, final int z, final float size) {
		double half = size * 0.5;
		double dx = x + half - this.cameraX;
		double dy = y + half - this.cameraY;
		double dz = z + half - this.cameraZ;
		return dx * dx + dy * dy + dz * dz;
	}

	@Override
	public SectionStats stats() {
		return this.stats;
	}

	void stats(final SectionStats stats) {
		this.stats = stats;
	}
}
