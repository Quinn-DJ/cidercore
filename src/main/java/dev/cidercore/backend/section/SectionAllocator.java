package dev.cidercore.backend.section;

/**
 * First-fit free-list allocator over one buffer's byte range, with coalescing on free.
 *
 * <p>Pure arithmetic and therefore unit-testable without a GPU. Aligned allocation may consume a leading fragment; the
 * allocator keeps it as a free segment so later small allocations can reuse it. Offsets are byte offsets into the
 * buffer; sizes are positive.</p>
 */
public final class SectionAllocator {
	private final long capacity;
	private final long alignment;
	private long[] offsets = new long[16];
	private long[] sizes = new long[16];
	private int count;
	private long used;

	public SectionAllocator(final long capacity, final long alignment) {
		if (capacity <= 0L) {
			throw new IllegalArgumentException("capacity must be positive");
		}
		if (alignment <= 0L) {
			throw new IllegalArgumentException("alignment must be positive");
		}
		this.capacity = capacity;
		this.alignment = alignment;
		this.offsets[0] = 0L;
		this.sizes[0] = capacity;
		this.count = 1;
	}

	public long capacity() {
		return this.capacity;
	}

	public long used() {
		return this.used;
	}

	/** Bytes in free segments; fragmentation may make this larger than the biggest allocatable block. */
	public long freeBytes() {
		long free = 0L;
		for (int i = 0; i < this.count; i++) {
			free += this.sizes[i];
		}
		return free;
	}

	/** Allocates with the constructor's alignment. */
	public long allocate(final long size) {
		return this.allocate(size, this.alignment);
	}

	/** The largest single free segment (what a new allocation can actually use). */
	public long largestFreeSegment() {
		long largest = 0L;
		for (int i = 0; i < this.count; i++) {
			largest = Math.max(largest, this.sizes[i]);
		}
		return largest;
	}

	/**
	 * Allocates {@code size} bytes at an {@code alignment}-aligned offset.
	 *
	 * @return the byte offset, or {@code -1} when no free segment fits
	 */
	public long allocate(final long size, final long requestedAlignment) {
		if (size <= 0L) {
			throw new IllegalArgumentException("size must be positive");
		}
		if (requestedAlignment <= 0L) {
			throw new IllegalArgumentException("alignment must be positive");
		}
		for (int i = 0; i < this.count; i++) {
			long segmentOffset = this.offsets[i];
			long segmentSize = this.sizes[i];
			long aligned = alignUp(segmentOffset, requestedAlignment);
			long padding = aligned - segmentOffset;
			if (padding + size > segmentSize) {
				continue;
			}
			if (padding == 0L && size == segmentSize) {
				this.remove(i);
			} else if (padding == 0L) {
				this.offsets[i] = segmentOffset + size;
				this.sizes[i] = segmentSize - size;
			} else {
				// Keep the leading fragment free and put the remainder after the allocation.
				this.offsets[i] = segmentOffset;
				this.sizes[i] = padding;
				long remainderOffset = aligned + size;
				long remainderSize = segmentOffset + segmentSize - remainderOffset;
				if (remainderSize > 0L) {
					this.insert(i + 1, remainderOffset, remainderSize);
				}
			}
			this.used += size;
			return aligned;
		}
		return -1L;
	}

	/** Returns a block previously obtained from {@link #allocate}; merges with adjacent free segments. */
	public void free(final long offset, final long size) {
		if (size <= 0L) {
			return;
		}
		if (offset < 0L || offset + size > this.capacity) {
			throw new IllegalArgumentException("block outside the buffer");
		}
		int index = 0;
		while (index < this.count && this.offsets[index] < offset) {
			index++;
		}
		this.insert(index, offset, size);
		this.mergeAround(index);
		this.used -= size;
		if (this.used < 0L) {
			this.used = 0L;
		}
	}

	private void mergeAround(final int index) {
		int i = index;
		if (i > 0 && this.offsets[i - 1] + this.sizes[i - 1] == this.offsets[i]) {
			this.sizes[i - 1] += this.sizes[i];
			this.remove(i);
			i--;
		}
		if (i + 1 < this.count && this.offsets[i] + this.sizes[i] == this.offsets[i + 1]) {
			this.sizes[i] += this.sizes[i + 1];
			this.remove(i + 1);
		}
	}

	private static long alignUp(final long offset, final long alignment) {
		long remainder = offset % alignment;
		return remainder == 0L ? offset : offset + (alignment - remainder);
	}

	private void insert(final int index, final long offset, final long size) {
		if (this.count == this.offsets.length) {
			this.offsets = java.util.Arrays.copyOf(this.offsets, this.count * 2);
			this.sizes = java.util.Arrays.copyOf(this.sizes, this.count * 2);
		}
		System.arraycopy(this.offsets, index, this.offsets, index + 1, this.count - index);
		System.arraycopy(this.sizes, index, this.sizes, index + 1, this.count - index);
		this.offsets[index] = offset;
		this.sizes[index] = size;
		this.count++;
	}

	private void remove(final int index) {
		System.arraycopy(this.offsets, index + 1, this.offsets, index, this.count - index - 1);
		System.arraycopy(this.sizes, index + 1, this.sizes, index, this.count - index - 1);
		this.count--;
	}
}
