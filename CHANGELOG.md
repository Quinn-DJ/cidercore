# Changelog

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

- **`API_VERSION` stays at 2.** The colored-light surface is additive: existing Ciderlight 0.2.0 and Cidervista
  builds keep loading against Cidercore 0.3.0 without a rebuild. A module that wants colored light must gate on
  `CidercoreApi.supports(CidercoreApi.CAPABILITY_COLORED_LIGHTS)` and keep a fallback for older cores.
- The colored-light CPU/GPU work only happens when a module calls `prepareFrame`; a core-only installation pays
  nothing for it.

### Notes

- The engine is renderer-agnostic: it produces a 3D texture plus twelve frame floats, and whatever shader module
  samples them decides the look. Ciderglow samples it at the terrain vertex stage; Ciderlight does not use it yet.
