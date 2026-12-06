package dev.cidercore.backend.section;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.cidercore.api.section.SectionBuffer;
import dev.cidercore.api.section.SectionStats;
import org.junit.jupiter.api.Test;

class MetalSectionDrawListTest {
    @Test
    void keepsOrderAndGroups() {
        MetalSectionDrawList list = new MetalSectionDrawList();
        SectionBuffer first = buffer(6);
        SectionBuffer second = buffer(3);
        list.add(first, 0, 1, 2, 3, 1.0F);
        list.add(second, 1, 4, 5, 6, 0.25F);
        list.add(first, 0, 7, 8, 9, 0.0F);
        assertEquals(3, list.size);
        assertEquals(0, list.groups[0]);
        assertEquals(1, list.groups[1]);
        assertEquals(4, list.xs[1]);
        assertEquals(0.25F, list.visibility[1]);
        list.clear();
        assertEquals(0, list.size);
        assertSame(SectionStats.EMPTY, list.stats());
    }

    @Test
    void rejectsGroupsOutsideTheSupportedRange() {
        MetalSectionDrawList list = new MetalSectionDrawList();
        assertThrows(IllegalArgumentException.class, () -> list.add(buffer(3), MetalSectionDrawList.MAX_GROUPS, 0, 0, 0, 1.0F));
    }

    private static SectionBuffer buffer(int indices) {
        return new SectionBuffer() {
            @Override
            public int indexCount() {
                return indices;
            }

            @Override
            public int vertexStride() {
                return 28;
            }

            @Override
            public int vertexBytes() {
                return indices * 28;
            }

            @Override
            public boolean isClosed() {
                return false;
            }
        };
    }
}
