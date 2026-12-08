# ditto3D

Interactive 3D modeling, sculpting, UV, PBR texture painting, rigging, and interchange frontend powered by `dittomesh`, built as a standard `com.isycat` editor module (`EditorExtension`) with a standalone desktop app (`ditto3d-app`).

## Modules

- `:ditto3d-kernel` — Java 25 Panama FFM wrapper over `dittomesh` (`dittomesh.dll` / `libdittomesh.so` / `libdittomesh.dylib`).
- `:ditto3d-core` — Shared document model, scene state, camera, selection groups, undo actions, number formatting, and key declarations.
- `:ditto3d-viewport` — Zero-copy 48-byte vertex viewport renderer, studio PBR shading, infinite ground grid, View Cube, gizmos, and pointer-rate-invariant input layer.
- `:ditto3d-editor` — Standard `EditorExtension` module (`META-INF/services`), dockable panels, Fluent localization (`com.isycat.fluent`), preferences pages, and `Ditto3dBridge`.
- `:ditto3d-app` — Standalone desktop application powered by `EditorProgram`, `DesktopHost`, and `HostWindows` (`runEditor`).

## Commands

```powershell
# Run all unit tests, platform-code check, ktlint, and detekt
.\gradlew.bat check

# Launch standalone desktop app
.\gradlew.bat :ditto3d-app:run

# Headless smoke test
.\gradlew.bat :ditto3d-app:run --args="--smoke"

# Headless real-asset render capture
.\gradlew.bat :ditto3d-app:run --args="--open F:\zWitchy\3D\creatures\spirit_creatures\spiritdeer\spiritdeer.fbx --capture out.png"
```
