# Working on ditto3D

`ditto3D` is the interactive 3D modeling, sculpting, UV, PBR texture painting, rigging/animation, and interchange frontend powered by the native `dittomesh` kernel.

## Architecture

- `:ditto3d-kernel` — Panama FFM bindings and native library resolution over `dittomesh`.
- `:ditto3d-core` — Common document model, selection, camera, tools, undo edits, formatting, and key declarations.
- `:ditto3d-viewport` — Zero-copy 3D viewport renderer, overlays, View Cube, gizmos, and pointer-rate-invariant input layer (`PointerSteps` / `PerFrame`).
- `:ditto3d-editor` — Standard `EditorExtension` module (`com.isycat:editor-module-api` + `ServiceLoader`) that drops directly into `ditto3d-app`, `dittoCAD`, and `moonshine-editor`.
- `:ditto3d-app` — Thin standalone desktop launcher using `EditorProgram` + `runEditor` (`editor-module-host` + `editor-module-frame`).

## Rules

- Every user-visible string lives in `.ftl` Fluent bundles (`com.isycat.fluent`); mnemonics use `&` inside `.ftl`.
- One word per idea (`docs/terminology.md`): `Skeleton` (never `Armature`), `Cut` (never `Subtract`), no internal jargon.
- No workspace silos: clicking a mesh edits it, picking a brush sculpts or paints it, picking a bone poses it.
- Controls strictly before read-only readouts in every Inspector (`InspectorOrderTest`).
- The UI thread never waits on kernel evaluation, GPU sync, baking, or file I/O.
- Pointer-rate invariance: every pointer move and wheel event goes through `PointerSteps` / `PerFrame` (`PointerInputRuleTest`, `PointerRateWorkTest`).
- Complexity first: no full-scene scans on input or overlay frames (`ScaleWorkCountTest`).
- Cross-platform from commit 1 (`./gradlew platformCode`).
- AI features are strictly opt-in and default OFF.
- ktlint + detekt with zero `@Suppress` and zero baselines.
- GitHub Actions is for publishing only — never dispatch, re-run, or wait on Actions runs for development work; build and test locally or in a cloud container. Keep Windows/macOS jobs gated on `vars.ACTIONS_MINUTES == 'true'` (or commented out in matrices) while Actions minutes are unavailable.
