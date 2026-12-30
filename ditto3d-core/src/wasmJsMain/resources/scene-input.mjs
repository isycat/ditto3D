import { withAllocation } from "./scene-files.mjs";

// All pointers are transient. Return only the selected feature's coordinates and small scalar results.
export function sceneInput(k, scene, { op, id, args: a }, takeSurfaceSnapshot) {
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
            if (a.length - 4 <= 20) {
                const s = inputScratch(k);
                for (let i = 4; i < a.length; i++) s.f32[i - 4] = a[i];
                return [fn(scene, id, s.ptr, a[0], a[1], a[2])];
            }
            return [floats(a.slice(4), ptr => fn(scene, id, ptr, a[0], a[1], a[2]))];
        }
        case "elementsUnder": {
            const [, x, y, reach, aspect, most] = a;
            return floats(a.slice(6), matrix => withAllocation(k, 4 * most, found => {
                const count = k.dm_mesh_elements_under_ndc(scene, id, matrix, domain, x, y, reach, aspect, found, most);
                return Array.from(new Uint32Array(k.memory.buffer, found, count));
            }));
        }
        case "vertex":
        case "edge":
        case "face": return feature(k, scene, id, op, a[0]);
        case "raycastMesh": {
            const s = inputScratch(k);
            k.dm_mesh_raycast(s.ptr, scene, id, ...a);
            if (s.buf !== k.memory.buffer) inputScratch(k);
            if (!s.u32[5]) return [];
            const f = s.f32;
            return [f[0], s.i32[3], s.i32[4], f[6], f[7], f[8], f[9], f[10], f[11]];
        }
        case "beginDrag":
            if (a[0]) for (let d = 0; d < 3; d++) k.dm_edit_clear_selection(scene, id, d);
            else k.dm_mesh_set_mode(scene, id, 1);
            k.dm_edit_begin_transform(scene, id);
            break;
        case "drag":
            if (a.length <= 20) {
                const s = inputScratch(k);
                for (let i = 0; i < a.length; i++) s.f32[i] = a[i];
                k.dm_edit_update_transform(scene, id, s.ptr);
            } else {
                floats(a, ptr => k.dm_edit_update_transform(scene, id, ptr));
            }
            break;
        case "proportional": k.dm_edit_proportional_translate(scene, id, ...a); break;
        case "endDrag": (a[0] ? k.dm_edit_end_transform : k.dm_edit_cancel_transform)(scene, id); break;
        case "sculpt": sculpt(k, scene, id, a); break;
        case "sculptAndSnapshot":
            sculpt(k, scene, id, a.slice(1));
            return takeSurfaceSnapshot(id, a[0]);
        case "sculptDragStep": return sculptDragStep(k, scene, id, a, takeSurfaceSnapshot);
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
    k.dm_sculpt_set_symmetry_origin(scene, id, a[16], a[17], a[18]);
    if (initial) {
        k.dm_sculpt_set_falloff_hardness(scene, id, a[19]);
        k.dm_sculpt_begin_stroke(scene, id, a[6], a[0], a[1], a[2]);
    }
    const end = 22 + a[21] * 5;
    for (let i = 22; i < end; i += 5) {
        k.dm_mesh_dyntopo_refine(scene, id, a[i], a[i + 1], a[i + 2], a[i + 3], a[i + 4]);
    }
    // DmBrushParams, then the returned DabResult.
    const s = inputScratch(k);
    const words = s.u32;
    for (let i = 0; i < 10; i++) words[i] = a[6 + i];
    const f = s.f32;
    f[2] = a[8];
    f[3] = a[9];
    f[4] = a[10];
    const fn = initial ? k.dm_sculpt_dab : k.dm_sculpt_stroke_to;
    fn(s.ptr + 40, scene, id, a[0], a[1], a[2], a[3], a[4], a[5], s.ptr, a[20]);
    for (let i = end; i < a.length; i += 8) {
        k.dm_sculpt_topology_rake(scene, id, a[i], a[i + 1], a[i + 2], a[i + 3], a[i + 4], a[i + 5], a[i + 6], a[i + 7]);
    }
}

const INPUT_SCRATCH_BYTES = 80;
const kernelScratch = new WeakMap();

function inputScratch(k) {
    let entry = kernelScratch.get(k);
    if (!entry) {
        const ptr = k.dm_wasm_alloc(INPUT_SCRATCH_BYTES) >>> 0;
        if (!ptr) throw Error("Wasm scratch allocation failed");
        entry = {ptr, buf: null, u32: null, i32: null, f32: null};
        kernelScratch.set(k, entry);
    }
    const buf = k.memory.buffer;
    if (entry.buf !== buf) {
        entry.buf = buf;
        entry.u32 = new Uint32Array(buf, entry.ptr, 20);
        entry.i32 = new Int32Array(buf, entry.ptr, 20);
        entry.f32 = new Float32Array(buf, entry.ptr, 20);
    }
    return entry;
}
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
        const nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
        const nnx = nLen > 1e-5 ? nx / nLen : 0;
        const nny = nLen > 1e-5 ? ny / nLen : 1;
        const nnz = nLen > 1e-5 ? nz / nLen : 0;
        const refX = Math.abs(nny) < 0.99 ? 0 : 1, refY = Math.abs(nny) < 0.99 ? 1 : 0;
        let ux = nny * 0 - nnz * refY, uy = nnz * refX - nnx * 0, uz = nnx * refY - nny * refX;
        const uLen = Math.sqrt(ux * ux + uy * uy + uz * uz) || 1;
        ux /= uLen; uy /= uLen; uz /= uLen;
        let vx = nny * uz - nnz * uy, vy = nnz * ux - nnx * uz, vz = nnx * uy - nny * ux;
        const vLen = Math.sqrt(vx * vx + vy * vy + vz * vz) || 1;
        vx /= vLen; vy /= vLen; vz /= vLen;
        const c = Math.cos(theta) * dist, s = Math.sin(theta) * dist;
        ox += ux * c + vx * s;
        oy += uy * c + vy * s;
        oz += uz * c + vz * s;
    }
    return [ox, oy, oz, Math.max(1e-5, radius * radiusScale), Math.min(1, Math.max(0.05, strength * strengthScale))];
}

const SYM_SINGLE = [1];
const SYM_MIRROR = [1, -1];

// A place and a direction on every side of the symmetry, as [x, y, z, dx, dy, dz].
function symmetryCopies(place, direction, origin, symMask, radialCount, radialAxis) {
    const ox = origin[0], oy = origin[1], oz = origin[2];
    const px = place[0] - ox, py = place[1] - oy, pz = place[2] - oz;
    const dx = direction[0], dy = direction[1], dz = direction[2];
    const sxList = (symMask & 1) ? SYM_MIRROR : SYM_SINGLE;
    const syList = (symMask & 2) ? SYM_MIRROR : SYM_SINGLE;
    const szList = (symMask & 4) ? SYM_MIRROR : SYM_SINGLE;
    const step = 2 * Math.PI / radialCount;
    const copies = [];
    for (let ri = 0; ri < radialCount; ri++) {
        const ang = ri * step;
        const ca = Math.cos(ang), sa = Math.sin(ang);
        let rx, ry, rz, rdx, rdy, rdz;
        if (radialAxis === 0) {
            rx = px; ry = py * ca - pz * sa; rz = py * sa + pz * ca;
            rdx = dx; rdy = dy * ca - dz * sa; rdz = dy * sa + dz * ca;
        } else if (radialAxis === 2) {
            rx = px * ca - py * sa; ry = px * sa + py * ca; rz = pz;
            rdx = dx * ca - dy * sa; rdy = dx * sa + dy * ca; rdz = dz;
        } else {
            rx = px * ca + pz * sa; ry = py; rz = -px * sa + pz * ca;
            rdx = dx * ca + dz * sa; rdy = dy; rdz = -dx * sa + dz * ca;
        }
        for (let ix = 0; ix < sxList.length; ix++) {
            const sx = sxList[ix];
            const ax = ox + rx * sx, adx = rdx * sx;
            for (let iy = 0; iy < syList.length; iy++) {
                const sy = syList[iy];
                const ay = oy + ry * sy, ady = rdy * sy;
                for (let iz = 0; iz < szList.length; iz++) {
                    const sz = szList[iz];
                    copies.push([ax, ay, oz + rz * sz, adx, ady, rdz * sz]);
                }
            }
        }
    }
    return copies;
}

function sculptDragStep(k, scene, id, a, takeSurfaceSnapshot) {
    let tx, ty, tz, nx = a[12], ny = a[13], nz = a[14];
    if (a[1]) {
        tx = a[2]; ty = a[3]; tz = a[4];
    } else {
        const s = inputScratch(k);
        k.dm_mesh_raycast(s.ptr, scene, id, a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
        if (s.buf !== k.memory.buffer) inputScratch(k);
        if (!s.u32[5]) return null;
        const f = s.f32;
        tx = f[6];
        ty = f[7];
        tz = f[8];
        const hnx = f[9];
        const hny = f[10];
        const hnz = f[11];
        const rLen = Math.sqrt(hnx * hnx + hny * hny + hnz * hnz);
        if (rLen > 1e-5) {
            const invR = 0.4 / rLen;
            const sx = nx * 0.6 + hnx * invR;
            const sy = ny * 0.6 + hny * invR;
            const sz = nz * 0.6 + hnz * invR;
            const sLen = Math.sqrt(sx * sx + sy * sy + sz * sz);
            if (sLen > 1e-5) { const invS = 1 / sLen; nx = sx * invS; ny = sy * invS; nz = sz * invS; }
        }
    }
    const mdx = tx - a[9], mdy = ty - a[10], mdz = tz - a[11];
    if (mdx * mdx + mdy * mdy + mdz * mdz < a[18] * a[18]) return null;
    let dabX = tx, dabY = ty, dabZ = tz, dabRadius = a[21], dabStrength = a[22];
    if (a[42] > 1e-4 || a[43] > 1e-4 || a[44] > 1e-4) {
        [dabX, dabY, dabZ, dabRadius, dabStrength] = applySculptDynamics(
            tx, ty, tz, nx, ny, nz, dabRadius, dabStrength, a[40] | 0, a[41] | 0, a[42], a[43], a[44],
        );
    }
    const symMask = a[25] | 0, radialCount = a[34] | 0, radialAxis = a[33] | 0;
    const hasSym = symMask !== 0 || radialCount > 1;
    k.dm_sculpt_set_symmetry_origin(scene, id, a[29], a[30], a[31]);
    const rdx = tx - a[15], rdy = ty - a[16], rdz = tz - a[17];
    const refined = a[35] && (rdx * rdx + rdy * rdy + rdz * rdz >= a[36] * a[36]) ? 1 : 0;
    if (refined) {
        if (!hasSym) {
            k.dm_mesh_dyntopo_refine(scene, id, dabX, dabY, dabZ, dabRadius, a[37]);
        } else {
            for (const [x, y, z] of symmetryCopies([dabX, dabY, dabZ], [nx, ny, nz], [a[29], a[30], a[31]], symMask, radialCount, radialAxis)) {
                k.dm_mesh_dyntopo_refine(scene, id, x, y, z, dabRadius, a[37]);
            }
        }
    }
    const s = inputScratch(k);
    const words = s.u32;
    for (let i = 0; i < 10; i++) words[i] = a[19 + i];
    const floats = s.f32;
    floats[2] = dabRadius;
    floats[3] = dabStrength;
    floats[4] = a[23];
    k.dm_sculpt_stroke_to(s.ptr + 40, scene, id, dabX, dabY, dabZ, nx, ny, nz, s.ptr, a[32]);
    if (a[38] > 0.001) {
        const dx = tx - a[9], dy = ty - a[10], dz = tz - a[11];
        if (!hasSym) {
            k.dm_sculpt_topology_rake(scene, id, tx, ty, tz, dx, dy, dz, a[39], a[38]);
        } else {
            for (const rake of symmetryCopies([tx, ty, tz], [dx, dy, dz], [a[29], a[30], a[31]], symMask, radialCount, radialAxis)) {
                k.dm_sculpt_topology_rake(scene, id, ...rake, a[39], a[38]);
            }
        }
    }
    const snap = takeSurfaceSnapshot(id, a[0]);
    return {...snap, hitX: tx, hitY: ty, hitZ: tz, normX: nx, normY: ny, normZ: nz, refined};
}
