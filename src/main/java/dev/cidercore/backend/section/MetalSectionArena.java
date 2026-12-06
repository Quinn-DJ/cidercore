package dev.cidercore.backend.section;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.cidercore.api.section.SectionArena;
import dev.cidercore.api.section.SectionBuffer;
import dev.cidercore.backend.MetalBuffer;
import dev.cidercore.backend.MetalDevice;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.system.MemoryUtil;

/**
 * {@link SectionArena} over two shared-storage Metal buffers (vertices + 32-bit indices).
 *
 * <p>On Apple Silicon the buffers are CPU-visible, so {@link #upload} is a memcpy into the buffer's contents; no staging
 * copy or submit is involved. Vertex slices are aligned to {@code lcm(stride, 16)} so the indirect command's
 * {@code baseVertex} is exact for any stride.</p>
 */
public final class MetalSectionArena implements SectionArena {
	private final MetalBuffer vertexBuffer;
	private final MetalBuffer indexBuffer;
	private final SectionAllocator vertexAllocator;
	private final SectionAllocator indexAllocator;
	private final List<MetalSectionBuffer> live = new ArrayList<>();

	public MetalSectionArena(final MetalDevice device, final long vertexBytes, final long indexBytes) {
		this.vertexBuffer = (MetalBuffer) device.createBuffer(() -> "cidercore section vertices", GpuBuffer.USAGE_VERTEX, vertexBytes);
		this.indexBuffer = (MetalBuffer) device.createBuffer(() -> "cidercore section indices", GpuBuffer.USAGE_INDEX, indexBytes);
		this.vertexAllocator = new SectionAllocator(vertexBytes, 16L);
		this.indexAllocator = new SectionAllocator(indexBytes, 4L);
	}

	public MetalBuffer vertexBuffer() {
		return this.vertexBuffer;
	}

	public MetalBuffer indexBuffer() {
		return this.indexBuffer;
	}

	@Override
	public SectionBuffer allocate(final int vertexStride, final int vertexBytes, final int indexBytes) {
		if (vertexStride <= 0 || vertexBytes <= 0 || indexBytes <= 0 || indexBytes % 4 != 0) {
			throw new IllegalArgumentException("invalid section sizes: stride=" + vertexStride + " vertices=" + vertexBytes + " indices=" + indexBytes);
		}
		long vertexAlignment = lcm(16L, vertexStride);
		long vertexOffset = this.vertexAllocator.allocate(vertexBytes, vertexAlignment);
		if (vertexOffset < 0L) {
			return null;
		}
		long indexOffset = this.indexAllocator.allocate(indexBytes, 4L);
		if (indexOffset < 0L) {
			this.vertexAllocator.free(vertexOffset, vertexBytes);
			return null;
		}
		MetalSectionBuffer buffer = new MetalSectionBuffer(vertexOffset, vertexBytes, vertexStride, indexOffset, indexBytes / 4);
		this.live.add(buffer);
		return buffer;
	}

	@Override
	public void upload(final SectionBuffer section, final ByteBuffer vertices, final ByteBuffer indices) {
		MetalSectionBuffer buffer = this.require(section);
		if (vertices.remaining() > buffer.vertexBytes()) {
			throw new IllegalArgumentException("vertices exceed the slice: " + vertices.remaining() + " > " + buffer.vertexBytes());
		}
		if (indices.remaining() != buffer.indexCount() * 4) {
			throw new IllegalArgumentException("indices exceed the slice: " + indices.remaining() + " != " + buffer.indexCount() * 4);
		}
		copy(vertices, this.vertexBuffer.contents() + buffer.vertexOffset);
		copy(indices, this.indexBuffer.contents() + buffer.indexOffset);
	}

	@Override
	public void free(final SectionBuffer section) {
		if (!(section instanceof MetalSectionBuffer buffer) || buffer.isClosed()) {
			return;
		}
		buffer.closed = true;
		this.live.remove(buffer);
		this.vertexAllocator.free(buffer.vertexOffset, buffer.vertexBytes);
		this.indexAllocator.free(buffer.indexOffset, buffer.indexCount * 4L);
	}

	@Override
	public long usedBytes() {
		return this.vertexAllocator.used() + this.indexAllocator.used();
	}

	@Override
	public long freeBytes() {
		return this.vertexAllocator.largestFreeSegment() + this.indexAllocator.largestFreeSegment();
	}

	@Override
	public int liveSections() {
		return this.live.size();
	}

	@Override
	public void close() {
		for (MetalSectionBuffer buffer : this.live) {
			buffer.closed = true;
		}
		this.live.clear();
		this.vertexBuffer.close();
		this.indexBuffer.close();
	}

	private MetalSectionBuffer require(final SectionBuffer section) {
		if (!(section instanceof MetalSectionBuffer buffer) || buffer.isClosed()) {
			throw new IllegalStateException("section buffer is closed or belongs to another arena");
		}
		return buffer;
	}

	private static void copy(final ByteBuffer source, final long destination) {
		if (source.isDirect()) {
			MemoryUtil.memCopy(MemoryUtil.memAddress(source), destination, source.remaining());
			return;
		}
		ByteBuffer staging = MemoryUtil.memAlloc(source.remaining());
		try {
			staging.put(source.duplicate());
			staging.flip();
			MemoryUtil.memCopy(MemoryUtil.memAddress(staging), destination, staging.remaining());
		} finally {
			MemoryUtil.memFree(staging);
		}
	}

	private static long lcm(final long a, final long b) {
		return a / gcd(a, b) * b;
	}

	private static long gcd(final long a, final long b) {
		return b == 0L ? a : gcd(b, a % b);
	}

	/** One arena slice; the renderer computes {@code baseVertex = vertexOffset / vertexStride}. */
	static final class MetalSectionBuffer implements SectionBuffer {
		final long vertexOffset;
		final int vertexBytes;
		final int vertexStride;
		final long indexOffset;
		final int indexCount;
		boolean closed;

		MetalSectionBuffer(final long vertexOffset, final int vertexBytes, final int vertexStride, final long indexOffset, final int indexCount) {
			this.vertexOffset = vertexOffset;
			this.vertexBytes = vertexBytes;
			this.vertexStride = vertexStride;
			this.indexOffset = indexOffset;
			this.indexCount = indexCount;
		}

		@Override
		public int indexCount() {
			return this.indexCount;
		}

		@Override
		public int vertexStride() {
			return this.vertexStride;
		}

		@Override
		public int vertexBytes() {
			return this.vertexBytes;
		}

		@Override
		public boolean isClosed() {
			return this.closed;
		}
	}
}
