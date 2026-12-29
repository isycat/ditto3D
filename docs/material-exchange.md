# Material exchange

What ditto3D reads from and writes for other material programs (tracked as MESH-13), and how that was checked.

## Reading

| Format | Support |
| --- | --- |
| `.dittomat` | Everything. |
| `.sbs`, a Substance 3D Designer source graph | Becomes an editable node graph, see below. |
| `.sbsar`, a compiled Substance archive | A material, a pattern in a mask, a brush or its tip, with the settings and presets of the file. See below. |
| `.spp`, a Substance 3D Painter project | Becomes the model with its paint layers, see `painting-import.md`. Tried only with files that the tests build. |
| `.mtlx`, MaterialX | One value per channel of `open_pbr_surface`. Textures are not read, and the import names the ones it left out. Files that ditto3D wrote also hold the average of each map, which is used then. |
| `.glb`, `.gltf`, `.fbx`, `.usda` | Meshes with their materials, UVs, colors and weights, and the skeleton. GLB, glTF and FBX files also bring its animations, as clips. |
| `.obj` | One mesh with a material for each `usemtl`. The pictures beside the file are found by the names of the materials. |
| `.3mf` | Every object, with a color for each triangle. |

Several objects of a GLB, FBX or USD file become objects in a group with the name of the file. They share the skeleton.
The view shows a corner between colored triangles in their average color. Exports have the exact colors.
A material that shows only the fronts of its faces, as an inside-out outline around a model needs it, hides their backs here
too. A GLB says it of every material and is written with it (`doubleSided`). FBX and USD can say it only of a whole object. The
switch is Hide back faces in the panel of the object.

### SBS

Open an `.sbs` file, or use Import Material in the Layers menu. Either way the result is a new, untitled material, and
the `.sbs` file is never written to. When opened, the material lists under Import Notes what works differently, and a
click on a note goes to the node.

| Part of the file | What happens |
| --- | --- |
| Atomic nodes: blend, levels, curve, gradient, HSL, grayscale conversion, shuffle, uniform color | Converted with their values. |
| Atomic nodes: blur, directional blur, sharpen, warp, directional warp, distance, normal, transformation | Converted to the node of the same purpose. Strengths are scaled by estimate. |
| Pixel processor, FX-map, value processor, text, SVG | Not converted. The node stays in place under its name. It passes its first image through, or is a plain gray if it has none. |
| Nodes of Substance's own library | An `.sbs` file only names these. About 40 common ones become the closest node and are listed as similar. Others are handled like the nodes above. |
| Graphs in the same file | Become nested graphs with up to 5 images and 7 outputs. |
| Exposed inputs | The value given to a nested graph is used, also in calculated parameters. A parameter that directly takes an exposed input of a nested graph stays exposed. |
| Calculated parameters | Calculated once, for arithmetic, comparisons and conditions on exposed inputs. Others keep their usual value and are listed. |
| Outputs | Connected by usage: base color, metallic, roughness or glossiness, height, normal, ambient occlusion and emissive. Others are listed. |
| Linked bitmaps, `.sbs` and `.sbsar` files | Not read. The node keeps the name of the file, and an image can be connected in its place. |
| More than one graph | The one with the most material channels is the material. The others are placed beside it as nested graphs. |

### SBSAR

Import Material in the Layers menu makes a fill layer of the file's first graph. A mask's pattern, a brush tip and the
material of a brush take `.sbsar` files as well. The settings, presets, random seed and other graphs of the file are
below the layer, the mask effect or the brush, and the file is kept inside the project.

- ditto3D's copy of open-sbsar (`substance/engine`) renders the graphs on the processor. Its results are close to those of
  Substance, not the same.
- It runs apart from ditto3D, as the program `ditto3d-substance` beside it or as a worker in the browser, so a damaged
  file can't take ditto3D down.
- The layer shows 256 x 256 pixels first, then as many as a minute is enough for, up to 2048 x 2048.
- Outputs find their channels by usage, or by name if they have none. Diffuse with specular and glossiness become base
  color, metallic and roughness. The normal map isn't used, because ditto3D makes its normals from the height. Outputs that
  a layer has no place for are named in a message.
- A filter, such as a blur, changes the base color as it is painted when the file is imported, and becomes a layer on top.
  It doesn't follow later painting. A filter for gray pictures changes red, green and blue one after the other.

## Writing

| Format | Contents |
| --- | --- |
| Standard maps | Base color, metallic, roughness, height, normal, ambient occlusion and emissive, one PNG each. One set per UV tile (`.1001`, `.1002` and so on). A glow above 1 is divided by its strength, which the name tells: `Emissive_x4.000`. |
| Unreal ORM | Red ambient occlusion, green roughness, blue metallic. |
| Unity MaskMap | Red metallic, green ambient occlusion, alpha smoothness. |
| glTF metallic-roughness | Green roughness, blue metallic. |
| MaterialX | An `open_pbr_surface` for every material slot, connected to the textures beside it. `<UDIM>` names for UV tiles. See below. |
| GLB | One file with the mesh and everything that is painted: all textures, the height and every custom channel. Every material slot is a material of its own, in the same order and with the same name. If you want the MaterialX document and its textures as separate files too, switch that on in the export window. The textures are WebP, PNG or JPG, see below. |
| USD | Every material slot is a `GeomSubset` with a `Material` of the same name. Textures are not written. |
| GLB, FBX, USD | The skeleton that the mesh is bound to and its weights as well, posed as in the scene. |
| GLB, FBX | All clips of the skeleton. |

### Saving an opened model

Save writes a model back to its own file: GLB, FBX, USD, STL or 3MF. If that would lose something, such as separate paint layers,
other looks, other objects or modifiers, it asks first and offers a `.ditto3d` project. Cancel leaves the file as it is. What the
person accepts to lose is not asked about again until the scene is closed. OBJ and glTF files are only read, so their scenes can
only be saved as a project. Polygons with more than three corners and face groups are not in the question, although most formats
have neither.

### Channels in MaterialX and GLB

Every channel is an output of the material's node graph with its name, type and texture, so that another program can list
them and let someone choose one for a shader. In a GLB the graph is in the extensions `KHR_texture_procedurals` and
`EXT_texture_procedurals_mx_1_39`.

- A channel that OpenPBR has gets its name there: `base_color`, `base_metalness`, `specular_roughness`, `geometry_normal`,
  `emission_color`, `geometry_opacity`, `coat_weight`, `coat_roughness`, `fuzz_weight`, `subsurface_weight` and so on. It is
  found by the name of the channel, so Coat becomes `coat_weight`, and Sheen `fuzz_weight`. Textures end in the same name.
- OpenPBR has no ambient occlusion or height. They are the outputs `ambient_occlusion` and `height`, not connected to the
  surface.
- Any other channel keeps its own name. Where MaterialX allows no such name, `uiname` holds it.
- The format of the channel decides the type: `float` for gray, `color3` for sRGB, `vector3` for other colors. Formats with
  more than 8 bits give 16-bit textures. Values outside 0 to 1 are scaled into the texture, and the graph scales them back.
- A glow above 1 is `emission_luminance` in MaterialX, and `KHR_materials_emissive_strength` in a GLB.
- A GLB has a channel once: in the field of glTF or of an extension where there is one, and in the graph otherwise. The
  height is always in the graph.
- A GLB also has the extensions for coat, fuzz, anisotropy, transmission, reflections, IOR and thin films that programs
  without MaterialX read. glTF has one IOR for a whole material, so an IOR that differs from place to place is in the graph.
- With several UV tiles, the first tile of a slot keeps the number of the slot. Materials for further tiles come after all
  slots, and are named after their tile: `Body.1002`.

### The texture format of a GLB

The export window asks for it, and `--convert` takes it as `--textures`. Saving an opened GLB writes WebP.

| Format | What it does |
| --- | --- |
| WebP, the default | Without loss, and about a quarter smaller than PNG. The file has the extension `EXT_texture_webp` as required, so a program that lacks it can't open the file. |
| PNG | Without loss. Every program that opens GLB files reads it. |
| JPG | Loses quality (95 of 100, with colors in full resolution) and has no transparency. Only opaque colors become JPG: base color, glow and the colors of sheen and coat. Colors with transparency, normals, roughness and all other data stay PNG. |

Channels with more than 8 bits, such as the height, are 16-bit PNGs in all three, because WebP and JPG can’t hold them.
A texture with a side of more than 16384 pixels is a PNG instead of a WebP. glTF has no TGA.

### Textures beside a model

An imported model without pictures inside takes those beside it, on the desktop. The textures of the Standard and MaterialX
exports are found by their names. Occlusion, roughness and metal may be a picture each, and `Emissive_x4.000` gets its
strength back. Height, opacity, other channels and sets for several UV tiles are not read.

Limits:

- MaterialX always gets an OpenGL normal map, whatever the project uses.
- USD files have no clips, in either direction.
- Only animations of bones are read, not those of objects without a skeleton or of shape keys. Of an FBX take with several
  layers, only the lowest is read.
- Where uneven stretching of a parent slants a turned bone in a clip, the slant is left out: files describe a bone only by a
  move, a turn and a scale.
- Packed presets write all UV tiles into one image.
- A project with 16-bit channels gives large files, since fine steps compress badly.
- The viewport shows glow up to 16 times white.
- Material slots that share one set of maps share its textures. A model whose materials lie over each other in the UVs has
  separate maps for each, until a remesh.

## How it was checked

- An exported MaterialX file with two material slots, two UV tiles and custom channels was validated with the MaterialX
  1.39.6 library, which generated a shader for each material.
- The GLB of the same mesh passed the Khronos glTF validator without errors or warnings. The validator does not know the
  extensions for MaterialX graphs and fuzz, so those parts are only compared with their specifications.
- Blender 5.3.1 imported GLBs with two material slots, two UV tiles and all these channels. The materials came in the order
  of the slots, and base color, opacity, metal, roughness, normals, glow, coat, sheen, anisotropy, transmission, IOR and
  specular had the values that were painted. WebP, PNG and JPG textures gave the same materials, with
  identical pixels for WebP and PNG. Blender does not read these parts of a GLB: the MaterialX graph with height,
  subsurface and other channels, coat color, diffuse roughness, thin films.
- Packed channels, UV tiles and the MaterialX round trip are compared with known values in `MapExchangeTest`.
- SBS conversion is compared with known colors in `SbsImportTest`. Its files were written for the test.
- The eight `.sbs` files of [sd-ie-lib](https://github.com/igor-elovikov/sd-ie-lib) (MIT, up to 11 MB) were imported
  locally and evaluated without a failure. They are not in this repository.

Not checked: results next to Substance 3D Designer itself, for which there was no licence. So the strengths of blur, warp and
normal nodes, the direction of transformations and which input a Switch takes are estimates. Exported maps were not opened in Unreal, Unity or Painter either.
