# ditto3D Terminology

Every user-visible string in `ditto3D` lives in `.ftl` Fluent bundles and follows one word per idea:

- **Skeleton** (never `Armature`), **Bone**, **Joint**, **Skin**, **Weight**, **Pose**
- **Mesh**, **Vertex**, **Edge**, **Face**, **Sculpt**, **UV**, **Material**, **Layer**
- **Cut** (never `Subtract`), **Join** (never `Union` in casual actions unless Boolean label)
- **Group** / **Collection**, **Instance** (linked copy) vs **Copy** (independent)
- **Viewport**, **Inspector**, **Scene Hierarchy**, **History**, **Preferences**

## Forbidden internal terms in user-facing `.ftl` strings

Never expose internal implementation or kernel jargon in UI copy:
`Armature`, `B-mesh`, `BMesh`, `Half-edge`, `BVH`, `FFM`, `AORM`, `DQS`, `LBS`, `Buffer`, `DirtyRange`, `VBO`, `Shader`, `MemorySegment`, `NDC`.

`TerminologyTest` enforces this list on every `.ftl` bundle.
