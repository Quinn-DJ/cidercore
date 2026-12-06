# Cidercore render-extension API (v2)

Status: v2 implemented in cidercore 0.2.0+; **v3** (0.4.0) adds the section draw path (`CidercoreApi.sections()`,
see `section-draw-adr.md`). Audiences: any module that needs its own render pipelines, render types or level-frame
hooks (the shader modules use `FrameExtension`; LOD-style modules use the registries below plus the section path).
The API is additive to v1: `CidercoreApi.pipelineReload()`, `settings()`, `config(...)` are unchanged.

This document is the contract for `dev.cidercore.api` v2. It covers registration order, threads, failure/fallback
semantics and the pre-framework (temporary mixin/reflection) behaviour each part replaces.

---

## 1. Version and capabilities

```java
if (CidercoreApi.API_VERSION < 2) {
    ExampleMod.LOGGER.warn("ExampleMod needs cidercore API v2 for custom pipelines; disabled");
    // keep the mod's own primitive fallback; do not use pipelines()/renderTypes()/frameStages()
}
```

| Constant | Meaning |
| --- | --- |
| `CidercoreApi.API_VERSION` | Surface version. **2** is the first render-extension version. |
| `CAPABILITY_PIPELINE_REGISTRAR` | `CidercoreApi.pipelines()` behaves as documented here. |
| `CAPABILITY_RENDER_TYPE_FACTORY` | `CidercoreApi.renderTypes()` behaves as documented here. |
| `CAPABILITY_FRAME_STAGES` | `CidercoreApi.frameStages()` behaves as documented here. |
| `CAPABILITY_SECTION_DRAW` | `CidercoreApi.sections()` behaves as documented in `section-draw-adr.md` (API v3). |
| `CAPABILITIES` / `supports(int mask)` | Combined mask and the check for it (`supports(CAP_X \| CAP_Y)`). |

Prefer checking the capability bit of the feature actually used, so a future core can drop one feature without
disabling a module entirely. `CidercoreContext` mirrors the three accessors as default methods.

---

## 2. `PipelineRegistrar` — custom render pipelines + GLSL

### 2.1 What it replaces

Before v2, a module had to hook `RenderPipelines#optionalPipelines`, `ShaderManager.Configs#getShader` and
`ShaderManager#reload` with its own mixins to inject pipelines, classpath GLSL and a retry hook. The registrar is the
supported version of exactly that: the modules register, the core owns the mixins.

### 2.2 Registering

```java
private static final RenderPipeline TERRAIN = RenderPipeline.builder()
    .withLocation(Identifier.fromNamespaceAndPath(ExampleMod.MOD_ID, "terrain"))
    .withVertexShader(Identifier.fromNamespaceAndPath(ExampleMod.MOD_ID, "core/terrain"))
    .withFragmentShader(Identifier.fromNamespaceAndPath(ExampleMod.MOD_ID, "core/terrain"))
    // bind groups, vertex format, color/depth state ... as needed
    .build();

@Override
public void onInitializeClient() {
    CidercoreApi.pipelines().register(TERRAIN, ExampleClient.class);
}
```

* **When:** during client initialisation (a `ClientModInitializer`, or a `CidercoreModule#initialise`), i.e. before the
  game's first shader reload. Pipelines are picked up by a reload; a registration that happens after one waits for the
  next reload (resource reload, or the core's hot apply).
* **Idempotent by location:** registering the same pipeline twice is a no-op; a second, different instance claiming an
  already registered `Identifier` is rejected and logged (locations must be unique).
* Registered pipelines are appended to `RenderPipelines.optionalPipelines()` after vanilla's entries and the
  "shadowed-name" re-additions, deduplicated by identity. So:
  * the game's normal shader reload compiles them (no manual `GpuDevice.compilePipeline` call);
  * **a compile failure is a warning, not a fatal reload error** — the module falls back, the game keeps running.
* The API only registers pipelines; how they are drawn (a `RenderType`, a `RenderPass`) is the module's job, see
  §3 and §4.

### 2.3 `ShaderSource` — GLSL delivery without Fabric API

`register(pipeline, source)` takes a `dev.cidercore.api.ShaderSource` (not renderpearl's interface of the same name):
`source(shaderId, stage)` returns the GLSL for exactly that pipeline shader id and stage, or `null` to let the game's
resource manager (resource packs) provide it. The per-id/per-stage dispatch is what lets a pipeline have different
vertex and fragment shader files and lets the game's `ShaderManager` consult it exactly like its own source.

Classpath helpers (the recommended form for this mod family, which has no Fabric API resource-loader):

```java
// Conventional location derived from the pipeline's shader ids:
//   examplemod:core/terrain -> /assets/examplemod/shaders/core/terrain.vsh|.fsh
CidercoreApi.pipelines().register(TERRAIN, ExampleClient.class);

// Explicit base path (no extension), when assets do not follow that convention:
CidercoreApi.pipelines().register(TERRAIN, ExampleClient.class,
    "/assets/examplemod/shaders/core/terrain");
```

* `anchor` is a class from the module's jar/classpath group (its classloader is used to read the resources); it does
  not have to be the pipeline class.
* Sources are read once per id/stage and cached. A missing classpath file is **logged (warn) and returns `null`**: the
  lookup falls through to the resource manager and the shader compiler reports its normal "couldn't find source" for
  the optional pipeline. This never throws into the shader reload.
* Precedence: a registered source answers first; resource-pack overrides of the same shader id are not seen while the
  registration provides it. Use `ShaderSource.NONE` for `(id, stage) -> null` if a module provides its GLSL through
  real resources instead.
* Threads: `ShaderSource#source` is called from the shader compiler's executor during a reload; helper
  implementations are synchronized. Custom implementations must be thread-safe.
* **Several pipelines may share one shader id** (e.g. four material variants of one terrain shader): each registration
  is looked up per id/stage and the first registered source that returns non-null wins. Registering the same
  `ShaderSource` convention for all of them yields the same text, so this is harmless; if sources differ for one id,
  make them agree (the game compiles that id once per stage).
* **Includes are not part of v2.** `#include` files are still resolved by the game from resource packs only; modules
  should inline what they need or ship a resource pack. (A later API version can extend the source to includes.)

### 2.4 `compiled(Identifier)` — the drawable handle

```java
CompiledRenderPipeline compiled = CidercoreApi.pipelines().compiled(MyPipelines.TERRAIN_ID);
if (compiled != null) {
    pass.setPipeline(compiled);
}
```

Compiled by the game's shader reload (`RenderSystem.getCompiledPipelineNullable`), `null` while it has not compiled
or after a failed compile. Look it up every frame; the handle is invalidated by the next reload.

### 2.5 Fog range extension

`CidercoreFog.setLodRange(start, end)` (backend helper used by LOD modules) stretches the render-distance fog in
`FogRenderer.setupFog`; the section camera uniform exposes the resulting `FogColor` and `FogRange` to module shaders.

### 2.6 `addReloadListener(Runnable)`

```java
CidercoreApi.pipelines().addReloadListener(renderer::onShaderReload);
```

* Run after **the `ShaderManager.reload` future completes**, whether the reload succeeded or failed. This is the retry
  hook: a module whose custom pipeline was missing/failed keeps its fallback active, and the next reload (resource
  reload or hot apply) gives the pipeline another chance — the listener clears the module's "unavailable" flag.
* The callback runs on the thread that completes the reload future (usually the render thread, treat it as
  unspecified): set flags / post to the client thread, do not run heavy work.
* A listener that throws is logged once and disabled; it never breaks the reload, other listeners, or the frame.
  Listeners live for the process lifetime; modules cannot remove them in v2 (register once at init).

---

## 3. `RenderTypeFactory` — controlled `RenderType.create`

`RenderType.create(String, RenderSetup)` is package-private in 26.3 and the public `RenderTypes` class only exposes
vanilla render types. The core calls it through the `RenderTypeInvoker` mixin (no reflection, no access widener).

```java
RenderSetup setup = RenderSetup.builder(TerrainPipelines.TERRAIN)
    .withTexture("Sampler0", TextureAtlas.LOCATION_BLOCKS)
    .createRenderSetup();

RenderType type = CidercoreApi.renderTypes().tryCreate("examplemod_terrain", setup);
if (type == null) {
    // keep the module's fallback path; the failure is already logged
}
```

| Method | On failure |
| --- | --- |
| `create(name, setup)` | logs the cause and throws `IllegalStateException` |
| `tryCreate(name, setup)` | logs the cause and returns `null` (fallback-friendly) |

* **Threads/timing:** render thread, or client initialisation before the first frame; lazy creation during the first
  frame that needs the type is also fine. Not from background workers.
* Creation is cheap object assembly; GPU work happens later in vanilla's `RenderType.prepare()`. The type holds the
  pipeline + texture locations, not textures, so it stays valid across resource reloads.
* `setup` carries the pipeline and texture bindings; the pipeline must be registered (§2) and compiled by the current
  reload, otherwise the first `prepare()` will fail to find it — keep the module's "pipeline compiled?" fallback.

---

## 4. `FrameStage` — level-frame hooks

Two hooks, injected as returns of vanilla methods in `LevelRenderer` (returns are of the form
`@Inject(method = "...", at = @At("RETURN"))`, so they compose with other mods' injections into the same class):

| Hook | Vanilla point | Context fields | Use for |
| --- | --- | --- | --- |
| `BEFORE_FRAME` | `LevelRenderer#submitFeatures(LevelRenderState, SubmitNodeCollector, boolean)` return — after all of vanilla's render states were turned into submitted draw nodes, **before** the frame graph executes | `levelRenderState`, `submitNodeCollector` | Create/upload GPU buffers (not allowed inside a render pass), submit custom geometry nodes so the normal passes draw them with the frame's depth buffer |
| `AFTER_OPAQUE` | `LevelRenderer#executeSolid(ChunkSectionsToRender, PreparedFrame, RenderPass)` return — inside the frame graph's main render pass, after opaque terrain/features, before translucents | `levelRenderState`, `renderPass` | Record own draws with the main `RenderPass` (its depth attachment is the world depth buffer) |

```java
CidercoreApi.frameStages().register(FrameStage.Hook.BEFORE_FRAME, 0, context -> {
    voxelRenderer.prepare(context.levelRenderState());
    voxelRenderer.submit(context.levelRenderState(), context.submitNodeCollector());
});

CidercoreApi.frameStages().register(FrameStage.Hook.AFTER_OPAQUE, 0,
    context -> voxelRenderer.draw(context.renderPass()));
```

* **Ordering:** ascending `priority`; equal priorities run in registration order (use it to order modules/fog vs
  geometry). Registering the same listener twice for a hook is a no-op. `unregister` is available for listeners whose
  validity ends (e.g. world change) — not needed for process-lifetime listeners.
* **Context:** `BEFORE_FRAME` always has a non-null `submitNodeCollector` and a null `renderPass`; `AFTER_OPAQUE` the
  other way around. `levelRenderState` is always the current frame's state — for `AFTER_OPAQUE` the core reads
  `LevelRenderer`'s own per-frame field (the same `LevelRenderState` object `submitFeatures` was given), not a static
  capture, so the two hooks of one frame always see the same state. `executeSolid` runs on the render thread within
  the same `LevelRenderer#render` call as `submitFeatures`.
* **Threads:** render thread only. Registration may happen on the client-init thread before the first frame.
* **Timing is part of the contract:** keep `BEFORE_FRAME` work at `submitFeatures` RETURN. Anything that reads
  `GameRenderer.mainRenderTarget()` for its viewport must do it there: that target is only the smaller render-scale
  target inside the world-draw window that starts after `submitFeatures` (the core's `GameRendererMixin` swaps it per
  frame). Moving `prepare` to a client tick or a pre-frame point silently reverts it to window resolution.
  `AFTER_OPAQUE` (`executeSolid` RETURN) works in both transparency modes (classic and improved OIT).
* **Failure:** a throwing listener is logged once and disabled; it cannot break the frame or the remaining listeners.
* **State discipline:** a hook runs inside vanilla's render flow — leave the `PoseStack`/scissor/viewport/RenderPass
  state as you found it (use `pushDebugGroup`/`popDebugGroup`, restore your own state). The `RenderPass` in
  `AFTER_OPAQUE` is open: do not end it, do not start another pass on the same encoder.
* Not covered yet (later API versions): main-pass hooks, fog/depth uniform slices, camera-relative matrices as
  first-class context, `RenderPass` descriptor inspection, timestamp queries.

---

## 5. Core implementation (mixins added by v2)

All in `dev.cidercore.mixin`, registered in `cidercore.mixins.json` (`client`):

| Mixin | Target | Purpose |
| --- | --- | --- |
| `RenderPipelinesMixin` (extended) | `RenderPipelines#register` HEAD, `#optionalPipelines` RETURN | Remembers vanilla pipelines (old behaviour: shadowed names compiled up front) **and** appends `CidercorePipelines` without duplicates |
| `ShaderManagerConfigsMixin` | `ShaderManager.Configs#getShader` HEAD | Answers registered shader ids/stages from module sources; other lookups untouched |
| `ShaderManagerReloadMixin` | `ShaderManager#reload` RETURN | Notifies reload listeners when the returned future completes (success or failure) |
| `RenderTypeInvoker` | `RenderType` (accessor mixin) | `@Invoker` for package-private `RenderType.create` |
| `LevelRendererFrameStageMixin` | `LevelRenderer#submitFeatures` RETURN, `#executeSolid` RETURN | Dispatches `BEFORE_FRAME` / `AFTER_OPAQUE` |

Coexistence:

* **Ciderlight's `LevelRendererMixin`** injects `@Redirect` into `LevelRenderer#submitEntities` (first-person own
  body). `submitEntities` is called from within `submitFeatures`, but it is a different target method than the two
  return hooks, so both mixins apply and neither can cancel the other.
* **Ciderlight's shader/pipeline path** (`FrameExtension`, `PipelineTransformer`, hot apply) is untouched: the shader
  module patches vanilla pipelines and never registers pipelines through the registrar. The registrar only adds
  *optional* pipelines, so its presence does not change which vanilla pipelines compile.
* **Do not double-provide:** if a module still has its own `RenderPipelines`/`ShaderManager`/`LevelRenderer` mixins
  from before v2, delete them in the same change that adds the registrar/FrameStage registrations. Mixins apply
  independently, so both paths would run (double upload, double draw).

---

## 6. Failure and fallback summary

| Situation | Core behaviour | Module responsibility |
| --- | --- | --- |
| GLSL asset missing from classpath | `ShaderSource` warns, returns null; the game's compiler reports the optional pipeline as failed (warning) | keep the fallback path; retry via `addReloadListener` |
| Custom pipeline fails to compile | optional => warning, reload continues, other pipelines fine | detect via render-type/pipeline availability and fall back |
| `RenderType.create` rejects name/setup | `tryCreate` logs and returns null / `create` logs and throws | treat null as "use fallback" |
| A frame-stage listener throws | logged once, listener disabled; frame continues | fix the listener; never rely on exceptions for control flow |
| A reload listener throws | logged once, listener disabled; reload continues | fix the listener |
| API version too old (module newer than core) | core keeps working | check `API_VERSION`/capabilities and disable the feature cleanly |
| Resource-pack reload | registered pipelines recompiled; reload listeners run (success or failure) | no action needed; re-resolve sprite/material caches if the module caches resources |

## 7. Tests

Headless unit tests live in `cidercore/src/test/java` (`:cidercore:test`, JUnit 5):

* `dev.cidercore.api.CidercoreApiTest` — `API_VERSION == 2`, capability bits, stable accessors;
* `dev.cidercore.api.ShaderSourceTest` — conventional/explicit classpath paths, per-stage dispatch, caching, misses
  return null, `ShaderSource.NONE`;
* `dev.cidercore.backend.CidercorePipelinesTest` — registration, idempotence by pipeline/location, per-stage source
  dispatch, reload listeners + broken-listener disable;
* `dev.cidercore.backend.CidercoreFrameStagesTest` — priority then registration order, context contents per hook,
  idempotent registration, unregister, broken-listener disable, context validation.

These do not load a game or a GPU; they use the Minecraft classes from the compile classpath only.

## 8. Design checklist (minimum surface a module needs)

| # | Requirement | v2 coverage |
| --- | --- | --- |
| A | module pipelines in the optional compile set, idempotent, optional, registered before first reload | `PipelineRegistrar#register` + `CidercorePipelines` + `RenderPipelinesMixin` append (§2) |
| B | GLSL from module classpath by shader id+stage, safe per-stage dispatch, thread-safe | `ShaderSource` + `ShaderManagerConfigsMixin` (§2.3); shared-id case documented there |
| C | custom `RenderType` without reflection, throw/null variants | `RenderTypeFactory#create/tryCreate` + `RenderTypeInvoker` (§3) |
| D | two frame hooks (`LevelRenderState`+`SubmitNodeCollector` / `LevelRenderState`+`RenderPass`), priority, exception isolation | `FrameStage` + `LevelRendererFrameStageMixin` (§4) |
| E | retry after a shader reload (success **and** failure, incl. hot apply) | `addReloadListener` + `ShaderManagerReloadMixin` (§2.4) |
| F | `API_VERSION=2` + capability bits + clean degradation | §1 |
| G | thread/timing contract: register before first reload; render-thread callbacks; thread-safe registries | documented per API above |

Out of scope for v2: the fog policy (`disableVanillaFog` zeroes the vanilla FOG UBO; the API does not touch fog),
render-scale sharpness (`-Dciderlight.quality` in Ciderlight), shadow/reflection capture of custom pipelines (needs a
host API), translucent ordering of custom geometry relative to the shader module's opaque snapshot, and the
`shaders on ⇒ classic transparency` constraint.

## 9. API v3 — section draw path

`CidercoreApi.sections()` returns a `SectionRenderer` (or `null` until the Metal device exists) with:

* `arena()` — pooled vertex + 32-bit index memory, sliced per section (`SectionArena`);
* `list()` — the per-frame `SectionDrawList` (`add(section, group, x, y, z, visibility)`);
* `draw(RenderPass)` — packs the 16-byte per-instance section records and 20-byte indirect commands and issues one
  `drawIndexedIndirect` per non-empty group.

`draw` does **not** set a pipeline: the caller sets its own pipeline first (vertex buffer slot 0 = section-local
geometry, slot 1 = `int x, y, z; float visibility`, step rate 1) exactly like the vanilla terrain pipeline. Full
contract, options and Phase 1 measurements: `section-draw-adr.md`.
