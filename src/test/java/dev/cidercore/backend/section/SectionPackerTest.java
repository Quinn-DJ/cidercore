package dev.cidercore.backend.section;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

class SectionPackerTest {
    @Test
    void packsTheInstanceRecord() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder());
        SectionPacker.packInstance(buffer, 0, 32, 64, -96, 0.5F);
        assertEquals(32, buffer.getInt(0));
        assertEquals(64, buffer.getInt(4));
        assertEquals(-96, buffer.getInt(8));
        assertEquals(0.5F, buffer.getFloat(12));
    }

    @Test
    void packsTheIndirectCommand() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(20).order(ByteOrder.nativeOrder());
        SectionPacker.packCommand(buffer, 0, 6, 12, 3, 7);
        assertEquals(6, buffer.getInt(0), "indexCount");
        assertEquals(1, buffer.getInt(4), "instanceCount");
        assertEquals(12, buffer.getInt(8), "firstIndex");
        assertEquals(3, buffer.getInt(12), "baseVertex");
        assertEquals(7, buffer.getInt(16), "baseInstance");
        assertEquals(20, SectionPacker.COMMAND_BYTES);
        assertEquals(16, SectionPacker.INSTANCE_BYTES);
    }

    @Test
    void secondRecordDoesNotOverwriteTheFirst() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder());
        SectionPacker.packInstance(buffer, 0, 1, 2, 3, 1.0F);
        SectionPacker.packInstance(buffer, 1, 4, 5, 6, 0.0F);
        assertEquals(1, buffer.getInt(0));
        assertEquals(4, buffer.getInt(16));
        assertEquals(6, buffer.getInt(24));
    }
}
