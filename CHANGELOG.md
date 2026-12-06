# Changelog

## 0.4.0 — unreleased

### Added

- **Section draw path (API v3).** `CidercoreApi.sections()` returns a `SectionRenderer` with a pooled
  `SectionArena` (one vertex + one 32-bit index buffer, sliced per section), a per-frame `SectionDrawList`
  (sections grouped by material bucket) and one `drawIndexedIndirect` per non-empty group. Per-section placement
  uses the 16-byte vanilla `CHUNK_DATA_INSTANCED` record (`int x, y, z; float visibility`) bound at vertex buffer
  slot 1, so a module pipeline can bind it exactly like the vanilla terrain pipeline.
- New types in `dev.cidercore.api.section`: `SectionRenderer`, `SectionArena`, `SectionBuffer`, `SectionDrawList`,
  `SectionStats`. New capability `CAPABILITY_SECTION_DRAW`.
- **Section culling and stats (API v3, Phase 2).** `SectionDrawList.camera(LevelRenderState)` takes vanilla's cull
  frustum; `addCulled` frustum- and distance-culls one section (returning the picked LOD index for the multi-level
  variant) and `SectionStats` now carries `culled`. `-Dcidercore.sectionStats=true` logs
  `submitted/culled/groups/commands/build/drawn` every 120 frames.
- **Compiled pipeline lookup for modules.** `PipelineRegistrar.compiled(Identifier)` returns the
  `CompiledRenderPipeline` for a registered pipeline (looked up per frame; invalidated by the next shader reload), so a
  module can `RenderPass.setPipeline` its own pipeline.
- **LOD fog extension.** `CidercoreFog.setLodRange(start, end)` stretches the world fog for LOD modules; the
  section camera uniform (now 176 bytes) also carries `FogColor` and `FogRange` so module shaders can fade like vanilla.
- **Default section arena raised again.** 384 MB vertices / 96 MB indices to fit 28-byte textured vertices.
- **Camera uniform for the section path.** `SectionRenderer.draw(RenderPass, LevelRenderState)` writes the core-owned
  144-byte `SectionCamera` uniform (std140: projection, view rotation, camera position) and binds it, so section
  pipelines need no device access for the camera.
- Dev-only harness `-Dcidercore.sectionTest=N` (`dev.cidercore.debug.SectionTestScene`) that draws N synthetic
  sections with the vanilla terrain pipeline; `-Dcidercore.sectionTest.shot=true` requests a screenshot and exits.

### Compatibility

- `API_VERSION` is now **3**. The v2 surface (`pipelines()`, `renderTypes()`, `frameStages()`) is unchanged, so
  modules compiled against v2 keep working; new modules should gate on capability bits.
- Contract: `docs/section-draw-adr.md`; Phase 1 evidence: `docs/screenshots/vista/phase1/README.md`.

## 0.3.0 — unreleased

### Added

- **Colored block light (core engine).** The core now owns a per-block light color registry, a camera-local 3D
  radiance volume (`RGBA16F`, 64×32×64 / 96×48×96 / 128×64×128 depending on quality), and the Metal compute passes
  that clear, inject, voxelize the material volume, propagate and scroll it. Propagation only runs for dirty volumes
  and camera-grid moves; a static frame costs nothing.
- **`CidercoreApi.coloredLights()`** returns the `ColoredLights` service: `registerBlock`, `registerTag`,
  `registerFilter`, `addEntityLightProvider`, `setEnabled`, `setStrength`, `setIterations`, `setVolumeSize`,
  `available`, `textureHandle`, `samplerHandle`, `prepareFrame`, `frameParams`, `dynamicLights`, `sample`. New types
  `LightColor`, `EntityLightProvider` and `ColoredLights.LightSample` live in `dev.cidercore.api`.
- **Built-in sources and filters.** Torches, soul torches, lanterns, campfires, lava, glowstone, sea lanterns,
  shroomlight, frog lights, end rods, crying obsidian, respawn anchors, redstone lamps/torches, copper torches and
  bulbs, candles (dyed candles use the dye color), amethyst clusters, sea pickles, cave vines and light blocks. The
  16 stained glass colors and panes, water, ice and leaves act as filters (tint × transmission).
- **Dynamic sources.** Held torches/lanterns (both hands), dropped glowing items, burning entities and glowing
  entities (allay, glow squid, magma cube, blaze) contribute chroma to the volume and up to eight RGB point lights
  (`dynamicLights`) for the short-range brightness vanilla block light does not carry.
- **Configuration.** `config/cidercore-lights.json` overrides block/tag/filter colors (exact API registrations win,
  then JSON, then built-in defaults; loaded on first world join, no hot reload yet).
- **Diagnostics.** `-Dcidercore.coloredLightsDebug=true` logs volume size, source count, propagation steps and the
  propagation CPU time every five seconds. The `-Dciderlight.benchGallery=true` benchmark scene builds an
  exhibition hall with one light source per niche.
- API contract: `docs/colored-lights-api.md`.

### Compatibility

- **`API_VERSION` stays at 2.** The colored-light surface is additive: existing module builds (e.g. Ciderlight 0.2.0)
  keep loading against Cidercore 0.3.0 without a rebuild. A module that wants colored light must gate on
  `CidercoreApi.supports(CidercoreApi.CAPABILITY_COLORED_LIGHTS)` and keep a fallback for older cores.
- The colored-light CPU/GPU work only happens when a module calls `prepareFrame`; a core-only installation pays
  nothing for it.

### Notes

- The engine is renderer-agnostic: it produces a 3D texture plus twelve frame floats, and whatever shader module
  samples them decides the look. Ciderglow samples it at the terrain vertex stage; Ciderlight does not use it yet.
