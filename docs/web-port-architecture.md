# ditto3D Web (WasmJS + WebGPU / WebGL2) Architecture & Zero-Conflict Handoff Guide

This document is the authoritative boundary contract so a dedicated web-port agent can implement **WebAssembly (`dittomesh-wasm`) + WebGPU/WebGL2 + Kotlin/Wasm (`:ditto3d-web`)** in parallel with desktop work on `dev` **with zero merge conflicts**.

Desktop and browser launch the same Compose application. The editor program, documents, workspaces, inspectors, commands, input handling and camera behavior belong in shared Kotlin. Platform entrypoints supply windowing, files, device input, kernel access and GPU presentation.

The desktop viewport target is **Vulkan**. The browser requests **WebGPU** and falls back to **WebGL2** when WebGPU initialization fails. The current desktop checkout still uses LWJGL OpenGL. The ownership table below identifies that existing code for coordination during its migration.

## 1. What Is Already Ready & Verified Today

### Rust Kernel (`D:\workspace\dittomesh`)
- `dittomesh-core` has **zero external crates** (pure `std` Rust + optional Zig SIMD).
- `crates/dittomesh-core/src/pool.rs` guards `parallel_for` with `#[cfg(target_arch = "wasm32")]` (falls back to single-threaded execution cleanly on Wasm32 without spawning threads).
- `crates/dittomesh-core/build.rs` already maps `wasm32` to `zig build-lib -target wasm32-freestanding` and skips desktop `zig-out/` prebuilts when targeting `wasm32`.
- All 49+ core unit tests pass (`cargo test -p dittomesh-core --lib`).

### Kotlin Multiplatform (`D:\workspace\ditto3D`)
- `:ditto3d-core` compiles cleanly for both `jvm` and `wasmJs` (`:ditto3d-core:compileKotlinWasmJs` is part of the standard build gate).
- `:ditto3d-viewport` and `:ditto3d-editor` both declare `wasmJs { d8() }` targets so `src/wasmJsMain/` source sets can be authored immediately without touching `build.gradle.kts`!
- Shared `commonMain` seams in [WebPlatformSeams.kt](../ditto3d-core/src/commonMain/kotlin/com/isycat/ditto3d/core/WebPlatformSeams.kt):
  - `BinaryBufferView` (+ `JvmBinaryBufferView` in `ditto3d-core/src/jvmMain`) — platform-neutral little-endian reader replacing direct FFM `MemorySegment` reads.
  - `ViewportSurfaceBridge` & `ViewportGpuBackend` & `ViewportFrameMetrics` — clean GPU viewport lifecycle and honest `FPS · win ms · GPU ms` telemetry contract.
  - `PlatformImageCodec` & `DecodedRgbaImage` — PNG / WebP / TGA / JPG / BMP decode/encode boundary.
  - `PlatformFileBridge` — import/export file picker seam.
  - `SceneBackendInfo` — kernel backend capability descriptor.

### GPU Shader & Geometry Compatibility Already Addressed
- **Vertex Selection Dots**: Screen-space `GL_TRIANGLES` circular billboard quads (`GpuOverlayBatch.kt`, `GpuOverlayRenderer.kt`, `GpuViewportShaders.kt`) instead of `GL_POINTS` / `gl_PointCoord` (directly portable to WebGL2 & WebGPU).
- **Octahedral Normals**: Canonical Moonshine Y-fold octahedral encoding unified across `dittomesh/zig/math.zig`, `dittomesh-core/src/viewport.rs`, and `GpuViewportShaders.kt`.
- **Smooth 2-Pass X-Ray & Alpha Opacity**: Standard depth pre-pass + `SRC_ALPHA / ONE_MINUS_SRC_ALPHA` translucent pass using `baseTex.a`.
- **Symmetry Plane Visualization**: Standard depth-tested translucent Fresnel + sheen quad (`SYM_PLANE_VERT` / `SYM_PLANE_FRAG`), zero desktop-only extensions.

## 2. Strict File-Ownership Map (Zero Merge Conflicts)

| Layer | Desktop (`dev` owns — DO NOT edit directly on web branch) | Web Agent Owns (new dirs/files — zero conflicts!) |
|---|---|---|
| Rust kernel Wasm | `dittomesh/crates/dittomesh-ffi/` | `dittomesh/crates/dittomesh-wasm/` (new crate exporting C-ABI / linear-memory entrypoints matching `dittomesh-ffi`) |
| Kotlin kernel bridge | `:ditto3d-kernel/src/main/` (FFM) | `:ditto3d-kernel-wasm/` or `wasmJsMain` Wasm linear-memory bridge implementing the `BinaryBufferView` + scene ops |
| GPU viewport backend | `:ditto3d-viewport/src/jvmMain/` (LWJGL OpenGL) | `:ditto3d-viewport/src/wasmJsMain/` (WebGPU / WebGL2 canvas implementing `ViewportGpuBackend` + `ViewportSurfaceBridge` + DOM `PointerSteps` actuals) |
| Editor platform adapters | `:ditto3d-editor/src/jvmMain/` | `:ditto3d-editor/src/wasmJsMain/` (`WebFileBridge`, `WebImageCodec` using `OffscreenCanvas` / WebP, `WasmSceneActor`) |
| Browser app entrypoint | `:ditto3d-app/` (Compose Desktop exe) | `:ditto3d-web/` (new Gradle module serving raw Kotlin/Wasm output + Maven imports — zero Node/npm/bundler) |

## 3. Recommended Web-Agent Execution Sequence

1. **Step 1 (`dittomesh/crates/dittomesh-wasm`)**: Create `crates/dittomesh-wasm` with `crate-type = ["cdylib"]`, add it to workspace `Cargo.toml` (only 1 line), compile `cargo build --target wasm32-unknown-unknown --release -p dittomesh-wasm`, and export linear-memory allocator (`dm_wasm_alloc`/`dm_wasm_free`) + scene/mesh/sculpt/paint/UV/rig entrypoints matching `dittomesh-ffi`.
2. **Step 2 (`:ditto3d-viewport/src/wasmJsMain`)**: Implement `WebGl2ViewportHost` (or `WebGpuViewportHost`) porting the exact GLSL shaders in `GpuViewportShaders.kt` (`#version 300 es` / WGSL) with `ViewportGpuBackend` + `ViewportSurfaceBridge` + DOM pointer coalescing matching `PerFrame.kt`.
3. **Step 3 (`:ditto3d-editor/src/wasmJsMain`)**: Implement `WasmBinaryBufferView` (`DataView` over `WebAssembly.Memory.buffer`), `WebPlatformImageCodec` (`createImageBitmap` + `OffscreenCanvas.convertToBlob("image/webp")`), and `WebPlatformFileBridge` (`<input type="file">` + `Blob` download).
4. **Step 4 (`:ditto3d-web`)**: Add `:ditto3d-web` hosting the workspace in the browser and verify with V8 (`d8`) headless tests (no Node/npm/Yarn/bundler).

## 4. Build Rules to Keep in Mind
- No Node, npm, Yarn, or JS bundlers (V8 `d8` runs Wasm tests directly; Kotlin/Wasm output is served directly).
- Zero `@Suppress`, zero Detekt baselines, `ktlintFormat` + `lint` + `:platformCode` must stay green.
- Never block the UI thread on kernel operations (`WasmSceneActor` dispatches heavy ops cleanly off the frame budget or via Web Worker when SharedArrayBuffer/COOP+COEP is enabled).
