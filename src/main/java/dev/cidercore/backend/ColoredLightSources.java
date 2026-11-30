package dev.cidercore.backend;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * A world-space index of colored light sources, for the distances the camera-local volume cannot reach.
 *
 * <p>The volume only knows about the blocks around the player, so a lit niche 100 blocks away would keep vanilla's
 * warm light. This index keeps every light source of the loaded chunks instead: a chunk is scanned when it arrives,
 * and a section again when one of its blocks changes. The palette filter ({@link LevelChunkSection#maybeHas}) skips
 * sections without any emitting state, so an outdoor chunk costs almost nothing; only the rare lit sections read
 * their 4096 blocks.</p>
 *
 * <p>The far volume built from this index is deliberately coarse (one texel per eight blocks) and has no material
 * (light passes through, and the shader still only tints vertices that have vanilla block light, which keeps light
 * from bleeding onto the far side of a wall).</p>
 */
final class ColoredLightSources {
	/** Sources are stored as 8 floats each: local x/y/z (block centre), strength, r, g, b, unused. */
	static final int FLOATS = 8;
	private static final int SECTION = 16;

	private final Long2ObjectOpenHashMap<float[]> sections = new Long2ObjectOpenHashMap<>();
	/** Chunk keys waiting to be scanned, keeping arrival order. */
	private final LongLinkedOpenHashSet queue = new LongLinkedOpenHashSet();

	/** Fills {@code out} with the source of an emitting block, or returns false when the block has no rule. */
	interface Rules {
		boolean rule(BlockState state, int emission, float[] out);
	}

	void clear() {
		this.sections.clear();
		this.queue.clear();
	}

	void chunkLoaded(final int chunkX, final int chunkZ) {
		this.queue.add(chunkKey(chunkX, chunkZ));
	}

	void chunkDropped(final int chunkX, final int chunkZ) {
		this.queue.remove(chunkKey(chunkX, chunkZ));
		this.sections.long2ObjectEntrySet().removeIf(entry ->
			SectionPos.x(entry.getLongKey()) == chunkX && SectionPos.z(entry.getLongKey()) == chunkZ);
	}

	/** Re-scans one section after a block changed inside it (a light placed, broken or lit). */
	void blockChanged(final LevelChunk chunk, final int sectionIndex, final int sectionY, final Rules rules) {
		LevelChunkSection section = chunk.getSection(sectionIndex);
		if (section == null) {
			return;
		}
		scan(section, chunk.getPos().x(), sectionY, chunk.getPos().z(), rules);
	}

	/** Scans up to {@code budget} queued chunks; returns how many were scanned. */
	int scanQueued(final net.minecraft.client.multiplayer.ClientLevel level, final int budget, final Rules rules) {
		int scanned = 0;
		while (scanned < budget && !this.queue.isEmpty()) {
			long key = this.queue.removeFirstLong();
			int chunkX = (int)(key >> 32);
			int chunkZ = (int)key;
			LevelChunk chunk = level.getChunk(chunkX, chunkZ);
			if (chunk == null) {
				continue;
			}
			scanChunk(chunk, rules);
			scanned++;
		}
		return scanned;
	}

	private void scanChunk(final LevelChunk chunk, final Rules rules) {
		int chunkX = chunk.getPos().x();
		int chunkZ = chunk.getPos().z();
		int minSection = chunk.getMinSectionY();
		for (int index = 0; index < chunk.getSectionsCount(); index++) {
			LevelChunkSection section = chunk.getSection(index);
			if (section == null) {
				continue;
			}
			int sectionY = chunk.getSectionYFromSectionIndex(index);
			scan(section, chunkX, sectionY, chunkZ, rules);
		}
	}

	private void scan(final LevelChunkSection section, final int chunkX, final int sectionY, final int chunkZ, final Rules rules) {
		long key = SectionPos.asLong(chunkX, sectionY, chunkZ);
		if (section.hasOnlyAir() || !section.maybeHas(state -> state.getLightEmission() > 0)) {
			this.sections.remove(key);
			return;
		}
		float[] found = new float[FLOATS * 16];
		int count = 0;
		float[] rule = new float[4];
		int baseX = chunkX * SECTION;
		int baseY = sectionY * SECTION;
		int baseZ = chunkZ * SECTION;
		for (int y = 0; y < SECTION; y++) {
			for (int z = 0; z < SECTION; z++) {
				for (int x = 0; x < SECTION; x++) {
					BlockState state = section.getBlockState(x, y, z);
					int emission = state.getLightEmission();
					if (emission <= 0 || !rules.rule(state, emission, rule)) {
						continue;
					}
					if ((count + 1) * FLOATS > found.length) {
						found = java.util.Arrays.copyOf(found, found.length * 2);
					}
					int base = count * FLOATS;
					found[base] = x + 0.5F;
					found[base + 1] = y + 0.5F;
					found[base + 2] = z + 0.5F;
					found[base + 3] = rule[3];
					found[base + 4] = rule[0];
					found[base + 5] = rule[1];
					found[base + 6] = rule[2];
					found[base + 7] = 0.0F;
					count++;
				}
			}
		}
		if (count == 0) {
			this.sections.remove(key);
			return;
		}
		this.sections.put(key, java.util.Arrays.copyOf(found, count * FLOATS));
	}

	/**
	 * Appends every source inside the world-space box to {@code out} (8 floats each, world coordinates) and returns
	 * the number written. At most {@code maxSources} entries are written.
	 */
	int collect(final double minX, final double minY, final double minZ, final double maxX, final double maxY, final double maxZ,
	            final float[] out, final int maxSources) {
		int count = 0;
		for (Long2ObjectMap.Entry<float[]> entry : this.sections.long2ObjectEntrySet()) {
			long key = entry.getLongKey();
			float[] data = entry.getValue();
			double baseX = SectionPos.x(key) * SECTION;
			double baseY = SectionPos.y(key) * SECTION;
			double baseZ = SectionPos.z(key) * SECTION;
			for (int i = 0; i + FLOATS <= data.length; i += FLOATS) {
				double x = baseX + data[i];
				double y = baseY + data[i + 1];
				double z = baseZ + data[i + 2];
				if (x < minX || x >= maxX || y < minY || y >= maxY || z < minZ || z >= maxZ) {
					continue;
				}
				if (count >= maxSources) {
					return count;
				}
				int base = count * FLOATS;
				out[base] = (float)x;
				out[base + 1] = (float)y;
				out[base + 2] = (float)z;
				out[base + 3] = data[i + 3];
				out[base + 4] = data[i + 4];
				out[base + 5] = data[i + 5];
				out[base + 6] = data[i + 6];
				out[base + 7] = 0.0F;
				count++;
			}
		}
		return count;
	}

	int sectionCount() {
		return this.sections.size();
	}

	int queued() {
		return this.queue.size();
	}

	private static long chunkKey(final int chunkX, final int chunkZ) {
		return ((long)chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
	}
}
