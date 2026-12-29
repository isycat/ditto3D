# Artist comparison

What an artist can do in ditto3D next to TextureCraft and MaterialCraft, measured the same way in each. Version 1 of the scenes, 2026-12-23.

## Rules

- Compare fixed versions: TextureCraft v0.7.4, MaterialCraft v0.5.0 and one named ditto3D commit.
- Give each result one of: better, tied, worse, failed, unavailable (the program has no such tool) or untested. An untested result is never a win, and a vendor's own figures are not results.
- Use real scenes on hardware whose owner agreed to the run. Never put a synthetic load on a developer's machine.
- Keep private assets local. Publish the numbers, versions, hardware and driver, not the files.
- Each loss becomes a task.

## Scenes that run on their own

`ArtistScenesTest` draws strokes through the brush code that the viewport calls and reads the paint back off the mesh. It needs no GPU or tablet and takes a few seconds. Run it before pushing a change to painting:

```powershell
.\gradlew.bat :ditto3d-editor:jvmTest --tests "*ArtistScenesTest*"
.\gradlew.bat :ditto3d-web:paintStrokeTest
```

The second lays the same kind of strokes in the browser's scene worker. The output of the first has a `SCENE` line for each result.

| Scene | ditto3D 325a06b | With the stroke changes |
| --- | --- | --- |
| Quick circle, a turn in 0.1 s | Failed: missed 18 of 49 places | All 49 painted |
| Fast pull across UV seams | Failed: gaps with no paint | Covered from end to end |
| Stroke drawn while the kernel is busy | Failed: missed 19 of 25 places | All 25 painted |
| Pull from light to firm pressure | Failed: 19 px half width at the light end, 22 px at the firm end | 6 px and 23 px |
| Tap with the eraser end | Failed: erased nothing | Erased |
| Pull over an edge onto a part behind | Failed: painted 11 of the sampled places | Painted 82, none of them in between |
| Lift after a smoothed pull to 650 px | Failed: stopped at 547 px | Reached 650 px |
| Clone from red to blue | Failed: stamped red throughout | Went from red to blue |
| Undo, cancel and paint again | No pixel differs | No pixel differs |
| Save and reopen | Same paint | Same paint |

## Scenes that need an artist

Do each in all three programs, on the same machine, with the same mesh and tablet.

1. Draw one line across UV seams on a dense model with groups, masks, mirrored UVs and several texture sets.
2. Change material parameters on two objects with different projections, then hide the upper fill.
3. Bake from high to low poly, adjust edge wear and inspect the thin parts.
4. Package the project, reopen it on a clean profile, change one exposed parameter and export.
5. Cancel a long operation, switch object, undo, and go on with the tablet.

Repeat the first with a high poly mesh, many layers, 2K, 4K and 8K textures, and UDIM tiles.

Record for each: time from pen to pixel (p50, p95 and p99), frame times, peak RAM and VRAM, times to save, reopen, bake and export, visible errors, clicks, time to finish, and what was lost after a crash or cancel. For the pen, also record the tablet, its driver and report rate, and what the artist says of light strokes, fast curves, lifts and steep surfaces.

## Results against the other programs

| | TextureCraft v0.7.4 | MaterialCraft v0.5.0 | ditto3D |
| --- | --- | --- | --- |
| Scenes 1 to 5 | Untested | Untested | Untested |
| Pen to pixel time | Untested | Untested | Untested |
| RAM, VRAM and frame times | Untested | Untested | Untested |
