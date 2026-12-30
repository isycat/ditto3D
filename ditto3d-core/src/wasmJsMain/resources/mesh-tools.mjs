import { withAllocation } from "./scene-files.mjs";

const EDIT_MODE = 1;
const SCULPT_MODE = 2;
const utf8Encoder = new TextEncoder();

export function meshTool(k, scene, { op, id, parameters, data }) {
    const [first, second] = parameters;
    switch (op) {
        case "clean":
            k.dm_mesh_set_mode(scene, id, EDIT_MODE);
            return withAllocation(k, 16, ptr => {
                const [distance, loose, holes, angle, normals] = parameters;
                if (distance >= 0) k.dm_edit_merge_vertices_by_distance(ptr, scene, id, distance);
                if (loose) k.dm_clean_delete_loose(ptr, scene, id);
                if (holes) k.dm_edit_fill_holes(ptr, scene, id, 16);
                if (angle >= 0) k.dm_edit_limited_dissolve(ptr, scene, id, angle);
                if (normals) k.dm_edit_recalculate_normals_outside(ptr, scene, id);
                return 1;
            });
        case "fromMask": return k.dm_sculpt_face_set_from_masked(scene, id, 0.5, first);
        case "initFaceSets": return k.dm_sculpt_face_set_init_loose(scene, id);
        case "selectFaceGroup":
            k.dm_mesh_set_mode(scene, id, EDIT_MODE);
            return k.dm_mesh_select_face_group(scene, id, first, second);
        case "faceGroupAt": return k.dm_mesh_face_group_at_tri(scene, id, first);
        case "maskFaceGroup":
            k.dm_mesh_set_mode(scene, id, SCULPT_MODE);
            return k.dm_sculpt_mask_by_face_set(scene, id, first, 1);
        case "alpha":
            k.dm_mesh_set_mode(scene, id, SCULPT_MODE);
            if (!data) return k.dm_sculpt_set_alpha_stencil(scene, id, 0, 0, 0);
            return withAllocation(k, data.byteLength, ptr => {
                new Float32Array(k.memory.buffer, ptr, data.length).set(data);
                return k.dm_sculpt_set_alpha_stencil(scene, id, ptr, first, second);
            });
        case "addLayer": {
            k.dm_mesh_set_mode(scene, id, SCULPT_MODE);
            k.dm_sculpt_layer_record_active(scene, id);
            const bytes = utf8Encoder.encode(data);
            return withAllocation(k, bytes.byteLength, ptr => {
                new Uint8Array(k.memory.buffer, ptr, bytes.length).set(bytes);
                return k.dm_sculpt_layer_add(scene, id, ptr, bytes.length);
            });
        }
        case "layerStrength":
            k.dm_sculpt_layer_record_active(scene, id);
            k.dm_sculpt_layer_set_strength(scene, id, first, second);
            return k.dm_sculpt_layer_evaluate(scene, id);
        case "layerMuted":
            k.dm_sculpt_layer_set_muted(scene, id, first, second);
            return k.dm_sculpt_layer_evaluate(scene, id);
        case "mergeLayer": return k.dm_sculpt_layer_merge_down(scene, id, first);
        case "bakeLayers": return k.dm_sculpt_layer_bake_all(scene, id);
        case "removeLayer": return k.dm_sculpt_layer_remove(scene, id, first);
        case "moveLayer": return k.dm_sculpt_layer_move(scene, id, first, second);
        case "activeLayer": return k.dm_sculpt_layer_set_active(scene, id, first);
        default: throw Error("Unknown mesh tool");
    }
}
