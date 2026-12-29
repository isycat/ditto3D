# Working on ditto3D

`ditto3D` is the interactive 3D modeling, sculpting, UV, PBR texture painting, rigging/animation, and interchange frontend powered by the native `dittomesh` kernel.

The backlog is on dittoSPACE, project `ditto3d`. Look there for open work, and keep each task's state up to date.

## Architecture

- `:ditto3d-kernel` — Kotlin bindings over `dittomesh`: cinterop on native, Panama FFM on the JVM.
- `:ditto3d-core` — Common document model, selection, camera, tools, undo edits, formatting, and key declarations.
- `:ditto3d-viewport` — Zero-copy 3D viewport renderer, overlays, View Cube, gizmos, and pointer-rate-invariant input layer (`PointerSteps` / `PerFrame`).
- `:ditto3d-viewport-worker` — Browser worker that draws the viewport with `ditto3D-renderer` over WebGPU.
- `:ditto3d-editor` — Standard `EditorExtension` module (`com.isycat:editor-module-api` + `ServiceLoader`) that drops directly into `ditto3d-program`, `dittoCAD`, and `moonshine-editor`.
- `:ditto3d-program` — The desktop app: a thin native launcher for Windows, Linux and macOS using `EditorProgram` + `runEditor`, with the SpaceMouse reader, thumbnails, file associations and the committed icons.
- `:ditto3d-web` — The browser app (Kotlin/Wasm).
- There is no JVM app. The JVM targets exist only so `jvmTest` runs quickly, and draw with the kernel's `dittomesh-gpu`. The native desktop app and the browser draw with `ditto3D-renderer`. Don't build features in `jvmMain`.

### Native and mobile targets

- `:ditto3d-kernel` and `:ditto3d-core` build for iOS and Android (`androidNativeArm64`), and `:ditto3d-viewport` for iOS. There is no mobile app yet.
- Code that needs the editor host's toolkit (`toolkit.*`, `com.isycat.editormodule.*`) goes in `hostMain`, because the toolkit has no iOS or Android variants. Everything else goes in `commonMain`.
- The mobile kernel archives are only built with `-PdittomeshMobile=true`, after `rustup target add aarch64-linux-android` (or `aarch64-apple-ios aarch64-apple-ios-sim` on a Mac).

## Rules

- Every user-visible string lives in `.ftl` Fluent bundles (`com.isycat.fluent`); mnemonics use `&` inside `.ftl`.
- No developer or debugging UI in the app: no sample-data buttons, raw ids, test harnesses, or controls that nothing reads. If an agent or a test needs one, put it behind a launch flag that is off by default, such as `--show-fps`.
- One word per idea (`docs/terminology.md`): `Skeleton` (never `Armature`), `Cut` (never `Subtract`), no internal jargon.
- No workspace silos: clicking a mesh edits it, picking a brush sculpts or paints it, picking a bone poses it.
- The interface follows `docs/ux-standards.md`. Controls stand before readings in every panel, and parts come from compose-lib, never from a copy here.
- The UI thread never waits on kernel evaluation, GPU sync, baking, or file I/O.
- Pointer-rate invariance: every pointer move and wheel event goes through `PointerSteps` / `PerFrame` (`PointerInputRuleTest`, `PointerRateWorkTest`).
- Complexity first: no full-scene scans on input or overlay frames (`ScaleWorkCountTest`).
- Cross-platform from commit 1 (`./gradlew platformCode`).
- AI features are strictly opt-in and default OFF.
- ktlint + detekt with zero `@Suppress` and zero baselines.
- Keep commits in Conventional Commits style and verify `./gradlew test jvmTest` passes before pushing to `dev`.
