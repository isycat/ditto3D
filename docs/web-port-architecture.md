# ditto3D Web (WasmJS) Architecture & Conflict-Free Port Guide

This document defines the exact module boundaries and seams prepared for bringing **ditto3D** to the browser (`wasmJs`) in parallel with ongoing desktop work without merge conflicts.

## 1. Current Multiplatform Readiness

### Already 100% `commonMain` (`:ditto3d-core`, verified by `:ditto3d-core:compileKotlinWasmJs`)
All domain state, math, camera, hierarchy, construction geometry, measurement, brush/project settings, and accessibility models compile cleanly to both `jvm` and `wasmJs`:
- `SceneTypes.kt` (`SceneObjectInfo`, `SceneObjectKind`, `PaintBrushState`, `FillLayerConfig`, `ViewportPreferencesState`, `TopMenuPlacement`)
- `SceneDocumentState.kt` (immutable scene graph state)
- `SceneHierarchyTree.kt` (collapsible directory groups, cycle-safe reparenting, ancestor visibility, multi-mesh `skeletonBoundMeshIds`)
- `ConstructionGeometry.kt` (`ConstructionData.Plane/Line/Point`, `ConstructionMath` plane/line fitting & intersections)
- `MeasureModel.kt` (`MeasuredFeature`, `MeasurementResult`, `FeatureMeasureMath` noise-free exact/min/max/angle math)
- `ProjectSettings.kt` (built-in + custom PBR channel specs, `BrushPreset`, `AccessibilityPreferencesState`, `BrushGesturePreferences`, `PenTabletPreferences`)
- `OrbitCamera.kt`, `CameraMath.kt`, `Vec3.kt`, `BoundingBox.kt`, `NumberFormatter.kt`
- `WebPlatformSeams.kt` (`ViewportSurfaceBridge`, `PlatformFileBridge`, `SceneBackendInfo`)

### GPU Shader & Geometry Compatibility Already Addressed
- **Vertex Selection Dots**: Rendered via screen-space `GL_TRIANGLES` circular billboard quads (`GpuOverlayBatch.kt`, `GpuOverlayRenderer.kt`, `GpuViewportShaders.kt`) rather than `GL_POINTS` / `gl_PointCoord`, which is natively compatible with WebGL2, WebGPU, Vulkan, and Metal.
- **Octahedral Normals**: Canonical Moonshine **Y-fold octahedral** encoding is unified across `dittomesh/zig/math.zig`, `dittomesh-core/src/viewport.rs`, `GpuViewportShaders.kt`, and `GpuOverlayBatch.kt`.
- **Smooth 2-Pass X-Ray & Alpha Opacity**: Standard depth pre-pass + `SRC_ALPHA / ONE_MINUS_SRC_ALPHA` translucent pass using `baseTex.a`, portable directly to WebGL2/WebGPU.

## 2. Parallel Branch Ownership Map (Zero Merge Conflicts)

To avoid conflicts while desktop UX work continues on `dev`, a web-port branch should keep its changes isolated to these new source sets and modules:

| Area | Desktop (`dev` owns) | Web Port Branch (creates / owns) |
|---|---|---|
| Kernel native library | `dittomesh/crates/dittomesh-ffi` (FFM C ABI) | `dittomesh/crates/dittomesh-wasm` (`wasm32-unknown-unknown` exports matching `dittomesh-ffi` surface) |
| Kernel Kotlin wrapper | `:ditto3d-kernel` (`src/main/kotlin` FFM) | Extract `:ditto3d-kernel-api` (`commonMain` interfaces) or add `wasmJsMain` target backed by Wasm linear memory |
| Viewport rendering | `:ditto3d-viewport/src/jvmMain` (LWJGL OpenGL + `DirectGlViewport`) | `:ditto3d-viewport/src/wasmJsMain` (WebGL2/WebGPU canvas implementing `ViewportSurfaceBridge` using the same GLSL/WGSL math) |
| Viewport Compose UI | `:ditto3d-viewport/src/jvmMain` Compose widgets (zero AWT/LWJGL imports) | Move pure Compose widgets (`ViewportViewMenu`, `ActionBarPopupMenu`, `DittoSettingsControls`, `HintedScrollColumn`, `Ditto3dTheme`) into `:ditto3d-viewport/src/commonMain` in one dedicated mechanical PR |
| Editor UI | `:ditto3d-editor/src/jvmMain` | Keep platform file dialogs (`java.nio.file.Path`, `FileDialog`) behind `PlatformFileBridge`; move pure Compose panels to `commonMain` |
| Web entry point | `:ditto3d-app` (Compose Desktop `main`) | New `:ditto3d-web` module (Kotlin/Wasm browser app, zero Node/npm/bundler — served directly as Kotlin compiler output + Maven imports) |

## 3. Exact `jvmMain`-Only Touchpoints to Bridge

Only four narrow seams in `:ditto3d-editor` and `:ditto3d-viewport` touch JVM APIs:
1. **Off-heap `MemorySegment` / `ValueLayout` reads** (`Ditto3dActionHelpers.kt`, `Ditto3dConstructionOps.kt`, `Ditto3dMeasureTool.kt`, `Ditto3dInteractionController.kt`): wrap buffer reads behind a small `VertexBufferView` (`getFloat(offset)`, `getInt(offset)`, `getLong(offset)`, `getByte(offset)`) with a JVM `MemorySegment` impl and a WasmJS `Int8Array/Float32Array` impl.
2. **File I/O & native file pickers** (`Ditto3dDocument.kt`, `Ditto3dSubstanceParity.kt`): implement `PlatformFileBridge` via `<input type="file">` / Blob download on WasmJS.
3. **OpenGL context & offscreen thread** (`GpuViewportThread.kt`, `DirectGlViewport.kt`, `GpuViewportRenderer.kt`): implement `ViewportSurfaceBridge` on WasmJS via an HTML `<canvas>` WebGL2/WebGPU context driven by `requestAnimationFrame`.
4. **Input modifiers / AWT mouse pointer** (`PointerSteps.kt` / `ViewportInputModifier.kt`): already isolated inside `:ditto3d-viewport` input layer and enforced by `PointerInputRuleTest` — add a `wasmJsMain` actual for DOM pointer events.

## 4. Recommended Sequence for the Web Agent

1. **PR 1 (Rust)**: Add `crates/dittomesh-wasm` in `dittomesh` compiling `dittomesh-core` to `wasm32-unknown-unknown` (note: guard `rayon` behind `#[cfg(not(target_arch = "wasm32"))]` in `material_layers.rs` and `paint_tile_engine.rs` where `parallel_for` is already centralized!).
2. **PR 2 (Buffer Seam)**: Introduce `VertexBufferView` + `SceneBackend` in `:ditto3d-core` (`commonMain`), leaving desktop behavior untouched.
3. **PR 3 (WebGL2 Viewport)**: Add `wasmJs()` target to `:ditto3d-viewport` with WebGL2 renderer sharing the exact shaders from `GpuViewportShaders.kt` (`#version 300 es`).
4. **PR 4 (`:ditto3d-web`)**: Add `:ditto3d-web` module hosting `Ditto3dWorkspace` in the browser with V8 (`d8`) headless smoke tests.
