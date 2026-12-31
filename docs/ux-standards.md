# ditto3D UX standards

The interface and interaction rules for `ditto3D` and `.dittomat`. Every view, panel, bar, tool, handle and menu follows them. A place that breaks one is a bug, not an exception.

The look and behaviour of the parts themselves are set by the standard that all ditto apps share. Where this page and that standard differ, the standard wins. This page says how ditto3D uses it, and what is ditto3D's own.

---

## 1. Principles

1. **Everything can be found.** Every mode, brush, selection kind and edit can be reached from the bars, the right-click menu or quick search (`Ctrl+Space`).
2. **What can be pressed looks like it.** Readings never look like something to press or type in.
3. **Work happens on the model.** A drag follows the pointer 1:1 in screen and surface space. Handles, their numbers, measures and cut lines are drawn where they apply.
4. **The view is the feedback.** The program says something only when the picture doesn't show it, and then once, in the place that section 4 gives it.
5. **Modes don't erase context.** The scene hierarchy stays through `Edit`, `Sculpt`, `Paint`, `UV`, `Rig` and `Nodes`. `Tab` switches between Edit and Sculpt. A `.dittomat` material is a document of its own beside the scenes.
6. **Controls appear only where they apply.** What can't be done now is dimmed or says what it lacks. Every edit is one undo step, and a drag is one step however far it goes.

---

## 2. One of everything

- The parts come from compose-lib (`com.isycat.compose.ditto`), which the editor host brings with it. Don't pin its version here, except to get a fix before a host brings it, and take the pin out again with that host.
- ditto3D never draws its own button, field, menu, panel, list, message or view cube. A part that is missing is added to compose-lib, not copied into ditto3D.
- Special cases of ditto3D: Brush and Material fold inside Paint's Brush panel, and the view menu has the Background switch.

### Colors

The colors are compose-lib's `Tokens`. The renderer can't reach those on every platform, so `ViewportPalette` repeats the few that it draws with, and a test holds the two together.

| What | Color |
|---|---|
| Window and view | `#111118` |
| Accent, focus, and what is chosen on the model | `#BCB1F1` |
| Chosen row or button | `#4A3A6E` |
| Planes, lines and points that only help to build | `#DAAA3F` |
| X, Y and Z | `#E5534B`, `#57AB5A`, `#6B9CF6` |

- Blue is the Z axis and nothing else.
- Panels, bars, menus and popups stand on one ground at 90 %, without blur.
- A part that is turned off is dimmed. It doesn't change color.

### Text

- Sentence case, one word per idea (`terminology.md`). No standing sentences that explain what to do.
- A tooltip names the action and its key as it is bound now.
- Every number that measures something shows its unit. Lengths go through `sceneLength()`, which shows them in the unit in use.
- The brand mark is the same lavender shape everywhere: flat in the title bar and on tabs, with soft shading where it is large. It is never a CAD cube or a sphere.

---

## 3. Where things are

| Thing | Place |
|---|---|
| Modes, and the menus of the mode beside them | One floating row at the top (`WorkspaceTopBar.kt`). The menus are compose-lib's `FloatingMenus`. As room runs out all of them lose their names and keep icon and arrow, then the last ones go into More at the end; then a view cube in a corner at the top goes under the row; last, the modes become one button. The first menu always stands for itself. The modes stand in the same place in every mode, so they stay under the pointer |
| Scene hierarchy | Left |
| Panels of what is chosen, or of the mode | Right, 316 wide, or 240 in a window under 1100, until they are sized by hand |
| Action bar: icons only | Bottom center, only where there are tools to switch between |
| View cube | One dark cube with bright names on its faces, and the X, Y and Z axes running from its corner well past it, to their letters. Top right at first, beside panels that are there. A drag takes it to another corner, or to the middle of the top or bottom edge, and never turns the view. It is always clear of the panels, the bars, the status text and the eye (`MovableViewCube.kt`) |
| Symmetry | Top right, beside panels that are there, wherever the cube is, and under the cube while that is there |
| View menu (the eye) | Bottom right, or beside the panels that come down to it; under the cube, on one centre line, while that is there |
| What is chosen, with its counts | Bottom left, flat |
| Second view (UV, 2D texture, node graph) | Bottom right, in the main view. A press swaps the two (`TwoViewsArea`) |

- **One panel holds one thing**, and has its own heading and fold. Panels float 8 px apart.
- **A panel is permanent only if it is used over and over.** What is done or set once opens from a menu as a one-off panel, with the colored outline and an answer such as Apply, Done or Close. Only one is open at a time (`EditTool.kt`).
- In a panel, controls come before readings, and buttons that finish come last.
- Settings of how the view looks are in the view menu, never on a bar.
- **Choices of which one holds are a submenu of the view menu** (`choiceMenu`), whose row has the name of the set, never that of the choice. The menu stays open while they are tried; only the resets close it (`TryingViewEye.kt`).
- Order is changed by dragging the row. There is no Move up or Move down.
- Nothing shifts when the pointer passes, when something is chosen or when a list reaches its end.

---

## 4. What the program says

`Announcement.kt` puts each message in its place:

| Message | Where |
|---|---|
| The change during a drag, with sign and unit | Heads-up, at the top of the view, centered on the window like the modes above it. Only while dragging, and nothing under it |
| What was done, with its result | The line at the bottom left, for a moment |
| It worked and nothing shows it: one to three words | Status bubble over the action bar. It goes by itself |
| It could not be done, or there is something to know | Notice bar under the modes: one sentence, with one button if there is an obvious fix. It goes when work goes on |
| The number of the handle just used | Field beside the handle. Typing changes the edit that was just made |

---

## 5. Tools

- A tool with a fitting selection starts, or finishes, at once. Without one it waits and its panel asks.
- While it waits, a click on something that fits picks it, a click beside it does nothing, `Enter` says what is missing, and `Escape`, another tool or the same tool again cancels.
- `Enter` applies an open tool. `Escape` goes back one step at a time: the drag under way, the open tool, the selection, then vertices, edges or faces.
- **Construction geometry** is three tools, not a menu of fourteen: Plane, Line / ray and Point (`ConstructionTool.kt`), in `Add > Construction` and first in the right-click menus that they fit.
- **Holding a tool of the bar opens what it is set to** (`ToolMenus.kt`): select has its three kinds, Select through and the brush radius; Move has proportional edit; the magnet has what it snaps to and the grid step. No panel repeats them.
- **Measure** draws the picked features and the line between them on the model, with the length beside it (`Ditto3dMeasureTool.kt`).
- **On the model:** chosen vertices, edges and faces are lavender. A construction plane is a soft amber glow without an edge, with a line where it crosses a model. The plane of a cut looks the same in lavender. Bones are solid plates, and the chosen one is lavender (`WorkOnModel.kt`).
- **Images** are flat meshes that show the picture, added by dropping files on the view or with `Add > Add image…` (`SceneImages.kt`). They stand beside what is there and face the view. In Edit they are selected; in the other modes the work goes on with the mesh it was on. Images dropped on the start make a new scene, and images dropped with a model are its textures.
- **Modifiers** are a list whose items open in a one-off panel. The switch turns one on or off, dragging changes the order, and Apply bakes it into the mesh.

Keys are not listed here. They are declared in `Ditto3dKeys.kt` and `Ditto3dKeyHandler.kt`.

---

## 6. Navigation and speed

- **The pointer's rate changes nothing.** All pointer input of the view goes through `PointerSteps.kt` and `PerFrame.kt` (`PointerInputRuleTest`, `PointerRateWorkTest`). Strokes are spaced by distance, so a fast mouse neither paints more nor lags.
- **A press held still lists what overlaps:** all that lies under it and that a click could take (objects in Edit, the vertices, edges or faces of the mesh being edited, bones in Rig), what a click takes first. A row lights its thing through the mesh. The list is compose-lib's `HeldPress`, opened by `UnderPressList`. Brushes, handles and tools that take the clicks open none.
- **The camera moves as in dittoCAD:** the orbit point is fixed on press (selection, cursor or view), panning stays at the depth under the pointer (`panAtDepth`), and the wheel zooms toward the pointer (`zoomToward`). A SpaceMouse moves it on all six axes.
- **The grid** adapts in steps of 1, 2 and 5, is hidden by geometry in front of it, and shows more strongly around the objects.
- Lines on the mesh never flicker against its surface.
- Sculpt shades smoothly. Edit and Object keep hard edges hard.
- The UI thread never waits for the kernel, the GPU, baking or files.
