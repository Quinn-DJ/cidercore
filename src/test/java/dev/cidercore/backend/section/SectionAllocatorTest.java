package dev.cidercore.backend.section;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SectionAllocatorTest {
    @Test
    void handsOutPackedBlocks() {
        SectionAllocator allocator = new SectionAllocator(1024L, 16L);
        assertEquals(0L, allocator.allocate(100L));
        assertEquals(112L, allocator.allocate(100L, 16L));
        assertEquals(212L, allocator.allocate(100L, 4L));
        assertEquals(300L, allocator.used());
    }

    @Test
    void alignsToArbitraryStride() {
        SectionAllocator allocator = new SectionAllocator(4096L, 16L);
        long first = allocator.allocate(112L, 28L);
        long second = allocator.allocate(112L, 28L);
        long third = allocator.allocate(112L, 28L);
        assertEquals(0L, first);
        assertEquals(0L, second % 28L);
        assertEquals(0L, third % 28L);
        assertTrue(second >= first + 112L);
        assertTrue(third >= second + 112L);
    }

    @Test
    void freeCoalescesWithNeighbours() {
        SectionAllocator allocator = new SectionAllocator(1024L, 16L);
        long a = allocator.allocate(256L);
        long b = allocator.allocate(256L);
        long c = allocator.allocate(256L);
        allocator.free(b, 256L);
        allocator.free(c, 256L);
        assertEquals(256L, allocator.used());
        // The merged 512-byte hole must fit a 512-byte allocation.
        assertEquals(b, allocator.allocate(512L));
        assertEquals(768L, allocator.used());
        allocator.free(a, 256L);
        assertEquals(512L, allocator.used());
    }

    @Test
    void reportsExhaustion() {
        SectionAllocator allocator = new SectionAllocator(256L, 16L);
        assertEquals(0L, allocator.allocate(256L));
        assertEquals(-1L, allocator.allocate(16L));
        assertEquals(256L, allocator.used());
        assertEquals(0L, allocator.freeBytes());
    }
}
