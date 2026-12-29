# ditto3D terminology

Texts that the user sees live in `.ftl` Fluent bundles, in sentence case, and use one word per idea:

- **Skeleton** (never `Armature`), **Bone**, **Joint**, **Skin**, **Weight**, **Pose**, **Clip** (one animation of a skeleton)
- **Mesh**, **Vertex**, **Edge**, **Face**, **Sculpt**, **UV**, **Material**, **Layer**
- **Cut** (never `Subtract` for a Boolean; brush operations and blend modes do say it), **Join** (never `Union` in casual actions unless Boolean label)
- **Instance** (linked copy) vs **Copy** (independent)
- **Viewport**, **Scene hierarchy**, **History**, **Preferences**
- **Look** (never `Variant`): one of several sets of paint layers for the same mesh
- **Directory** (never `Folder`) for files, **Group** for objects and layers
- **Panel** (there is no `Inspector`): a panel is named after the one thing it holds

## Terms that never reach the user

These belong to the code and the kernel:
`Armature`, `B-mesh`, `BMesh`, `Half-edge`, `BVH`, `FFM`, `AORM`, `DQS`, `LBS`, `Buffer`, `DirtyRange`, `VBO`, `Shader`, `MemorySegment`, `NDC`.

No test checks this list. `FluentLocaleParityTest` checks that every language has the same texts.
