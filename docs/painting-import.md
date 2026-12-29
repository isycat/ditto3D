# Painting import

How projects of other painting programs become ditto3D paint layers (tracked as MESH-HARD-14).

A reader turns a project file into an `ImportedPainting`. ditto3D then turns that into a mesh with paint layers. The two
halves only share the types in `ditto3d-core`, package `com.isycat.ditto3d.core.painting`, which follow from what ditto3D's
layers can hold and contain nothing about a file format.

## State

- `PaintingImport.kt` in the editor adds the model, and `PaintingLayers.kt` its layers. Files open and import like any other model.
- `PaintingReaders.all` lists the readers. Everything else in the app follows it.
- The `.spp` reader (`exchange/spp`) is tested here only with files that the tests build. On real projects, round
  and stamped strokes come close to the original. Strokes with other tips weren't compared since those were measured.

## Clean room

- A reader is written only from a format description that somebody else wrote from sample files. Its author never opens
  sample files, other readers of the format, or the program that writes it.
- Sample files never go into git. Tests build their own files from the description.
- Pictures, brushes and materials of the other program stay part of the imported layers. They are never saved as files of
  their own or added to a library. What a project only names is replaced and listed in `notes`.

## What a reader fills in

| Part | Meaning |
| --- | --- |
| `model` | The model as a file that ditto3D opens. If the project holds bare vertices and UVs, the reader writes an OBJ from them. |
| `sets` | One for each material slot, found by the name of the slot. Further looks of the same material have a `look`. |
| `merged` | The finished channels. These are exact, for comparison with the layers. |
| `layers` | The separate layers, from the bottom up. |
| `unpainted` | The metallic, roughness and custom channels where no layer paints, for a named fill below all layers. |
| `heightReach` | How far a height of 1 stands out, as a part of the width of the UV tile. The strength of the bumps follows from it. |
| `layersShowLess` | Whether the layers leave much bare that `merged` shows painted. Then the finished channels show on top, instead of being hidden. |
| `notes` | What was left out, missing or replaced. |

- **Pictures** start with the top row (v = 1). They are loaded when needed, so a reader hands out a `PaintingPicture` that
  reads from the source, and not all pixels at once.
- **Hidden layers** show in the panel at once, but get their pictures, strokes and masks only after the project has opened, one after
  the other in the background. `HiddenPaint` does that. An edit of their set or its mesh, a copy and saving wait until they are done,
  and those layers go first. The painting is closed after the last one, so a reader must be able to load pictures until then. A layer
  whose paint can't be loaded is left out, with a notice.
- **Color**: base color is sRGB in pictures and linear in the settings of a fill. Everything else is linear. Normals have green up.
  The reader converts what is different.
- **Fills**: tiling and rotation go around the middle of the UV tile, and the offset is added after them. A fill whose
  pictures lie on the UVs once becomes finished pixels, which keep more than 8 bits.
- **UV tiles**: the pictures of a set cover the tile from 0 to 1.
- **Channels**: a layer lists every channel that it changes. A group without any has them all.
- **Normals and height** stand apart, because ditto3D adds the bumps of the height itself. If a project only has them merged
  into one, leave the merged height out.
- **Strokes** come as `Steps`, in the coordinates of the model file, and the kernel paints them. Where another program's brush
  can't be repeated exactly, the step is marked to become pixels, and the content has `redrawn = true`. Steps below something that
  ditto3D has no step for, such as a filter, are painted by the reader and come as finished pixels.
- **Coverage** says how much of each texel is painted. Channels that are painted in different places have one each.
- **Damaged files** fail with `InvalidPainting`. Something unknown inside a good file becomes a note instead.

If the description of a format needs something that has no place here, extend the structure.

## What the artist gets

- ditto3D blends base color in linear light. Layers of a program that blends in sRGB (`colorMixing`) can look different.
- If layers can look different, are redrawn, or a note says that something was left out or replaced, the merged result
  comes along as a hidden layer on top. A notice says so. The layers themselves always show, so that they stay editable.
- Otherwise the merged result is left out. It only shows if the project has no layers.
- Strokes stay strokes in layers and masks, and can be changed. Normals that are not painted together with the height, and occlusion
  that is not painted together with the base color, get a layer of their own above it.
- Pictures in paint layers and masks keep all of their depth. Only a fill that repeats its pictures has 8 bits for each value.
- Texture sets are square and have 256 to 4096 texels a side. Larger ones become smaller, and the merged result comes along too.
- A model with a single material shows the texture set of that material. Its other sets become looks with their own names.
- On a model with several materials, paint of one that it doesn't have is left out, and the notice names it.

## The `.spp` reader

It reads the container (`exchange/hdf5`), the layers, the finished channels, the pictures of the artist (`exchange/jpeg2000`)
and the model, and paints the strokes on the model again.

| Part | Result |
| --- | --- |
| Finished channels | The pixels of the last save. Unpainted places look as in the other program. |
| Layers of one color for each channel | Exact fills. |
| Groups, names, visibility, opacity | As in the project. |
| Blend modes | Those that ditto3D has. Others become normal, with a note. Those that ditto3D works out differently get a note too. |
| Steps inside of a layer or mask | Mixed with the formulas of the other program. |
| Pictures in fills | Placed through the UVs, or from outside: planar, triplanar, spherical and cylindrical. Others become UV, with a note. |
| Instances | A copy of the layer, with a mask and an opacity of their own. |
| Painted layers and masks | Handed over as strokes. Below a filter or levels they are painted again at up to 4096 by 4096. Both symmetry halves, erasers, flow, opacity, pressure, jitter, a lazy brush and strokes in the 2D view count. |
| Jitter | As far and as often as in the other program, but not the same for each stamp. Its random numbers aren't known. |
| Pictures stamped with a brush | Drawn upright as the artist saw them, with their transparency. |
| Levels | Applied, on colors in linear light and for red, green and blue apart. On layers with a note, as that was only seen with anchors. |
| Strokes shorter than half a step, with a brush that follows its path | Left out, as Painter paints nothing for them either. |
| Clone strokes | Painted again, with what was there before the stroke. Everything up to them becomes pixels. How far the copy is from its original was only measured for strokes in the 2D view. |
| Smudge strokes | Painted again, as measured on a flat surface seen straight on. On others, the paint is assumed to move as far as the brush does in the view. |
| Faces and parts that are filled in masks | Every triangle that the rectangle touches, also those that were hidden. |
| Pictures taken from anchor points | Painted from the steps below the anchor, with a note. They cover as much as is painted there. |
| The filters contrast and luminosity, HSL, blur, directional blur and sharpen | Applied. More saturation than usual gets a note. |
| Round tips, picture tips and plain squares | Drawn. |
| Dirt and scratch tips | ditto3D's own, with the same size and density but other specks and lines (`stockTip`). |
| Texture sets without a material of their own | Painted on the only material of the model. |
| Picture tips, bark and wood materials in strokes and fills, and a concrete pattern in masks that the project only names | ditto3D's own ones (`SppStock`), with a note for the materials and the pattern. Where the finished channels tell the color or roughness of a material or the strength of the pattern, those count. |
| Other tips | A round one, with a note. |
| Procedural materials and pictures that the project only names | A plain fill, with a note. `SppEstimate` mixes all layers at a small size and picks the values that bring them nearest to the finished channels. Where they fill a mask, such as grunge, `SppPatterns` also works out how strong they are at each place, with up to 2048 pixels. Without finished channels, a mask leaves them out. |
| Other filters, generators in masks, the polygon fill tool on colors, 3D strokes, stencils, geometry masks, UV tiles, material layering | Left out, with a note. |

Strokes that become pixels are painted by the kernel (`SppKernel`). In the browser, for clone strokes, and for smudge strokes in
rough estimates, `SppStamper` paints them. `SppKernelTest` checks that both do the same, so change a brush rule in both.

The numbers of brushes, filters and blend modes were measured, and `SppBrushTest` holds them. What is still an estimate:
at which size a tip counts as shrunk (`SppTexel`), how far flat stamps reach in depth (`SppStamper`), and how strokes go on where they
leave the model or have no pressure in views at a slant (`SppStrokePath`).
