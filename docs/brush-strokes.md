# Brush strokes that stay editable

A paint layer, and the mask of any layer, keeps how it was painted: a list of **steps**, the lowest first. The kernel paints
them again whenever one changes, when the texture gets another size and when the mesh gets other UVs. The same steps on the
same mesh give the same pixels on every platform, in the program and in the browser.

| Step | `StepContent` | What can be changed |
|---|---|---|
| Strokes with a full description | `Strokes` | Brush, paint, opacity, blend, order |
| A stroke of the paint brush in ditto3D | `Painted` | Size, strength, hardness, color and values, opacity, order |
| Finished pixels | `Pixels`, read back as `Known` | Opacity, blend, order |
| What smudge, clone and fills left | `Known` with `isPatch` | Opacity, order |

One layer can hold all of them next to each other. So an import keeps the strokes whose brush can be repeated exactly, and only
the others become pixels (`Strokes` with `keep = false`).

## Where things are

- The types are in `com.isycat.ditto3d.core.strokes`. `LayerStepBytes` turns them into the bytes that the kernel takes, which
  `docs/layer-steps.md` in dittoMESH-kernel describes.
- `LayerEdit.Steps` changes the steps of a layer or mask. Its `change` gets the steps as they are when the edit has its turn,
  so edits that wait for each other don't undo one another. New pictures are loaded beforehand and handed over with the edit.
- `ScenePaintLayers.shownSteps` holds the steps of the chosen layer for the panel (`LayerStrokesPanel.kt`). They are read again
  once painting rests.

## What to know

- Views, lengths and places are in the coordinates of the mesh. An import that changes vertices has to change the strokes too.
- A stroke is cast on the model again each time. It stops at the first surface of the whole mesh, whatever its material, but
  other objects don't hide anything.
- Colors are in linear light. Heights go from 0 to 1, where a half leaves the surface as it is.
- An eraser takes away only from its own step.
- Chance is repeatable: the same seed gives the same stamps.
- Projects from before this keep their layers as finished pixels, and what is painted from then on is kept as strokes.
