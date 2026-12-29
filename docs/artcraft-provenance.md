# ArtCraft source: what ditto3D may reuse

Audit of TextureCraft and MaterialCraft (tracked as MESH-15), done on 2026-12-23 against these pinned releases:

| Project | Release | Commit |
| --- | --- | --- |
| [TextureCraft](https://github.com/storytold/texturecraft) | v0.7.4 | `a9bcffc905db6ae3d9c421474ac21b5c3d692227` |
| [MaterialCraft](https://github.com/storytold/materialcraft) | v0.5.0 | `c913d46dd0d04061be13b885212dc366e6a89123` |

**Status: no ArtCraft code, shader, graph, preset or image is in ditto3D or dittoMESH-kernel.** Both projects are used
as a list of behaviours to compare with. Every material feature here is written from ditto3D's own design.

## Licence

Both projects offer their own code under MIT OR Apache-2.0. ditto3D and dittoMESH-kernel are AGPL-3.0, and either
licence allows code to be brought into an AGPL-3.0 program. Anything brought in keeps its copyright line and permission
text, gets a line in `third-party/third-party.txt`, and has its licence text in `third-party/licenses`.

## Candidates

Paths are relative to the named repository at the commit above. "Eligible" means the licence allows it, not that it
is worth doing.

| Candidate | Path | Verdict |
| --- | --- | --- |
| Sparse copy-on-write tiles | texturecraft `crates/texel/src/tile.rs` | Eligible, no dependencies. Not taken: `paint_tile_engine.rs` in the kernel already has sparse dirty tiles and copy-on-write undo. |
| Texel to surface lookup | texturecraft `crates/geom/src/gbuffer.rs` | Eligible, needs glam, rayon and mikktspace. Not taken: the kernel's baker already resolves texels to triangles. |
| Cache budget | texturecraft `crates/compose/src/cache_budget.rs` | Eligible, reads system memory through sysinfo. Not taken: `dittomat.rs` already has a bounded cache. |
| Brush coverage | texturecraft `crates/paint/src`, `crates/render/src/gpu_brush` | Eligible, tied to its wgpu renderer. Not taken. |
| Bake skew correction | texturecraft `crates/bake/src/skew.rs` | **Do not use yet.** Adapted from SurfaceCraft, which this audit did not cover. |
| Window frame, pen probing | texturecraft `apps/texturecraft/src/window_frame.rs`, `xwayland_pen.rs` | **Do not use yet.** Ported from VectorCraft and PhotoCraft, which this audit did not cover. |
| Graph cache | materialcraft `crates/eval/src/cache.rs`, `cache_key.rs` | Eligible, needs craft-texture. Not taken: `MaterialGraph` already caches each node. |
| Procedural nodes | materialcraft `crates/nodes/src` | Eligible as code. Not taken: its nodes reproduce another application's exact pixels, which ditto3D does not aim for. |
| SBS reader and writer | materialcraft `crates/formats/src/sbs` | Eligible as code, needs craft-sbs, craft-xml and craft-zip from craft-libs `b8c299587211efa43d6dc7891924670b997d75ed`, a separate repository this audit did not cover. Not taken. |

## Never reuse

- `docs/brand/` in both repositories, and the ArtCraft, TextureCraft and MaterialCraft names and logos. Their own terms
  say these are not open source.
- `assets/sbs/` in MaterialCraft, all of it. `NOTICE` calls the packages original, but `docs/gaps.md`,
  `docs/architecture.md` and `docs/target-app-parity.md` say that the function library was converted from a package
  someone supplied, and that redistribution rights are not established. Until upstream settles that contradiction, the
  library may not be shipped, converted, or used as a test fixture.
- App icons, screenshots and sample projects. ditto3D has no use for them.

The CC0 images from Poly Haven and others are free to use, but should come from their own authors' sites and not from
these repositories.

## Before any code is brought in

1. Repeat this check at the exact commit and for the exact files, following every "ported from" or "adapted from" note
   to its own repository.
2. Show that ditto3D's existing tests for the behaviour still pass, and add tests for what changes.
3. Record a measured gain on a real scene, on hardware that is not a developer's machine.
4. Add the notices described under Licence in the same commit.
