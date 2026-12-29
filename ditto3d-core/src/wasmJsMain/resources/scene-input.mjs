import { withAllocation } from "./scene-files.mjs";
import { surfaceTriangles } from "./surface-runs.mjs";

// All pointers are transient. Return only the selected feature's coordinates and small scalar results.
export function sceneInput(k, scene, { op, id, args: a }) {
    const [domain, index] = a;
    const floats = (values, fn) => withAllocation(k, 4 * values.length, ptr => {
        new Float32Array(k.memory.buffer, ptr, values.length).set(values);
        return fn(ptr);
    });
    const edit = fn => withAllocation(k, 16, ptr => fn(ptr, scene, id));
    switch (op) {
        case "clearSelection": k.dm_edit_clear_selection(scene, id, domain); break;
        case "selectBoundaryEdges": k.dm_edit_select_boundary_edges(scene, id); break;
        case "selectByTrait": k.dm_select_by_trait(scene, id, ...a); break;
        case "selectCheckerDeselect": k.dm_select_checker_deselect(scene, id, domain, 1, 1, 0); break;
        case "selectEdgeLoop": k.dm_select_edge_loop(scene, id, ...a, 0, 0); break;
        case "selectEdgeRingNth": k.dm_select_edge_ring_nth(scene, id, ...a, 1, 0); break;
        case "selectFacesBySides": k.dm_edit_select_faces_by_sides(scene, id, ...a); break;
        case "selectLinkedDelimited": k.dm_select_linked_delimited(scene, id, ...a, 0.08726646); break;
        case "selectLinkedFlatFaces": k.dm_select_linked_flat_faces(scene, id, ...a); break;
        case "selectLoopInnerRegion": k.dm_select_loop_inner_region(scene, id, ...a); break;
        case "selectMirror": k.dm_select_mirror(scene, id, ...a, 1); break;
        case "selectRandom": k.dm_select_random(scene, id, ...a); break;
        case "selectRegionBoundaryLoop": k.dm_select_region_boundary_loop(scene, id); break;
        case "selectSideOfActive": k.dm_select_side_of_active(scene, id, ...a, 0); break;
        case "selectSimilar": k.dm_select_similar(scene, id, ...a, 0, 0.05); break;
        case "selectInvert": k.dm_select_invert(scene, id, domain); break;
        case "selectMore": k.dm_select_more(scene, id, domain, 1); break;
        case "selectLess": k.dm_select_less(scene, id, domain, 1); break;
        case "deleteSelectedFaces": edit(k.dm_edit_delete_selected_faces); break;
        case "collapseSelectedEdges": edit(k.dm_edit_collapse_selected_edges); break;
        case "dissolveSelectedVertices": edit(k.dm_edit_dissolve_selected_vertices); break;
        case "dissolveSelectedEdges": edit(k.dm_edit_dissolve_selected_edges); break;
        case "dissolveSelectedFaces": edit(k.dm_edit_dissolve_selected_faces); break;
        case "setSelected": k.dm_edit_set_selected(scene, id, ...a); break;
        case "selectShortestPath": {
            const fn = [k.dm_edit_select_shortest_path, k.dm_select_shortest_path_edge, k.dm_select_shortest_path_face][domain];
            return [fn(scene, id, index, a[2], 0)];
        }
        case "firstSelected":
            return withAllocation(k, 4, ptr => [
                k.dm_mesh_get_selected_indices(scene, id, domain, ptr, 1) ? new DataView(k.memory.buffer).getUint32(ptr, true) : 0
            ]);
        case "isSelected":
            if (domain === 1) {
                return withAllocation(k, 4, ptr => [
                    k.dm_mesh_edge(scene, id, index, 0, ptr) ? new DataView(k.memory.buffer).getUint32(ptr, true) : 0
                ]);
            }
            return withAllocation(k, 56, ptr => {
                if (!k.dm_mesh_sync_edit_overlay(scene, id, ptr)) return [0];
                const view = new DataView(k.memory.buffer);
                const word = offset => view.getUint32(ptr + offset, true);
                const words = word(domain === 0 ? 20 : 24);
                const base = word(domain === 0 ? 16 : 28);
                return [index < words * 64 ? (view.getUint8(base + (index >>> 3)) >>> (index & 7)) & 1 : 0];
            });
        case "box":
        case "circle": {
            const fn = op === "box" ? k.dm_select_box_ndc : k.dm_select_circle_ndc;
            floats(a.slice(7), ptr => fn(scene, id, ptr, ...a.slice(0, 7)));
            break;
        }
        case "lasso":
            floats(a.slice(3), ptr => k.dm_select_lasso_ndc(scene, id, ptr, domain, ptr + 64, (a.length - 19) / 2, a[1], a[2]));
            break;
        case "pick": {
            const fn = a[3] ? k.dm_mesh_pick_edge_ndc : k.dm_mesh_pick_vertex_ndc;
            return [floats(a.slice(4), ptr => fn(scene, id, ptr, a[0], a[1], a[2]))];
        }
        case "vertex":
        case "edge":
        case "face": return feature(k, scene, id, op, a[0]);
        case "raycastMesh":
            return withAllocation(k, 48, ptr => {
                k.dm_mesh_raycast(ptr, scene, id, ...a);
                const view = new DataView(k.memory.buffer, ptr, 48);
                if (!view.getUint32(20, true)) return [];
                return [view.getFloat32(0, true), view.getInt32(12, true), view.getInt32(16, true),
                    ...new Float32Array(k.memory.buffer, ptr + 24, 6)];
            });
        case "beginDrag":
            if (a[0]) for (let d = 0; d < 3; d++) k.dm_edit_clear_selection(scene, id, d);
            else k.dm_mesh_set_mode(scene, id, 1);
            k.dm_edit_begin_transform(scene, id);
            break;
        case "drag": floats(a, ptr => k.dm_edit_update_transform(scene, id, ptr)); break;
        case "proportional": k.dm_edit_proportional_translate(scene, id, ...a); break;
        case "endDrag": (a[0] ? k.dm_edit_end_transform : k.dm_edit_cancel_transform)(scene, id); break;
        case "sculpt": sculpt(k, scene, id, a); break;
        case "sculptAndSnapshot":
            sculpt(k, scene, id, a.slice(1));
            return dragSnapshot(k, scene, id, a[0]);
        case "sculptDragStep": return sculptDragStep(k, scene, id, a);
        case "endStroke": k.dm_sculpt_end_stroke(scene, id); break;
        default: throw Error("Unknown input operation");
    }
    return [];
}

function feature(k, scene, id, op, index) {
    return withAllocation(k, 140, ptr => {
        if (index < 0 || !k.dm_mesh_sync_render_view(scene, id, ptr)) return [];
        const ends = ptr + 80;
        if (op === "edge" && !k.dm_mesh_edge(scene, id, index, ends, 0)) return [];
        const map = op === "face" ? k.dm_mesh_tri_to_face(scene, id, ptr + 136) >>> 0 : 0;
        const view = new DataView(k.memory.buffer);
        const word = at => view.getUint32(at, true);
        const count = word(ptr + 36);
        const axes = [0, 4, 8].map(offset => new Float32Array(k.memory.buffer, word(ptr + offset), count));
        const point = idx => axes.map(axis => axis[idx]);
        if (op === "vertex") return index < count ? point(index) : [];
        if (op === "edge") return [...point(word(ends)), ...point(word(ends + 4))];
        if (!map) return [];
        const indices = word(ptr + 24);
        const triangles = [];
        const n = Math.min(word(ptr + 40), word(ptr + 136));
        for (let t = 0; t < n; t++) {
            if (word(map + t * 4) !== index) continue;
            const base = indices + t * 12;
            triangles.push(word(base), word(base + 4), word(base + 8));
        }
        const unique = Array.from(new Set(triangles));
        return [unique.length, ...unique.flatMap(point), ...triangles.flatMap(point)];
    });
}

function sculpt(k, scene, id, a) {
    const initial = a[19] >= 0;
    if (initial) k.dm_mesh_set_mode(scene, id, 2);
    k.dm_sculpt_set_symmetry_origin(scene, id, ...a.slice(16, 19));
    if (initial) {
        k.dm_sculpt_set_falloff_hardness(scene, id, a[19]);
        k.dm_sculpt_begin_stroke(scene, id, a[6], ...a.slice(0, 3));
    }
    const end = 22 + a[21] * 5;
    for (let i = 22; i < end; i += 5) k.dm_mesh_dyntopo_refine(scene, id, ...a.slice(i, i + 5));
    // DmBrushParams, then the returned DabResult.
    withAllocation(k, 48, ptr => {
        const words = new Uint32Array(k.memory.buffer, ptr, 10);
        words.set(a.slice(6, 16));
        new Float32Array(k.memory.buffer, ptr + 8, 3).set(a.slice(8, 11));
        const fn = initial ? k.dm_sculpt_dab : k.dm_sculpt_stroke_to;
        fn(ptr + 40, scene, id, ...a.slice(0, 6), ptr, a[20]);
    });
    for (let i = end; i < a.length; i += 8) k.dm_sculpt_topology_rake(scene, id, ...a.slice(i, i + 8));
}

const maxDragRanges = 512;
const dragSurfaces = new Map();
let nextDragVersion = 0;
const f32BitsBuf = new ArrayBuffer(4);
const f32View = new Float32Array(f32BitsBuf);
const i32View = new Int32Array(f32BitsBuf);

function floatRawBits(v) {
    f32View[0] = v;
    return i32View[0];
}

function avalanche32(seed) {
    let x = seed | 0;
    x = Math.imul(x ^ (x >>> 16), -2048144789);
    x = Math.imul(x ^ (x >>> 13), -1028477379);
    return (x ^ (x >>> 16)) | 0;
}

function hashToUnitFloat(hash) {
    return ((avalanche32(hash) >>> 8) / 16777215);
}

function applySculptDynamics(tx, ty, tz, nx, ny, nz, radius, strength, dabLow, dabHigh, sizeJit, strengthJit, scatter) {
    if (sizeJit <= 1e-4 && strengthJit <= 1e-4 && scatter <= 1e-4) {
        return [tx, ty, tz, radius, strength];
    }
    const idxMix = (dabLow ^ dabHigh) | 0;
    let h = Math.imul(floatRawBits(tx), -1640531527);
    h = (h ^ Math.imul(floatRawBits(ty), -1028477387)) | 0;
    h = (h ^ Math.imul(floatRawBits(tz), 668265263)) | 0;
    h = (h ^ Math.imul(idxMix, 374761393)) | 0;
    const baseHash = avalanche32(h);
    const radiusScale = sizeJit > 1e-4 ? Math.max(0.15, 1 - sizeJit * hashToUnitFloat(baseHash)) : 1;
    const strengthScale = strengthJit > 1e-4 ? Math.max(0.15, 1 - strengthJit * hashToUnitFloat(baseHash ^ 0x27d4eb2d)) : 1;
    let ox = tx, oy = ty, oz = tz;
    if (scatter > 1e-4) {
        const theta = hashToUnitFloat(baseHash ^ 0x165667b1) * Math.PI * 2;
        const dist = Math.sqrt(hashToUnitFloat(baseHash ^ (0x9e3779b9 | 0))) * radius * scatter;
        const nLen = Math.hypot(nx, ny, nz);
        const nnx = nLen > 1e-5 ? nx / nLen : 0;
        const nny = nLen > 1e-5 ? ny / nLen : 1;
        const nnz = nLen > 1e-5 ? nz / nLen : 0;
        const refX = Math.abs(nny) < 0.99 ? 0 : 1, refY = Math.abs(nny) < 0.99 ? 1 : 0;
        let ux = nny * 0 - nnz * refY, uy = nnz * refX - nnx * 0, uz = nnx * refY - nny * refX;
        const uLen = Math.hypot(ux, uy, uz) || 1;
        ux /= uLen; uy /= uLen; uz /= uLen;
        let vx = nny * uz - nnz * uy, vy = nnz * ux - nnx * uz, vz = nnx * uy - nny * ux;
        const vLen = Math.hypot(vx, vy, vz) || 1;
        vx /= vLen; vy /= vLen; vz /= vLen;
        const c = Math.cos(theta) * dist, s = Math.sin(theta) * dist;
        ox += ux * c + vx * s;
        oy += uy * c + vy * s;
        oz += uz * c + vz * s;
    }
    return [ox, oy, oz, Math.max(1e-5, radius * radiusScale), Math.min(1, Math.max(0.05, strength * strengthScale))];
}

function dragSnapshot(k, scene, id, accepted) {
    return withAllocation(k, 80 + maxDragRanges * 8, ptr => {
        if (!k.dm_mesh_sync_surface_render_view(scene, id, ptr)) throw Error("Invalid mesh");
        const ranges = k.dm_mesh_surface_consume_dirty_ranges(scene, id, ptr + 80, maxDragRanges);
        const memory = k.memory.buffer;
        const view = new DataView(memory, ptr, 80);
        const previous = dragSurfaces.get(id);
        const version = --nextDragVersion;
        const topology = view.getBigUint64(64, true);
        const vertices = view.getUint32(12, true);
        const triangles = view.getUint32(16, true);
        dragSurfaces.set(id, {version, topology, vertices, triangles});
        if (ranges >= 0 && previous?.version === accepted && previous.topology === topology &&
            previous.vertices === vertices && previous.triangles === triangles) {
            const spans = new Uint32Array(memory, ptr + 80, ranges * 2);
            const source = view.getUint32(0, true);
            const patches = [];
            for (let i = 0; i < spans.length; i += 2) {
                const offset = spans[i] * 48;
                const bytes = new Uint8Array(memory, source + offset, spans[i + 1] * 48).slice();
                patches.push({offset, bytes});
            }
            return {id, version, patches, points: new ArrayBuffer(0), seams: new ArrayBuffer(0)};
        }
        const copy = (offset, size) => new Uint8Array(memory, view.getUint32(offset, true), size).slice().buffer;
        return {
            id, version,
            vertices: copy(0, vertices * 48),
            ...surfaceTriangles(memory, view),
            points: new ArrayBuffer(0),
            seams: new ArrayBuffer(0),
        };
    });
}

// A place and a direction on every side of the symmetry, as [x, y, z, dx, dy, dz].
function symmetryCopies(place, direction, origin, symMask, radialCount, radialAxis) {
    const signs = bit => (symMask & bit) ? [1, -1] : [1];
    const copies = [];
    for (let ri = 0; ri < radialCount; ri++) {
        const ang = ri * (2 * Math.PI / radialCount);
        const ca = Math.cos(ang), sa = Math.sin(ang);
        const turned = ([x, y, z]) => {
            if (radialAxis === 0) return [x, y * ca - z * sa, y * sa + z * ca];
            if (radialAxis === 2) return [x * ca - y * sa, x * sa + y * ca, z];
            return [x * ca + z * sa, y, -x * sa + z * ca];
        };
        const at = turned(place.map((v, axis) => v - origin[axis])), towards = turned(direction);
        for (const sx of signs(1)) {
            for (const sy of signs(2)) {
                for (const sz of signs(4)) {
                    const mirror = [sx, sy, sz];
                    copies.push([...at.map((v, axis) => origin[axis] + v * mirror[axis]), ...towards.map((v, axis) => v * mirror[axis])]);
                }
            }
        }
    }
    return copies;
}

function sculptDragStep(k, scene, id, a) {
    let tx, ty, tz, nx = a[12], ny = a[13], nz = a[14];
    if (a[1]) {
        tx = a[2]; ty = a[3]; tz = a[4];
    } else {
        let hitOk = false, hx = 0, hy = 0, hz = 0, hnx = 0, hny = 0, hnz = 0;
        withAllocation(k, 48, ptr => {
            k.dm_mesh_raycast(ptr, scene, id, a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
            const view = new DataView(k.memory.buffer, ptr, 48);
            if (!view.getUint32(20, true)) return;
            hitOk = true;
            hx = view.getFloat32(24, true);
            hy = view.getFloat32(28, true);
            hz = view.getFloat32(32, true);
            hnx = view.getFloat32(36, true);
            hny = view.getFloat32(40, true);
            hnz = view.getFloat32(44, true);
        });
        if (!hitOk) return null;
        tx = hx; ty = hy; tz = hz;
        const rLen = Math.hypot(hnx, hny, hnz);
        if (rLen > 1e-5) {
            const sx = nx * 0.6 + (hnx / rLen) * 0.4;
            const sy = ny * 0.6 + (hny / rLen) * 0.4;
            const sz = nz * 0.6 + (hnz / rLen) * 0.4;
            const sLen = Math.hypot(sx, sy, sz);
            if (sLen > 1e-5) { nx = sx / sLen; ny = sy / sLen; nz = sz / sLen; }
        }
    }
    if (Math.hypot(tx - a[9], ty - a[10], tz - a[11]) < a[18]) return null;
    const [dabX, dabY, dabZ, dabRadius, dabStrength] = applySculptDynamics(
        tx, ty, tz, nx, ny, nz, a[21], a[22], a[40] | 0, a[41] | 0, a[42], a[43], a[44],
    );
    k.dm_sculpt_set_symmetry_origin(scene, id, a[29], a[30], a[31]);
    const copies = (place, direction) => symmetryCopies(place, direction, a.slice(29, 32), a[25] | 0, a[34] | 0, a[33] | 0);
    const refined = a[35] && Math.hypot(tx - a[15], ty - a[16], tz - a[17]) >= a[36] ? 1 : 0;
    if (refined) {
        for (const [x, y, z] of copies([dabX, dabY, dabZ], [nx, ny, nz])) k.dm_mesh_dyntopo_refine(scene, id, x, y, z, dabRadius, a[37]);
    }
    withAllocation(k, 48, ptr => {
        const words = new Uint32Array(k.memory.buffer, ptr, 10);
        for (let i = 0; i < 10; i++) words[i] = a[19 + i];
        const floats = new Float32Array(k.memory.buffer, ptr + 8, 3);
        floats[0] = dabRadius;
        floats[1] = dabStrength;
        floats[2] = a[23];
        k.dm_sculpt_stroke_to(ptr + 40, scene, id, dabX, dabY, dabZ, nx, ny, nz, ptr, a[32]);
    });
    if (a[38] > 0.001) {
        for (const rake of copies([tx, ty, tz], [tx - a[9], ty - a[10], tz - a[11]])) k.dm_sculpt_topology_rake(scene, id, ...rake, a[39], a[38]);
    }
    const snap = dragSnapshot(k, scene, id, a[0]);
    return {...snap, hitX: tx, hitY: ty, hitZ: tz, normX: nx, normY: ny, normZ: nz, refined};
}
