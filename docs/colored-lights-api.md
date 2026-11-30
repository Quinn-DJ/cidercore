# Cidercore colored-light API (additive in 0.3.0)

Cidercore 0.3.0 adds the colored-light service. The surface is **additive**: `CidercoreApi.API_VERSION` stays at
**2**, so modules compiled against API v2 keep loading, and Ciderlight 0.2.0 / Cidervista need no rebuild. A module
that wants colored light gates on `CidercoreApi.CAPABILITY_COLORED_LIGHTS` and keeps a warm (monochrome) fallback for
older cores. See `CHANGELOG.md`.

## Capability

`CidercoreApi.CAPABILITY_COLORED_LIGHTS` (`1 << 4`) is set by every 0.3.0 core. It is the only signal a module needs:
`API_VERSION` deliberately does not change, because nothing on the v1/v2 surface changed.

## Surface

```java
CidercoreApi.coloredLights() -> ColoredLights
```

| Method | Contract |
| --- | --- |
| `registerBlock(Block, LightColor, float strength)` | Exact block source. Later exact registrations win over tags/JSON/defaults. |
| `registerTag(TagKey<Block>, LightColor, float strength)` | Tag source; exact block registrations win. |
| `registerFilter(Block, LightColor tint, float transmission)` | Colored-light filter (stained glass, water, ice, leaves). API beats JSON/default. |
| `addEntityLightProvider(EntityLightProvider)` | Extra dynamic providers; the built-in held/dropped/burning/glowing sources already run in the core. |
| `setEnabled(boolean)` | Feature toggle; disabled frames sample the warm fallback, volume resources stay allocated. |
| `setStrength(float)` | Chroma blend 0..2; 1 is tuned. |
| `setIterations(int)` | Propagation steps, clamped 4..64. |
| `setVolumeSize(int x, int y, int z)` | Volume dimensions; rounded to multiples of 8 and clamped. Resizes live. |
| `available()` | Feature enabled and a GPU volume is initialized. |
| `textureHandle()` / `samplerHandle()` | 3D `RGBA16F` volume and clamp/linear sampler for the renderer. Do not release. |
| `farTextureHandle()` | The coarse far volume (one texel per four blocks, 384×192×384 blocks), or 0. Same sampler. |
| `farFrameParams()` | 12 floats for the far volume: origin-relative xyz, enabled, inverse size xyz, then the same fade/per-frame fields as `frameParams()`. |
| `prepareFrame(Vec3 cameraPos, float partialTick)` | Called once per frame by the shader module before binding; updates sources and propagation. |
| `frameParams()` | 12 floats: origin-relative xyz, enabled, inverse size xyz, strength, transmission, fade, reserved. |
| `dynamicLights(Vec3 cameraPos, float[] out)` | Up to 8 dynamic point lights: held torches/lanterns (both hands), dropped glowing items, burning and glowing entities. 7 floats each (world xyz, rgb, intensity). |
| `sample(Vec3)` | Reserved debug/query hook; currently returns `null` (GPU readback not implemented). |

## Dynamic lights

Vanilla's lightmap has no brightness for an item in the hand or a burning entity, so the chroma decode alone cannot
show them. `dynamicLights` is the other half: up to eight short-range RGB point lights that a shader module adds on top.
Ciderglow adds them to every terrain and particle vertex over a short range.

Each voxel is `RGBA16F`: RGB is radiance (`color × relative strength`), A is the surviving transmission. The shader is
expected to normalize RGB to a chroma and keep vanilla's block-light brightness (the "v1 chroma decode" the design
doc describes), so a colored light never double-counts brightness.

## Threads and lifecycle

- Register from client init/resource reload; the registry is thread-safe.
- `prepareFrame`, `textureHandle`, `samplerHandle` and `frameParams` are called on the render thread.
- `setVolumeSize` may release and reallocate GPU resources; old handles are released after the next submit. Call it
  before `prepareFrame` in the frame that changes quality.
- A shader module calls `setEnabled`/`setStrength`/`setIterations`/`setVolumeSize` each frame from its settings; the
  core only acts when a value changes. Nothing runs unless a module calls `prepareFrame`, so a core-only
  installation pays nothing.

## Far volume

The near volume is camera-local by design: `prepareFrame` only sees the blocks around the player, so a lit niche 100
blocks away would keep vanilla's warm light. The core therefore keeps a world-space index of light sources (built from
the loaded chunks, palette-filtered, updated on chunk loads and block changes) and maintains a second, coarse volume
from it: one texel per four blocks, 384×192×384 blocks, propagated 16 steps, no material. A shader module samples it
where the near volume has no data; the vanilla block-light term still gates the tint, so far light does not bleed onto
surfaces that are dark. `-Dciderglow.far=false` disables it for A/B runs.

## Binding contract for a shader module

The core does not bind the volume into any pipeline; the module does, from its render hook, and picks indices free in
the pipeline it patches:

- `textureHandle()` at a free `texture(N)` slot, `samplerHandle()` at the matching `sampler(N)` slot.
- `frameParams()` as a small constant buffer, or split into fields already present in the shader.
- Bind for the vertex stage when sampling per vertex (Ciderglow does this) and for the fragment stage when sampling
  per fragment. Metal keeps buffer and texture namespaces separate.

## Precedence

1. Exact `registerBlock` (and `registerFilter`) from a mod.
2. `config/cidercore-lights.json`.
3. Built-in defaults.

JSON is loaded once on first world join; no hot reload yet. Shapes, colors and the `filters` entry are documented in
the workspace `docs/colored-lighting-design.md` §8.2 (the file name there is the pre-split `ciderlight-lights.json`;
the core now reads `cidercore-lights.json`).

## Debug

`-Dcidercore.coloredLightsDebug=true` logs volume size, source count, step count and propagation CPU time every 5 s.
