# Section drawing ADR — core-side section draw list (API v3)

Status: **decided 2026-12-06; Phase 1, 2 and the Phase 4 render additions are implemented and validated** (cidercore `0.4.0` / `API_VERSION=3`).
Consumers: `vista` (LOD terrain) and any module that draws many small, independently-placed geometry chunks.

---

## 1. Problem

A LOD module draws thousands of small meshes ("sections"), each with its own world origin and LOD level.
Doing that with one `drawIndexed` per section costs thousands of submissions per frame. The core already has
`drawIndexedIndirect` (20-byte command stride) and the Metal backend implements it, but there is no supported way to:

1. pool section geometry in a few GPU buffers,
2. feed per-section placement without a per-draw uniform,
3. submit all sections of a material group with one indirect draw,
4. get a stable, documented contract for the shader-side section record.

## 2. Evidence from the vanilla terrain path (26.3)

| Fact | Source |
| --- | --- |
| Terrain vertex format `BLOCK`: stride **28**, stepRate 0 — `Position` RGB32_FLOAT, `Color` RGBA8_UNORM, `UV0` RG32_FLOAT, `UV2` RG16_SINT | `DefaultVertexFormat.BLOCK` |
| Section data format `CHUNK_DATA_INSTANCED`: stride **16**, stepRate 1 — `ChunkPosition` RGB32_SINT @0, `ChunkVisibility` R32_FLOAT @12 | `DefaultVertexFormat.CHUNK_DATA_INSTANCED` |
| Terrain pipelines bind the per-instance record at **vertex buffer slot 1**, attribute 4 | `MetalRenderPipeline.java:99-113`, `terrain.metal` `VertexIn` |
| Each terrain draw is one indirect command: `indexCount, instanceCount, firstIndex, baseVertex, baseInstance` (20 B) | `MetalRenderPass.drawIndexedIndirect` |
| Vanilla's terrain shader computes world position as `Position + (ChunkPosition - CameraBlockPos) + CameraOffset` | `terrain.metal` `camera_relative` |
| Metal backend binds slot-1 buffers with `passSetVertexBuffer` and uses `baseInstance` per command | `MetalRenderPass.setVertexBuffer` |

**Conclusion:** the exact pattern this API needs — shared vertex/index buffers, a per-instance section record indexed by
`baseInstance`, one indirect draw for many sections, camera-relative math in the shader — is already the vanilla terrain
path. No new native code is required.

## 3. Options

### A. Bake the section origin into every vertex
Zero new plumbing (vanilla `BLOCK` did this historically), but costs 12 B per vertex. At 10k sections × ~200 vertices
that is 24 MB extra per LOD ring, and it prevents reusing one section mesh at two origins.

### B. Per-instance section record + `baseInstance` (chosen)
One 16-byte record per drawn section (`int x, y, z; float visibility`), bound once per pass at vertex slot 1, indexed by
`baseInstance`. Geometry stays section-local; the shader adds the origin. Memory: 16 B/section (160 KB for 10k).
This is exactly what `CHUNK_DATA_INSTANCED` + vanilla terrain does, so the backend, the pipeline declaration and the
vertex descriptor code already support it.

### C. Per-draw uniform (`drawMultipleIndexed`)
The Metal backend has no native multi-draw-with-separate-uniforms; the frontend loops per draw. That reintroduces the
one-submission-per-section cost. Rejected.

## 4. API (v3, additive)

New package `dev.cidercore.api.section`:

```java
public interface SectionRenderer extends AutoCloseable {   // CidercoreApi.sections()
    SectionArena arena();
    SectionDrawList list();
    void draw(RenderPass pass);   // caller sets its pipeline first
}

public interface SectionArena {
    SectionBuffer allocate(int vertexStride, int vertexBytes, int indexBytes);
    void upload(SectionBuffer buffer, ByteBuffer vertices, ByteBuffer indices);
    void free(SectionBuffer buffer);
}

public interface SectionDrawList {
    void clear();
    void camera(LevelRenderState state);              // Phase 2: vanilla cull frustum + position
    void add(SectionBuffer section, int group, int x, int y, int z, float visibility);
    boolean addCulled(SectionBuffer section, int group, int x, int y, int z,
                      float size, float visibility, float maxDistance);          // Phase 2
    int addCulled(SectionBuffer[] byLod, int group, int x, int y, int z,
                  float size, float visibility, float[] maxDistancePerLod);     // Phase 2: LOD pick
    SectionStats stats();
}

public record SectionStats(int sections, int groups, int commands, long buildNanos) {}
```

Capability: `CAPABILITY_SECTION_DRAW`, version `API_VERSION = 3`.

### 4.1 Contract

* **Instance record** (16 B, vertex buffer slot 1, stepRate 1): `int x, y, z` = section origin in block coordinates,
  `float visibility` = 0..1. Shaders add this to section-local positions and subtract the camera block position.
* **Geometry**: `vertexStride` is declared at allocation; slices are `vertexStride`-aligned so `baseVertex` is exact.
  Indices are 32-bit and section-local (start at 0).
* **Groups**: `group` is a caller-chosen material bucket (e.g. 0 = opaque, 1 = translucent, 2 = foliage). One indirect
  draw is issued per non-empty group, so the number of draw calls is the number of groups (design target ≤ 8).
* **Ordering**: `baseInstance` refers to the packed instance order (same order as `add`), so groups may be interleaved.
* **Pipeline ownership**: `draw` does **not** set a pipeline or uniforms. The caller sets its pipeline (whose vertex
  format must declare slot 1 as per-instance with the record above) before calling `draw`. The core section API only
  owns buffers, packing and submission.
* **Culling (Phase 2)**: `addCulled` tests the section's cube of edge `size` against vanilla's prepared
  `CameraRenderState.cullFrustum` and the caller's distance budget, picking the LOD level whose `maxDistancePerLod`
  covers the section. `camera(...)` must be called after `clear()`; without a frame frustum the call degrades to
  distance-only culling and logs once.
* **Threads**: `draw` and `clear`/`add` are render-thread only. `upload`/`free` may run on the render thread between
  frames (not inside a render pass).

### 4.2 Deferred to Phase 4

Obtaining a **compiled** pipeline handle for a module-registered pipeline (`PipelineRegistrar`) is a separate gap: the
game keeps compiled pipelines private to `ShaderManager`. Phase 4 adds a core-side capture (mixin on the shader-reload
apply step) so a module can `pass.setPipeline(compiled)` for its own pipeline. Phase 1's in-game proof therefore uses
the vanilla terrain pipeline that is already current at `AFTER_OPAQUE`, with geometry in `BLOCK` format.

## 5. Buffer plan

| Buffer | Usage | Capacity (default) |
| --- | --- | --- |
| vertices | `USAGE_VERTEX` | 192 MB (`-Dcidercore.sections.vertexBytes`) |
| indices | `USAGE_INDEX` | 64 MB (`-Dcidercore.sections.indexBytes`) |
| instances | `USAGE_VERTEX` | 65 536 records × 16 B |
| commands | `USAGE_INDIRECT_PARAMETERS` | 65 536 × 20 B |

Allocations use a first-fit free list with coalescing (`SectionAllocator`); vertex slices are aligned to
`lcm(16, vertexStride)` so `baseVertex = vertexOffset / vertexStride` is exact for any stride, index slices to 4 B. Uploads memcpy into the shared Metal buffer (`MetalBuffer.contents()`); no staging
copy is needed on Apple Silicon. Commands and instance records are packed per frame into CPU arrays and memcpy'd once.

## 6. Test scene (Phase 1 gate)

`-Dcidercore.sectionTest=N` draws N synthetic 32×32 quads in a grid, one per section, using the vanilla terrain pipeline
at `AFTER_OPAQUE`:

* 3 material groups (N/3 each) → 3 indirect draws;
* instance records carry the section origin and visibility;
* stats (sections, groups, commands, build µs) logged every 60 frames;
* optional `-Dcidercore.sectionTest.shot=true` teleports the player above the grid, hides the HUD, screenshots at frame
  240 and exits.

Acceptance: 1k and 10k sections render at the correct positions with correct depth; 10k → ≤ 8 draws; list build +
packing < 1.5 ms; `:cidercore:build` and headless tests green.

## 7. Phase 1 results (2026-12-06)

Measured with `-Dcidercore.sectionTest=N` on the M3 dev client (`-PcoreOnly`, vanilla terrain pipeline at `AFTER_OPAQUE`):

| Metric | 1k | 10k | Gate |
| --- | --- | --- | --- |
| indirect draws | 3 | 3 | ≤ 8 ✅ |
| list build + packing p50 | ~39 µs | ~62 µs | < 1.5 ms ✅ |
| p95 / max | 116 / 136 µs | 68 / 263 µs | — |
| geometry submitted | 0.13 MB | 1.30 MB | — |

The flat 32×32 / 100×100 checkerboard fields tile without gaps, seams or Z-fighting, and depth matches the main pass
(the field correctly occludes and is occluded by world geometry). Evidence and reproduce commands:
`docs/screenshots/vista/phase1/README.md` (in the umbrella workspace).

Headless tests cover the allocator (alignment, coalescing, exhaustion), the record packing (instance 16 B, command
20 B), the draw-list grouping and the culling (frustum behind-camera, distance budget, LOD pick); `:cidercore:build` is
green.

### Phase 2 — culling and stats

`clear()` → `draw()` is now timed as one build phase; `SectionStats` carries `culled`. Same 10k scene, spread over
3200×3200 with the camera at the south edge:

| Mode | submitted | culled | groups | build p50 | p95 | drawn |
| --- | --- | --- | --- | --- | --- | --- |
| no culling | 10000 | 0 | 3 | 325 µs | 436 µs | 1.30 MB |
| culling | 4992 | 5008 | 3 | 202 µs | 492 µs | 0.65 MB |

Culling halves the submitted set at 3 draws and lowers the build p50 (the frustum/distance tests are cheaper than
packing the extra 5k commands). Evidence: `docs/screenshots/vista/phase2/README.md` in the umbrella workspace.

## 7b. Phase 4 additions (module pipelines can draw)

Two additive pieces made a module pipeline usable, without a version bump:

* **`PipelineRegistrar.compiled(Identifier)`** — the compiled handle from
  `RenderSystem.getCompiledPipelineNullable(pipeline)`, looked up per frame after a shader reload. Modules call
  `RenderPass.setPipeline(compiled)`.
* **`SectionRenderer.draw(RenderPass, LevelRenderState)`** — the core owns a 144-byte camera UBO (std140:
  `mat4 Projection`, `mat4 ViewRotation`, `vec4 CameraPos`), writes it from the frame state and binds it under the
  name `SectionCamera`; a module pipeline declares that one uniform block and needs no device access.

A module's section pipeline therefore declares: vertex binding 0 = section-local geometry, binding 1 = the same
16-byte per-instance record, one `SectionCamera` uniform block, depth test enabled. Vista's `vista:lod_terrain`
pipeline is the reference implementation.

## 8. Risks

| Risk | Mitigation |
| --- | --- |
| Vanilla's current pipeline at `AFTER_OPAQUE` is not terrain | Verified by the 1k screenshot; if not, force `pass.setPipeline` once Phase 4 lands |
| Slot-1 binding with our buffer corrupts vanilla culling state in the same pass | Core-only test; `captureTerrain` is skipped when no `FrameExtension` is installed |
| Allocator fragmentation over long sessions | Coalescing free list + capacity counters in stats; compaction deferred to P2 |
| Module pipelines cannot be obtained (compiled handle) | Phase 4 item, tracked in §4.2; not needed by the Phase 1 gate |
| In-game screenshot inside the main pass | `Screenshot.grab` on the encoder fails inside an open pass; the harness marks the gate and leaves time for an external window capture (Phase 1 evidence) |
