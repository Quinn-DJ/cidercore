package dev.cidercore.api.section;

import java.nio.ByteBuffer;

/**
 * Pooled GPU memory for section geometry: one big vertex buffer and one big index buffer, sliced per section.
 *
 * <p>Obtained from {@link SectionRenderer#arena()}. The arena owns its buffers for the renderer's lifetime; a module
 * allocates a slice per section once, uploads the mesh, and frees the slice when the section unloads. The renderer binds
 * the vertex buffer at slot 0 and the index buffer with 32-bit indices, so a section's indices are section-local and
 * start at 0.</p>
 *
 * <p>Threads: {@link #allocate}/{@link #upload}/{@link #free} run on the render thread between frames (for example in
 * a {@code BEFORE_FRAME} stage), never inside a render pass.</p>
 */
public interface SectionArena extends AutoCloseable {
	/**
	 * Reserves one section slice.
	 *
	 * @param vertexStride the module's vertex size in bytes; slices are aligned to it so {@code baseVertex} is exact
	 * @param vertexBytes  the vertex slice size in bytes
	 * @param indexBytes   the index slice size in bytes (32-bit indices; must be a multiple of 4)
	 * @return the slice handle, or {@code null} when the arena is out of memory (the caller keeps its fallback)
	 */
	SectionBuffer allocate(int vertexStride, int vertexBytes, int indexBytes);

	/**
	 * Copies the mesh bytes into the slice. Both buffers are consumed from their current position to their limit; the
	 * caller keeps ownership of them. Throws {@link IllegalArgumentException} when the data does not fit.
	 */
	void upload(SectionBuffer buffer, ByteBuffer vertices, ByteBuffer indices);

	/** Releases the slice; a no-op when the buffer is already closed. */
	void free(SectionBuffer buffer);

	/** Bytes currently in use across the vertex and index buffers (diagnostics). */
	long usedBytes();

	/** Bytes the arena can still hand out (vertex and index combined, before fragmentation). */
	long freeBytes();

	/** How many section slices are currently allocated. */
	int liveSections();

	@Override
	void close();
}
