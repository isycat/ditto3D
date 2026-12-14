import { withAllocation } from "./scene-files.mjs";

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
            return withAllocation(k, 56, ptr => {
                if (!k.dm_mesh_sync_edit_overlay(scene, id, ptr)) return [0];
                const view = new DataView(k.memory.buffer);
                const word = offset => view.getUint32(ptr + offset, true);
                if (domain === 1) return [index < word(8) ? view.getUint8(word(4) + index) & 1 : 0];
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
        case "endStroke": k.dm_sculpt_end_stroke(scene, id); break;
        default: throw Error("Unknown input operation");
    }
    return [];
}

function feature(k, scene, id, op, index) {
    return withAllocation(k, 140, ptr => {
        if (index < 0 || !k.dm_mesh_sync_render_view(scene, id, ptr)) return [];
        const edit = ptr + 80;
        if (op === "edge" && !k.dm_mesh_sync_edit_overlay(scene, id, edit)) return [];
        const map = op === "face" ? k.dm_mesh_tri_to_face(scene, id, ptr + 136) : 0;
        const view = new DataView(k.memory.buffer);
        const word = at => view.getUint32(at, true);
        const count = word(ptr + 36);
        const axes = [0, 4, 8].map(offset => new Float32Array(k.memory.buffer, word(ptr + offset), count));
        const point = idx => axes.map(axis => axis[idx]);
        if (op === "vertex") return index < count ? point(index) : [];
        if (op === "edge") {
            if (index >= word(edit + 8)) return [];
            const edge = word(edit) + 8 * index;
            return [...point(word(edge)), ...point(word(edge + 4))];
        }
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
    if (end < a.length) k.dm_sculpt_topology_rake(scene, id, ...a.slice(end));
}
