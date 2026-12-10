# ditto3D UX Standards

The binding interface and interaction rules for `ditto3D` and `.dittomat`. Every view, panel, bar, tool, handle, and menu must satisfy these standards and remain visually and behaviourally consistent with `dittoCAD` (`D:\workspace\dittoCAD\docs\ux-standards.md`, `D:\workspace\dittoCAD\docs\interface-design.md`) and `moonshine` (`D:\workspace\moonshine-engine\docs\editor.md`). Any place that breaks a standard is a bug, not an exception.

---

## 1. Don Norman's Design Principles (Applied to 3D)

1. **Discoverability:** Every mode, brush, selection domain, and editing action is reachable through the icon-only floating ActionBar, right-click context menu, or `Ctrl+Space` command palette without hunting through nested dialogs.
2. **Affordances & Signifiers:** Interactive controls look interactive (hover tint, crisp icon, subtle underline or active lavender accent `#BCB1F1`). Read-only telemetry never looks like an interactive control and never steals Inspector real estate.
3. **Mapping:** Direct manipulation matches cursor motion 1:1 in screen and surface space (DPI-matched sliders, surface-depth camera pan, world-aligned 3D handles, screen-space Grab/Elastic sculpt brushes that continue smoothly past mesh silhouette bounds).
4. **Feedback:** Every interaction gives immediate, calm visual feedback without clutter — translucent lavender face highlights, bright gold selected vertices/edges, subtle white hover highlight, crisp brush ring on surface, and top-center `HeadsUp` + flash-fade `Pulse` for significant operations (`Voxel Remesh`, `Subdivide`, `Unwrap`, `Bake`).
5. **Conceptual Model:** No artificial mode walls that erase context. The Scene Hierarchy stays visible across `Model`, `UV`, `Nodes`, and `Rig`. Tools operate in `Model` (`Mesh Edit`, `Sculpt`, `Paint`; `Tab` toggles `Edit <-> Sculpt`). `.dittomat` materials are first-class documents edited seamlessly alongside scenes.
6. **Constraints & Error Prevention:** Controls appear only where they apply (zero Sculpt controls outside Sculpt mode; zero Material Library clutter in the Paint Layers Inspector). Invalid operations are disabled or explained clearly, and every destructive edit is one clean undo step.

---

## 2. Suite Consistency (`dittoCAD` & `moonshine`)

- **Exact `dittoCAD` Palette (`DittoColorScheme`):**
  - Window / Viewport / Active Tab: `#111118`
  - Panel: `#15151D`
  - Header / Raised Surface: `#1D1C28`
  - Hover: `#242330`
  - Accent / Focus: `#BCB1F1` (soft lavender — never mismatched blue)
  - Selection: `#322E63`
  - Text: `#ECEBF5`, Secondary `#C4C2D8`, Muted `#A9A7C1`
  - Hairline 1px Borders: `#363545` (zero thick borders or gaps)
- **Single Cohesive Brand Mark:** One flat-vector organic sculptural mark in `#BCB1F1` lavender across the title bar, document tabs, Start Page, splash screen (`OpeningCard`), and `.ico`/`.icns` — never a CAD cube, never a glossy gradient sphere.
- **Calm, Minimal Text — Icons First:**
  - The floating ActionBar (`46.dp`, `12.dp` radius, translucent `FloatingSurface` with `Icons.Grip`) uses **icons only** (`34.dp` buttons). Tooltips name the action and its live rebound shortcut (`"Extrude (E)"`) — never instructional prose.
  - Never stack two rows of boxed buttons under the title bar. One sleek `32.dp` flat header bar holds frameless mode tabs (with `2.dp` lavender bottom underline) + compact segmented switcher or flat icon buttons.
  - Never duplicate ActionBar controls as text buttons inside the Inspector, and never duplicate a brush/tool selector in two places.
  - Mesh stats (`verts · tris`) hover whisper-quiet in the bottom-left viewport corner — never as a chunky Inspector `Readouts` section.
- **Stable Layout:** Nothing shifts on hover, selection, or boundary state (layer reorder buttons stay mounted and disabled when at top/bottom; Inspector label column is wide enough that labels never truncate; zero top gap above the first Inspector section).

---

## 3. Navigation, Input & Performance

- **Pointer-Rate Invariance:** `PointerPace` is installed once on the AWT `EventQueue` at startup before any window opens. All viewport pointer input flows through `PointerSteps.kt` and `PerFrame.kt` (`PointerInputRuleTest` + `PointerRateWorkTest`). Sculpt and paint strokes coalesce in-flight work and respect spatial dab spacing so high-polling-rate mice never tick faster or lag.
- **Identical Camera Controls to `dittoCAD`:**
  - Orbit pivot locks on press (`OrbitAbout`: Selection / Cursor / Origin) and updates via `lookingAtMiddle` on drag end — zero floating ghost orbit pivot.
  - Pan locks to surface depth under pointer (`panAtDepth`).
  - Wheel zooms toward cursor (`zoomToward`).
  - Left-drag orbits in Object mode (and over void in Sculpt/Paint); left-drag box-selects in Vertex/Edge/Face Edit mode; middle/right-drag pans or orbits consistently.
  - Full 6-DOF SpaceMouse support (`HidMotion` + `SixAxisMotion` + `FlyEachFrame`).
  - Clicking void deselects; `ViewCube` (top-right) and `ViewMenu` (bottom-right) match `dittoCAD` identically.
- **Depth-Tested Grid & Crisp Overlays:** Ground grid matches `dittoCAD` (`1/2/5 × 10^n` adaptive rings) and depth-tests against geometry. Mesh rendering uses polygon offset + line clip-Z bias so wireframe and edit overlays never Z-fight or chop up. Sculpt mode uses smooth area-weighted clay normals; Edit/Object uses clean auto-smooth normals.

---

## 4. Feature Parity Contract (Blender Sculpt/Edit & Substance Painter/Designer)

- **Mesh Edit:** Vertex / Edge / Face selection (`1`/`2`/`3`, Shift+Click toggle, Left-drag 16-core box marquee, `Ctrl+A` All, `Ctrl+I` Invert, Grow/Shrink), translucent face + bright gold vertex/edge highlights, Extrude (`E`), Inset (`I`), Bevel (`Ctrl+B`), Shape-Preserving Subdivide (`Ctrl+Shift+S`), Smooth Subdivide, Dissolve (`Ctrl+X`), Delete (`Del`), Copy/Paste (`Ctrl+C`/`Ctrl+V`), Duplicate (`Ctrl+D`), 3D Move/Rotate/Scale handles + Inspector XYZ numeric fields + keyboard numeric entry (`G`/`R`/`S` + `X`/`Y`/`Z` + digits + `Enter`).
- **Sculpting:** Full Blender-class brush suite (Draw, Clay, Clay Strips, Draw Sharp, Inflate, Smooth, Grab, Elastic, Snake Hook, Crease, Flatten, Scrape, Fill, Pinch, Layer, Blob, Twist, Thumb, Nudge, Slide Relax, Simplify, Mask, Cloth, Pose), Dynamic Detail size + Flood Fill + Surface Fairing, Falloff curves, X/Y/Z Symmetry, Voxel Remesh with configurable voxel size, Mask Clear/Invert/Smooth/By Cavity, smooth clay shading, off-mesh Grab continuation.
- **PBR Texture Painting & `.dittomat` Material Editor:** Non-destructive Substance-grade layer stack (Fill, Paint, Generator, Adjustment, Smart Group), Blend Modes (`Normal`, `Multiply`, `Screen`, `Overlay`, `Add`, `SoftLight`, `Max`, `Min`), per-layer PBR channel toggles (`C/R/M/H/E`), Smart Masks (`Curvature`, `AmbientOcclusion`, `Noise`, `Gradient` + Balance/Contrast/Invert), Baked Mesh Maps, **user-defined Custom Channels** (e.g. `Coat`, `Subsurface`, soloable on the live shader ball), 3D Brush / Eraser / Polygon Fill painting, and seamless Smart Group export between `ditto3D` Paint and `.dittomat`.
