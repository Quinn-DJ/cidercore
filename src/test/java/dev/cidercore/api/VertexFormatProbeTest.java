package dev.cidercore.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.junit.jupiter.api.Test;

/** Guards the vertex layouts the section draw path and its test scene rely on. */
class VertexFormatProbeTest {
    @Test
    void terrainBlockFormatIsUnchanged() {
        VertexFormat format = DefaultVertexFormat.BLOCK;
        assertEquals(28, format.getVertexSize());
        assertEquals(0, format.getStepRate());
        assertEquals("Position", format.getElements().getFirst().name());
        assertEquals(0, format.getElement("Position").offset());
        assertEquals(12, format.getElement("Color").offset());
        assertEquals(16, format.getElement("UV0").offset());
        assertEquals(24, format.getElement("UV2").offset());
    }

    @Test
    void chunkDataIsThePerInstanceSectionRecord() {
        VertexFormat format = DefaultVertexFormat.CHUNK_DATA_INSTANCED;
        assertEquals(24, format.getVertexSize(), "the section record the renderer writes is 24 bytes");
        assertEquals(1, format.getStepRate(), "section data must be per-instance");
        assertEquals(0, format.getElement("ChunkPosition").offset());
        assertEquals(12, format.getElement("ChunkVisibility").offset());
        assertEquals(16, format.getElement("BufferStartOffsets").offset());
    }
}
