package dev.cidercore.api.section;

/**
 * One section's geometry inside a {@link SectionArena}: a vertex slice and a 32-bit index slice.
 *
 * <p>Obtained from {@link SectionArena#allocate}. The buffer stays valid until {@link SectionArena#free} or
 * {@link SectionArena#close()}; drawing a freed buffer is a module bug (the renderer logs and skips it).</p>
 */
public interface SectionBuffer {
	/** Number of indices in the section's index slice (created by {@link SectionArena#allocate}). */
	int indexCount();

	/** The vertex stride this slice was allocated for, in bytes. */
	int vertexStride();

	/** The vertex slice size, in bytes. */
	int vertexBytes();

	/** Whether the buffer was freed (or the arena closed). */
	boolean isClosed();
}
