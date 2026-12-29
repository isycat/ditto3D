# ditto3D in the browser

## Build and run

Keep the matching `dittomesh` checkout next to `ditto3D` or set the Gradle property `dittomeshDir`. The browser build needs Rust with the `wasm32-unknown-unknown` target, the kernel's Zig toolchain, and the project's JDK. Use a WebGPU-capable browser on localhost or HTTPS.

```powershell
.\gradlew.bat :ditto3d-web:developmentSite
.\gradlew.bat :ditto3d-web:site
.\gradlew.bat :ditto3d-web:serve
```

The first two commands produce separate static directories under `ditto3d-web/build`. The development build skips Binaryen optimization. The serve task runs the optimized site at [localhost](http://localhost:8080/). The server must serve Wasm as `application/wasm` and ES modules as JavaScript. Gradle copies the Kotlin compiler output, worker resources, Skia runtime, import map dependencies and icon directly. No Node, npm, Yarn or bundler is involved.

## Shared application

Both launchers create `Ditto3dApplication` in the editor module. Its registry includes the scene and material extensions. Home, menus, keyboard shortcuts, document types, undo, inspectors, gestures and tools use that same session. Desktop can discover additional extensions by ID. Test the Home screen with no document open before testing either editor.

Compose receives input on its own canvas. The browser places a pointer-transparent WebGPU canvas underneath it and clears the viewport rectangle after the first frame arrives. The View Cube, handles and other controls stay in Compose. Skia uses WebGL 2 for the interface. When WebGPU is unavailable the viewport explains the missing capability.

Use `PointerSteps` and `PerFrame` for motion and wheel input. Camera projection, picking and the WebGPU grid all use positive normalized Y at the top. The desktop GL framebuffer inversion is specific to its presentation path. The browser draws with `ditto3D-renderer`, the same renderer and shaders as the native desktop app, in `:ditto3d-viewport-worker`. Change shaders in that repository.

## Kernel and files

Desktop uses the native library through FFM. The browser scene worker owns the Rust Wasm scene, including skeleton and material pointers. Only values and transferable render data leave the worker. The GPU worker presents the requested frames. Keep kernel operations, image evaluation and file I/O asynchronous.

Browser file dialogs use native file inputs. Explicit saves download blobs. The session's storage paths are internal. A project starts with the native D3D1 scene. For painted projects the editor appends editable DMPAINT1 stacks, a UTF-8 JSON index, its little-endian 32-bit byte length and the eight bytes `D3DPAINT`. The index maps stacks to mesh ordinals in kernel export order and preserves fill parameters and custom channel names. On import, resolve ordinals against the newly allocated mesh IDs. Older readers can load the underlying geometry but cannot retain the appended paint when saving again.

## Browser paint memory

New browser scenes start at 1024 pixels per tile. Desktop starts at 2048. The resolution picker and saved paint stack dimensions are independent of this default. At 2048, the composite and first paint layer each use eight RGBA float buffers, including scratch or alpha. Together they occupy 1 GiB before UV data, undo history, packed textures or browser rendering. At 1024 those buffers occupy 256 MiB. A structural undo snapshot can add another 128 MiB per paint layer at 1024. Large stacks and higher resolutions can still exhaust browser memory.

Use the worker's `layers` command for metadata when the textures are already available. A full `snapshotRgba` transfers four packed texture maps, 16 MiB at 1024 or 64 MiB at 2048. The d8 `paint-budget.mjs` check measures Wasm linear memory separately from these transferred buffers. The default browser check verifies the dimensions in the saved project and the painted UV preview after reopening.

## Verification

```powershell
.\gradlew.bat platformCode ktlintCheck detekt jvmTest wasmJsD8Test compileKotlinWasmJs
python ditto3d-web/src/check/browser.py --browser "C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe" http://localhost:8080/
python ditto3d-web/src/check/browser.py --sculpt-mask --browser "C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe" http://localhost:8080/
python ditto3d-web/src/check/browser.py --touch --browser "C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe" http://localhost:8080/
```

The Sculpt Mask check paints the startup sphere, compares the soft edge against unmasked clay, toggles the mask off and on with Ctrl+Alt+M, picks Grow and Shrink from the Mask brush's right-click menu, then uses X to erase. Run it against a freshly assembled site. The site task builds `dittomesh_wasm.wasm` from the sibling kernel checkout and copies it into `ditto3d-web/build/site`. The binary is a generated build output.

The touch check taps and drags with a finger, sets a second finger down beside it, and paints with a hovering pen at a light and a firm pressure.

The checks find controls by their English names in the accessibility tree that Compose keeps beside its canvas, so moving a control does not break them. Renaming one does: `Page.control` then says which name is missing. Give a new control a name instead of clicking a position.

The browser check requires Python with `websocket-client`. It launches a private headless Chromium profile and uses software WebGPU. The scripts under `ditto3d-core/src/wasmJsTest/scripts` exercise the worker APIs with V8 d8. Pass the built `dittomesh_wasm.wasm` path after `--` to each script.

Use the shared `browser_tree` launcher for every browser check. It allows one check at a time and stops the browser after 120 seconds. On Windows, it starts Chromium suspended, assigns it to a Job Object, and resumes it only after containment succeeds. The job limits the process tree to 24 processes and 2 GiB of committed memory. Closing the final job handle terminates the tree even if the Python runner exits unexpectedly. Normal cleanup checks the job for remaining processes. On POSIX, the launcher uses a private process group and a file lock. The Windows memory and process limits do not apply there.

Run `python ditto3d-web/src/check/test_browser_process.py` on Windows before using the launcher. These checks use short-lived Python helpers to exercise failure cleanup, overlapping launches, timeout and reuse.
