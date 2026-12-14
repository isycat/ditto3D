# ditto3D

Interactive 3D modeling, sculpting, UV, PBR texture painting, rigging, and interchange frontend powered by `dittomesh`, built as a standard `com.isycat` editor module (`EditorExtension`) with desktop and [browser](docs/web-port-architecture.md) launchers.

## Modules

- `:ditto3d-kernel` — Java 25 Panama FFM wrapper over `dittomesh` (`dittomesh.dll` / `libdittomesh.so` / `libdittomesh.dylib`).
- `:ditto3d-core` — Shared document model, scene state, camera, selection groups, undo actions, number formatting, and key declarations.
- `:ditto3d-viewport` — Zero-copy 48-byte vertex viewport renderer, studio PBR shading, infinite ground grid, View Cube, gizmos, and pointer-rate-invariant input layer.
- `:ditto3d-editor` — Standard `EditorExtension` module (`META-INF/services`), dockable panels, Fluent localization (`com.isycat.fluent`), preferences pages, and `Ditto3dBridge`.
- `:ditto3d-app` — Standalone desktop application powered by `EditorProgram`, `DesktopHost`, and `HostWindows` (`runEditor`).
- `:ditto3d-web` — Kotlin/Wasm entry point, browser file handling and static site assembly.
- `:dittomat-editor` and `:dittomat-worker` — Shared material editor and browser background evaluation.

## Commands

```powershell
# Run all unit tests, platform-code check, ktlint, and detekt
.\gradlew.bat check

# Launch standalone desktop app
.\gradlew.bat :ditto3d-app:run

# Serve the optimized browser app on http://localhost:8080
.\gradlew.bat :ditto3d-web:serve

# Headless smoke test
.\gradlew.bat :ditto3d-app:run --args="--smoke"

# Headless real-asset render capture
.\gradlew.bat :ditto3d-app:run --args="--open F:\zWitchy\3D\creatures\spirit_creatures\spiritdeer\spiritdeer.fbx --capture out.png"
```
