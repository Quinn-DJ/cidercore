package dev.cidercore.backend.section;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import dev.cidercore.api.section.SectionArena;
import dev.cidercore.api.section.SectionDrawList;
import dev.cidercore.api.section.SectionRenderer;
import dev.cidercore.api.section.SectionStats;
import dev.cidercore.backend.MetalBuffer;
import dev.cidercore.backend.MetalDevice;
import java.nio.ByteBuffer;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link SectionRenderer} over the Metal backend: one pooled {@link MetalSectionArena}, a per-frame
 * {@link MetalSectionDrawList}, and {@code drawIndexedIndirect} per material group.
 *
 * <p>The renderer never sets a pipeline or uniforms. The pass must already have the module's pipeline bound, whose
 * vertex format declares slot 0 as per-vertex geometry and slot 1 as the 16-byte per-instance record (step rate 1).
 * The renderer binds the pooled vertex buffer at slot 0, the instance records at slot 1 and the pooled index buffer,
 * then issues one indirect draw per non-empty group.</p>
 */
public final class MetalSectionRenderer implements SectionRenderer {
	private static final Logger LOGGER = LoggerFactory.getLogger("cidercore");
	private static final boolean STATS_ENABLED = Boolean.getBoolean("cidercore.sectionStats");
	private static final int MAX_GROUPS = MetalSectionDrawList.MAX_GROUPS;
	private static @Nullable MetalSectionRenderer instance;

	private final MetalSectionArena arena;
	private final MetalSectionDrawList list = new MetalSectionDrawList();
	private final MetalBuffer instanceBuffer;
	private final MetalBuffer commandBuffer;
	private final MetalBuffer cameraBuffer;
	private final int maxSections;
	private final ByteBuffer instanceView;
	private final ByteBuffer commandView;
	private final int[] groupCounts = new int[MAX_GROUPS];
	private final int[] groupStarts = new int[MAX_GROUPS];
	private final int[] groupWrite = new int[MAX_GROUPS];
	private boolean overflowReported;
	private boolean closed;
	private long lastDrawnBytes;

	private MetalSectionRenderer(final MetalDevice device, final int maxSections) {
		this.maxSections = maxSections;
		long vertexBytes = Long.getLong("cidercore.sections.vertexBytes", 384L << 20);
		long indexBytes = Long.getLong("cidercore.sections.indexBytes", 96L << 20);
		this.arena = new MetalSectionArena(device, vertexBytes, indexBytes);
		this.instanceBuffer = (MetalBuffer) device.createBuffer(() -> "cidercore section instances", GpuBuffer.USAGE_VERTEX, (long) maxSections * SectionPacker.INSTANCE_BYTES);
		this.commandBuffer = (MetalBuffer) device.createBuffer(
			() -> "cidercore section commands", GpuBuffer.USAGE_INDIRECT_PARAMETERS, (long) maxSections * SectionPacker.COMMAND_BYTES
		);
		this.cameraBuffer = (MetalBuffer) device.createBuffer(() -> "cidercore section camera", GpuBuffer.USAGE_UNIFORM, CAMERA_BYTES);
		this.instanceView = MemoryUtil.memByteBuffer(this.instanceBuffer.contents(), maxSections * SectionPacker.INSTANCE_BYTES);
		this.commandView = MemoryUtil.memByteBuffer(this.commandBuffer.contents(), maxSections * SectionPacker.COMMAND_BYTES);
	}

	/** The renderer for the current device, or {@code null} when no Metal device is available yet. */
	public static @Nullable SectionRenderer acquire() {
		if (instance != null && !instance.closed) {
			return instance;
		}
		MetalDevice device = MetalDevice.current;
		if (device == null) {
			return null;
		}
		int maxSections = Integer.getInteger("cidercore.sections.maxSections", 65536);
		instance = new MetalSectionRenderer(device, maxSections);
		LOGGER.info("Cidercore: section renderer ready (max {} sections per frame)", maxSections);
		return instance;
	}

	@Override
	public SectionArena arena() {
		return this.arena;
	}

	@Override
	public SectionDrawList list() {
		return this.list;
	}

	/** std140: mat4 projection, mat4 viewRotation, vec4 cameraPos, vec4 fogColor, vec4 fogRange(start, end, 0, 0). */
	private static final int CAMERA_BYTES = 176;

	@Override
	public void draw(final RenderPass pass, final net.minecraft.client.renderer.state.level.LevelRenderState state) {
		var camera = state.cameraRenderState;
		if (camera == null || camera.projectionMatrix == null || camera.viewRotationMatrix == null) {
			this.draw(pass);
			return;
		}
		java.nio.ByteBuffer view = MemoryUtil.memByteBuffer(this.cameraBuffer.contents(), CAMERA_BYTES);
		writeMatrix(view, 0, camera.projectionMatrix);
		writeMatrix(view, 64, camera.viewRotationMatrix);
		view.putFloat(128, (float) camera.pos.x);
		view.putFloat(132, (float) camera.pos.y);
		view.putFloat(136, (float) camera.pos.z);
		view.putFloat(140, 1.0F);
		float[] fog = dev.cidercore.backend.CidercoreFog.frameFogColor();
		view.putFloat(144, fog[0]);
		view.putFloat(148, fog[1]);
		view.putFloat(152, fog[2]);
		view.putFloat(156, fog[3]);
		view.putFloat(160, dev.cidercore.backend.CidercoreFog.frameFogStart());
		view.putFloat(164, dev.cidercore.backend.CidercoreFog.frameFogEnd());
		view.putFloat(168, 0.0F);
		view.putFloat(172, 0.0F);
		pass.setUniform("SectionCamera", this.cameraBuffer.slice());
		this.draw(pass);
	}

	private static void writeMatrix(final java.nio.ByteBuffer destination, final int offset, final org.joml.Matrix4f matrix) {
		for (int column = 0; column < 4; column++) {
			for (int row = 0; row < 4; row++) {
				destination.putFloat(offset + (column * 4 + row) * 4, matrix.get(column, row));
			}
		}
	}

	@Override
	public void draw(final RenderPass pass) {
		int sections = Math.min(this.list.size, this.maxSections);
		if (sections == 0) {
			this.list.stats(SectionStats.EMPTY);
			return;
		}
		if (this.list.size > this.maxSections && !this.overflowReported) {
			this.overflowReported = true;
			LOGGER.warn("Cidercore: section draw list overflow ({} > {}); extra sections are skipped this frame", this.list.size, this.maxSections);
		}
		int groups = this.pack(sections);
		long buildNanos = System.nanoTime() - this.list.frameStart;
		this.submit(pass, sections, groups, buildNanos);
	}

	private int pack(final int sections) {
		java.util.Arrays.fill(this.groupCounts, 0);
		long drawnBytes = 0L;
		for (int i = 0; i < sections; i++) {
			var buffer = this.list.sections[i];
			if (buffer == null || buffer.isClosed()) {
				continue;
			}
			this.groupCounts[this.list.groups[i]]++;
			drawnBytes += buffer.vertexBytes() + (long) buffer.indexCount() * 4L;
			SectionPacker.packInstance(this.instanceView, i, this.list.xs[i], this.list.ys[i], this.list.zs[i], this.list.visibility[i]);
		}
		int cursor = 0;
		for (int group = 0; group < MAX_GROUPS; group++) {
			this.groupStarts[group] = cursor;
			this.groupWrite[group] = cursor;
			cursor += this.groupCounts[group];
		}
		for (int i = 0; i < sections; i++) {
			var buffer = this.list.sections[i];
			if (buffer == null || buffer.isClosed()) {
				continue;
			}
			int group = this.list.groups[i];
			int slot = this.groupWrite[group]++;
			int firstIndex = (int) (((MetalSectionArena.MetalSectionBuffer) buffer).indexOffset / 4L);
			int baseVertex = buffer.vertexBytes() == 0 ? 0 : (int) (((MetalSectionArena.MetalSectionBuffer) buffer).vertexOffset / buffer.vertexStride());
			SectionPacker.packCommand(this.commandView, slot, buffer.indexCount(), firstIndex, baseVertex, i);
		}
		this.lastDrawnBytes = drawnBytes;
		return countNonEmpty(this.groupCounts);
	}

	private void submit(final RenderPass pass, final int sections, final int groups, final long buildNanos) {
		pass.setVertexBuffer(0, this.arena.vertexBuffer().slice());
		pass.setVertexBuffer(1, this.instanceBuffer.slice(0L, (long) sections * SectionPacker.INSTANCE_BYTES));
		pass.setIndexBuffer(this.arena.indexBuffer(), IndexType.INT);
		for (int group = 0; group < MAX_GROUPS; group++) {
			int count = this.groupCounts[group];
			if (count == 0) {
				continue;
			}
			pass.drawIndexedIndirect(this.commandBuffer.slice((long) this.groupStarts[group] * SectionPacker.COMMAND_BYTES, (long) count * SectionPacker.COMMAND_BYTES), count);
		}
		this.list.stats(new SectionStats(sections, this.list.culled, groups, sections, buildNanos, this.lastDrawnBytes));
		this.logStats(this.list.stats());
	}

	private int statsFrame;

	private void logStats(final SectionStats stats) {
		if (!STATS_ENABLED) {
			return;
		}
		this.statsFrame++;
		if (this.statsFrame % 120 == 0) {
			LOGGER.info("Cidercore sections: submitted={} culled={} groups={} commands={} build={} µs drawn={} MB",
				stats.sections(), stats.culled(), stats.groups(), stats.commands(),
				String.format(java.util.Locale.ROOT, "%.1f", stats.buildMicros()),
				String.format(java.util.Locale.ROOT, "%.2f", stats.drawnBytes() / 1048576.0));
		}
	}

	private static int countNonEmpty(final int[] counts) {
		int groups = 0;
		for (int count : counts) {
			if (count != 0) {
				groups++;
			}
		}
		return groups;
	}

	@Override
	public void close() {
		if (this.closed) {
			return;
		}
		this.closed = true;
		this.arena.close();
		this.instanceBuffer.close();
		this.commandBuffer.close();
		this.cameraBuffer.close();
		if (instance == this) {
			instance = null;
		}
	}
}
