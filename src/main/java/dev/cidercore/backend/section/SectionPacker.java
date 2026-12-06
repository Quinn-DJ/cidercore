package dev.cidercore.backend.section;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Byte layout of the two records the section renderer writes per frame.
 *
 * <p>Pure functions over a little-endian {@link ByteBuffer}, unit-testable without a GPU:</p>
 *
 * <ul>
 *   <li><b>instance</b> (16 B, vertex buffer slot 1, step rate 1): {@code int x, y, z; float visibility}. This is the
 *       same record vanilla uses for terrain chunk data ({@code CHUNK_DATA_INSTANCED}), so a module pipeline can bind
 *       it exactly like the vanilla terrain pipeline does.</li>
 *   <li><b>command</b> (20 B, indirect parameters): {@code u32 indexCount, u32 instanceCount, u32 firstIndex,
 *       i32 baseVertex, u32 baseInstance}.</li>
 * </ul>
 */
public final class SectionPacker {
	public static final int INSTANCE_BYTES = 16;
	public static final int COMMAND_BYTES = 20;

	private SectionPacker() {
	}

	/** Writes one instance record at {@code index}. The buffer must be little-endian. */
	public static void packInstance(final ByteBuffer destination, final int index, final int x, final int y, final int z, final float visibility) {
		int base = index * INSTANCE_BYTES;
		destination.putInt(base, x);
		destination.putInt(base + 4, y);
		destination.putInt(base + 8, z);
		destination.putFloat(base + 12, visibility);
	}

	/** Writes one indirect command at {@code index}. The buffer must be little-endian. */
	public static void packCommand(final ByteBuffer destination, final int index, final int indexCount, final int firstIndex, final int baseVertex, final int baseInstance) {
		int base = index * COMMAND_BYTES;
		destination.putInt(base, indexCount);
		destination.putInt(base + 4, 1); // instanceCount: one instance per section
		destination.putInt(base + 8, firstIndex);
		destination.putInt(base + 12, baseVertex);
		destination.putInt(base + 16, baseInstance);
	}

	/** A native-order (little-endian on every supported platform) direct buffer for copying into a GPU buffer. */
	public static ByteBuffer nativeBuffer(final long bytes) {
		return java.nio.ByteBuffer.allocateDirect((int) bytes).order(ByteOrder.nativeOrder());
	}
}
