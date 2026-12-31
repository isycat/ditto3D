<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/readme/title-dark.svg"><img alt="ditto3D, alpha" src="docs/readme/title-light.svg" width="838"></picture></p>

<h3 align="center">Sculpt, paint, then sculpt some more.<br>One app, all the way through to rigging.</h3>

<p align="center">
  <a href="https://github.com/isycat/ditto3D/releases/latest"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/readme/button-download-dark.svg"><img alt="Download" src="docs/readme/button-download-light.svg"></picture></a>
</p>

<p align="center"><a href="https://ditto.tools/">learn more about ditto.</a></p>

<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/readme/app-dark.webp"><img alt="Painting a fox in ditto3D, with its layers beside it" src="docs/readme/app-light.webp" width="838"></picture></p>

One brush stroke paints base color, roughness and metalness together, plus any channel you add yourself. Sculpting, UVs and rigging work on that same mesh, so you can go back and change the shape after you paint. Drop an image on a scene and it becomes a flat mesh to work with. It runs natively on Windows, macOS and Linux, and in the browser with WebGPU, where two fingers move and zoom the view. The geometry comes from [dittoMESH](https://github.com/isycat/dittoMESH-kernel), our own mesh kernel.

[How it runs in the browser](docs/web-port-architecture.md) · [Material exchange](docs/material-exchange.md) · [AGPL-3.0](LICENSE)

## Modules

- `:ditto3d-kernel` — Kotlin wrapper over `dittomesh`: linked into the native apps, and through Java 25 Panama FFM for the JVM tests.
- `:ditto3d-core` — Shared document model, scene state, camera, selection groups, undo actions, number formatting, and key declarations.
- `:ditto3d-viewport` — Zero-copy 48-byte vertex viewport renderer, studio PBR shading, infinite ground grid, View Cube, gizmos, and pointer-rate-invariant input layer.
- `:ditto3d-editor` — Standard `EditorExtension` module (`META-INF/services`), dockable panels, Fluent localization (`com.isycat.fluent`), preferences pages, and `Ditto3dBridge`.
- `:ditto3d-program` — The desktop app, a native program for Windows, Linux and macOS (`EditorProgram` + `runEditor`).
- `:ditto3d-web` — Kotlin/Wasm entry point, browser file handling and static site assembly.
- `:ditto3d-viewport-worker` — Browser worker that draws the viewport with `ditto3D-renderer`.
- `:dittomat-editor` and `:dittomat-worker` — Shared material editor and browser background evaluation.

## Building

You need a JDK (21 or newer), Rust through `rustup`, Zig 0.16 and the kernel's source beside this folder:

```sh
git clone https://github.com/isycat/dittoMESH-kernel ../dittoMESH-kernel   # its dev branch goes with ours
export ZIG=/path/to/zig                                                    # only if zig isn't on the PATH
```

- The kernel pins its own Rust toolchain, so run `rustup target add` inside `../dittoMESH-kernel`, and in `substance` too. Windows needs `x86_64-pc-windows-gnu`, the browser app `wasm32-unknown-unknown`.
- The final link of the desktop app needs about 9 GB of free memory.
- The tests draw with Vulkan or Metal. Linux without a graphics card needs `mesa-vulkan-drivers`.

## Commands

```powershell
# Run all unit tests, platform-code check, ktlint, and detekt
.\gradlew.bat check

# Build and launch the desktop app
.\gradlew.bat :ditto3d-program:run

# Build the desktop app and copy it to ..\ditto3D-dist (or -PdeployDir=<folder>)
.\gradlew.bat :ditto3d-program:deployExe

# Serve the optimized browser app on http://localhost:8080
.\gradlew.bat :ditto3d-web:serve

# Show the frame rate and GPU readout (performance work only)
.\gradlew.bat :ditto3d-program:run -PrunArgs="--show-fps"

# Start-up timings, then quit after 5 seconds
.\gradlew.bat :ditto3d-program:run -PrunArgs="--timed --quit-after 5"

# Render a scene or material to a PNG without a window (64 to 512 pixels)
..\ditto3D-dist\ditto3D.exe --thumbnail scene.ditto3d out.png 512
```

### Windows from Linux

`-PwindowsFromLinux=true` lets a Linux machine build the whole Windows program, the mesh kernel and the `.sbsar` reader included. The files are in `ditto3d-program/build/bin/mingwX64/releaseExecutable`.

```sh
apt-get install gcc-mingw-w64-x86-64 g++-mingw-w64-x86-64
rustup target add x86_64-pc-windows-gnu   # in ../dittoMESH-kernel and in substance: the kernel pins its own toolchain
./gradlew :ditto3d-program:linkReleaseExecutableMingwX64 -PwindowsFromLinux=true
```

### Build times

A new checkout takes the compiled kernel and the `.sbsar` reader from Gradle's build cache if their sources haven't changed, so keep `~/.gradle` and `~/.konan`. An existing checkout also keeps its compiled Kotlin modules. The final link runs every time and takes the longest, because the whole program is optimized as one piece.

### Releases

A release is a tag `release-<version>`, such as `release-1.2.0`, on a commit of `main`:

```sh
git tag release-1.2.0 origin/main && git push origin release-1.2.0
```

`.github/workflows/release.yml` tests that commit, builds and starts the packed program for each system, signs the three files and puts them on the GitHub release: `ditto3D.exe`, `ditto3D-macos-arm64.zip` and `ditto3D` for Linux. If one of the three fails, there is no release. The browser app that the push to `main` built for the preview goes live once the tests pass, and is built again only if that build is gone. Everything is built with the newest commit of the kernel's `main`, so update that first.

Every push to `main` also publishes the browser app to a preview site of its own (`.github/workflows/preview.yml`), so it can be tried before a release.

`:ditto3d-program:packWindows`, `packLinux` and `packMacos` make the same files in `ditto3d-program/build/release`. For Windows and Linux that is one file, which unpacks itself into `.ditto3d/apps` in the home folder when it first runs.

A released ditto3D looks for a newer release when it starts and asks whether to install it, now or for the next start. Without a newer release, or a connection, it says nothing. A build without `-PreleaseVersion`, and one that runs from a folder of files as `deployExe` makes it, never updates itself.

- `signRelease` signs the files and writes `update.json`. ditto3D installs nothing without that signature.
- On Linux the file has to keep the name `ditto3D`, or it can't replace itself.

### Without a window

`--convert` opens a file and writes it as another one. A model becomes a project with the textures that lie beside it, and a project becomes a GLB, FBX, STL, USDA or 3MF. `--render` draws a file with its paint as a PNG of up to 4096 pixels.

```powershell
ditto3D.exe --convert model.fbx model.ditto3d
ditto3D.exe --convert model.ditto3d model.glb
ditto3D.exe --convert scene.ditto3d chair.glb --object Chair
ditto3D.exe --convert model.ditto3d model.glb --textures png
ditto3D.exe --render model.ditto3d image.png 1920x1080 --view front
```

- Only a project holds several objects. For the other formats, `--object` chooses one by its name. The settings are those that the Export dialog starts with. A GLB is one file with every texture and channel in it.
- `--textures` is `webp` (the default), `png` or `jpg`, for a GLB. JPG loses quality, so only opaque colors become JPG and everything else stays PNG.
- `--view` is `iso` (the default), `front`, `back`, `left`, `right`, `top` or `bottom`. Hidden objects are not drawn.
- `--render` needs a graphics device with Vulkan or Metal, `--convert` does not. Neither needs a display.
- An existing output file is replaced. The exit code is 0 when it worked, 1 when it failed and 2 for a wrong command, and the reason goes to the error stream.
- PowerShell and a `cmd` prompt don’t wait for a Windows program that has windows, batch files do. Use `Start-Process -Wait`, or `start /wait` in `cmd`.

### Reports of crashes and freezes

Everything stays on the computer, in `.ditto3d` in the home folder. Nothing is sent.

- `ditto3d/logs` has a log for each of the last 20 runs. It says which build ran, which graphics card it drew with, what failed, what asked the window to close and that ditto3D quit normally. A log without that last line belongs to a run that was ended some other way.
- `crashes/ditto3d` has a folder for each crash, freeze of 10 seconds and failure of the graphics card. `report.txt` says what happened, which build it was and what the person did last, and has the stack of the thread that crashed. `threads.txt` has the other stacks.
- Some ends can't be caught, such as a killed process. Then the next start writes the report. It adds the end of that run's log and, on Windows, what the event log says about it.

`--fail <kind>` makes ditto3D fail 3 seconds after its start, to check that this works. The kinds are in `FailOnPurpose.kt`.
