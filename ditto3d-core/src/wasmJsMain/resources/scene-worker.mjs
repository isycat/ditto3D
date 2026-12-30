import { sceneInput } from "./scene-input.mjs";
import { sceneMenu } from "./scene-menu.mjs";
import { hiddenBacks, materialNames, meshIds, readClips, readProject, readSceneFile, withAllocation, writeProject, writeSceneFile } from "./scene-files.mjs";
import { surfaceTriangles } from "./surface-runs.mjs";
import { meshTool } from "./mesh-tools.mjs";
import { paintCommand, withPaint, releasePaint, remeshWithPaint, applyModifiersWithPaint, displaceByPaint } from "./scene-paint.mjs";
// The worker owns every scene pointer. Only snapshots cross the worker boundary.
const ready = (async () => {
    const response = await fetch(new URL("dittomesh_wasm.wasm", import.meta.url));
    if (!response.ok) throw Error(response.statusText);
    const {
        instance
    } = await WebAssembly.instantiateStreaming(response);
    return instance.exports;
})();
let scene;
const rigs = new Map();

// Only send deltas against a snapshot actually accepted by this viewport. A discarded
// async reply, a new surface or a topology change must re-establish both buffers.
const surfaces = new Map();
let nextVersion = 0;
const maxRanges = 512;
const SCENE_SCRATCH_BYTES = 80 + maxRanges * 8;
const sceneScratchByKernel = new WeakMap();
const utf8Decoder = new TextDecoder();
const utf8Encoder = new TextEncoder();

function sceneScratch(k) {
    let ptr = sceneScratchByKernel.get(k);
    if (!ptr) {
        ptr = k.dm_wasm_alloc(SCENE_SCRATCH_BYTES) >>> 0;
        if (!ptr) throw Error("Kernel allocation failed");
        sceneScratchByKernel.set(k, ptr);
    }
    return ptr;
}

function popcount32(x) {
    x -= (x >>> 1) & 0x55555555;
    x = (x & 0x33333333) + ((x >>> 2) & 0x33333333);
    return (((x + (x >>> 4)) & 0x0f0f0f0f) * 0x01010101) >>> 24;
}

function countBits(words, limit) {
    const full = limit >>> 5;
    let total = 0;
    for (let w = 0; w < full; w++) {
        const v = words[w];
        if (v) total += popcount32(v);
    }
    const rem = limit & 31;
    if (rem && full < words.length) {
        const v = words[full] & ((1 << rem) - 1);
        if (v) total += popcount32(v);
    }
    return total;
}

function snapshot(k, id, accepted = 0) {
    const key = BigInt(id);
    const ptr = sceneScratch(k);
    if (!k.dm_mesh_sync_surface_render_view(scene, key, ptr)) throw Error("Invalid mesh");
    const ranges = k.dm_mesh_surface_consume_dirty_ranges(scene, key, ptr + 80, maxRanges);
    const memory = k.memory.buffer;
    const view = new DataView(memory, ptr, 80);
    const previous = surfaces.get(key);
    const version = ++nextVersion;
    const topology = view.getBigUint64(64, true);
    const vertices = view.getUint32(12, true);
    const triangles = view.getUint32(16, true);
    surfaces.set(key, {version, topology, vertices, triangles});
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
        return {id: key, version, patches};
    }
    const copy = (offset, size) => new Uint8Array(memory, view.getUint32(offset, true), size).slice()
    .buffer;
    return {
        id: key, version,
        vertices: copy(0, view.getUint32(12, true) * 48),
        ...surfaceTriangles(memory, view),
    };
}

function surfaceSnapshot(k, id, accepted = 0) {
    return { ...snapshot(k, id, accepted), points: new ArrayBuffer(0), seams: new ArrayBuffer(0) };
}

function summary(k, id) {
    // wasm32 DmSurfaceRenderView (80 bytes including alignment) followed by DmEditOverlayView.
    const surface = sceneScratch(k);
    const edit = surface + 80;
    if (!k.dm_mesh_sync_surface_render_view(scene, id, surface) || !k.dm_mesh_sync_edit_overlay(scene, id, edit))
        throw Error("Invalid mesh");
    const view = new DataView(k.memory.buffer);
    const f32 = at => view.getFloat32(surface + at, true);
    return {
        vertexCount: view.getUint32(edit + 48, true) || view.getUint32(surface + 12, true),
        triangleCount: view.getUint32(surface + 16, true), edgeCount: view.getUint32(edit + 8, true),
        minX: f32(28), minY: f32(32), minZ: f32(36),
        maxX: f32(40), maxY: f32(44), maxZ: f32(48),
        materials: materialNames(k, scene, id), hidesBacks: hiddenBacks(k, scene, id),
    };
}

function ingestCad(k, { bodyId, positions, normals, indices, faces }) {
    if (!positions.length || positions.length % 3 || (normals && normals.length !== positions.length) ||
        !indices.length || indices.length !== 3 * faces.length) throw Error("Invalid CAD tessellation");
    const arrays = [positions, normals, indices, faces];
    return withAllocation(k, arrays.reduce((size, array) => size + (array?.byteLength || 0), 0), ptr => {
        let next = ptr;
        const [p, n, i, f] = arrays.map(array => {
            if (!array) return 0;
            const start = next;
            new Uint8Array(k.memory.buffer, start, array.byteLength).set(new Uint8Array(array.buffer, array.byteOffset, array.byteLength));
            next += array.byteLength;
            return start;
        });
        const id = k.dm_cad_ingest_tessellation(scene, bodyId, p, n, positions.length / 3, i, f, faces.length);
        if (!id) throw Error("Invalid CAD tessellation");
        return id.toString();
    });
}

function meshOperation(k, { op, id, parameters, sets = [] }) {
    switch (op) {
        case "subdivide": return withAllocation(k, 16, ptr => k.dm_edit_subdivide_catmull_clark(ptr, scene, id, ...parameters));
        case "solidify": return withAllocation(k, 16, ptr => k.dm_edit_solidify(ptr, scene, id, ...parameters));
        case "mirror": return withAllocation(k, 16, ptr => k.dm_edit_mirror(ptr, scene, id, ...parameters));
        case "smooth": return k.dm_edit_smooth_vertices(scene, id, ...parameters);
        case "decimate": return withAllocation(k, 16, ptr => k.dm_mesh_decimate_qem(ptr, scene, id, ...parameters));
        case "remesh": return remeshWithPaint(k, scene, id, sets, ...parameters);
        case "displace": return displaceByPaint(k, scene, id, sets, ...parameters);
        case "beginEdit": return k.dm_mesh_begin_edit(scene, id);
        case "endEdit": return k.dm_mesh_end_edit(scene, id);
        case "historyPosition": return Number(k.dm_mesh_history_position(scene, id));
        case "seekHistory": return k.dm_mesh_seek_history(scene, id, BigInt(parameters[0]));
        case "cancelHistory": return k.dm_mesh_cancel_history(scene, id, BigInt(parameters[0]));
        case "transform": return withAllocation(k, 64, ptr => {
            const [wholeMesh, drag, ...matrix] = parameters;
            new Float32Array(k.memory.buffer, ptr, 16).set(matrix);
            if (wholeMesh) {
                for (const domain of [0, 1, 2]) k.dm_edit_clear_selection(scene, id, domain);
            } else {
                k.dm_mesh_set_mode(scene, id, 1);
            }
            if (drag) {
                k.dm_edit_begin_transform(scene, id);
                k.dm_edit_update_transform(scene, id, ptr);
                return k.dm_edit_end_transform(scene, id);
            }
            return k.dm_edit_transform_mat4(scene, id, ptr);
        });
        case "setMode": return k.dm_mesh_set_mode(scene, id, ...parameters);
        case "selectAll": return k.dm_edit_select_all(scene, id, ...parameters);
        case "translate": return k.dm_edit_translate_selected(scene, id, ...parameters);
        case "clear": return k.dm_edit_clear_selection(scene, id, ...parameters);
        case "convert": return k.dm_select_convert(scene, id, ...parameters, 0);
        case "weightPreview": return k.dm_weight_preview_to_color0(scene, id, ...parameters);
        case "visible": return k.dm_mesh_set_visible(scene, id, ...parameters);
        case "materialHidesBacks": return k.dm_mesh_set_material_hides_backs(scene, id, ...parameters);
        case "autoSeams": return k.dm_uv_auto_seams(scene, id, ...parameters);
        case "markSelectedSeams": return k.dm_uv_mark_selected_seams(scene, id, ...parameters);
        case "unwrapSlim": return k.dm_uv_unwrap_slim(scene, id, ...parameters);
        case "unwrapPelt": return k.dm_uv_unwrap_pelt(scene, id, ...parameters);
        case "unwrapLscm": return k.dm_uv_unwrap_lscm(scene, id, ...parameters);
        case "projectBox": return k.dm_uv_project_box(scene, id, ...parameters);
        case "projectCylindrical": return k.dm_uv_project_cylindrical(scene, id, ...parameters);
        case "projectSpherical": return k.dm_uv_project_spherical(scene, id, ...parameters);
        case "resetUvs": return k.dm_uv_reset(scene, id, ...parameters);
        case "orientSelected": return k.dm_uv_orient_selected(scene, id, ...parameters);
        case "averageIslandsScale": return k.dm_uv_average_islands_scale(scene, id, ...parameters);
        case "relaxUvs": return k.dm_uv_relax(scene, id, ...parameters);
        case "packUdim": return k.dm_uv_pack_udim(scene, id, ...parameters);
        case "selectIslandAt": return k.dm_uv_select_island_elements(scene, id, ...parameters);
        case "selectBox": return k.dm_uv_select_elements_box(scene, id, ...parameters);
        case "transformSelected": return k.dm_uv_transform_selected(scene, id, ...parameters);
        case "sculptDab": return k.dm_uv_sculpt_dab(scene, id, ...parameters);
        case "smartProject": return k.dm_uv_smart_project(scene, id, ...parameters);
        case "modifierSetSlot": {
            const [idx, kind, enabled, ...p] = parameters;
            const slotIdx = idx < 0 ? 0xffffffff : (idx >>> 0);
            return k.dm_modifier_set_slot(
                scene, id, slotIdx, kind >>> 0, enabled ? 1 : 0,
                p[0] ?? 0, p[1] ?? 0, p[2] ?? 0, p[3] ?? 0, p[4] ?? 0, p[5] ?? 0, p[6] ?? 0, p[7] ?? 0,
            );
        }
        case "modifierSetEnabled": return k.dm_modifier_set_enabled(scene, id, parameters[0] >>> 0, parameters[1] ? 1 : 0);
        case "modifierMove": return k.dm_modifier_move(scene, id, parameters[0] >>> 0, parameters[1] >>> 0);
        case "modifierRemove": return k.dm_modifier_remove(scene, id, parameters[0] >>> 0);
        case "modifierClear": return k.dm_modifier_clear(scene, id);
        case "modifierApplyAt": return withAllocation(k, 16, ptr => k.dm_modifier_apply_at(ptr, scene, id, parameters[0] >>> 0));
        case "modifierApplyPainted": return applyModifiersWithPaint(k, scene, id, sets, parameters[0] >>> 0);
        case "modifierApplyAll": return withAllocation(k, 16, ptr => k.dm_modifier_apply_all(ptr, scene, id));
        default: throw Error("Unknown mesh operation");
    }
}

/** Asks `read` how many lines there are, and then for the lines. */
function readLines(k, floatsPerLine, read) {
    const count = read(0, 0) >>> 0;
    if (!count) return new Float32Array(0);
    const floats = count * floatsPerLine;
    return withAllocation(k, floats * 4, ptr => {
        read(ptr, count);
        return new Float32Array(k.memory.buffer, ptr, floats).slice();
    });
}

function execute(k, op, bytes) {
    scene ??= k.dm_scene_create();
    switch (op) {
        case "sceneMenu": return String(sceneMenu(k, scene, bytes));
        case "input": return sceneInput(k, scene, bytes, (id, accepted) => surfaceSnapshot(k, id, accepted));
        case "meshTool": return meshTool(k, scene, bytes);
        case "assignFaceGroup": return withAllocation(k, 4, ptr => {
            const count = k.dm_mesh_assign_face_group_from_selection(scene, bytes.id, bytes.group, ptr);
            return [new DataView(k.memory.buffer).getInt32(ptr, true), count];
        });
        case "rigCommand": {
            const {op, skeletonId, meshId, args} = bytes;
            let rig = rigs.get(skeletonId);
            if (op === "adopt") {
                rigs.set(skeletonId, args[0]);
                return true;
            }
            if (op === "add" && !rig) {
                rig = k.dm_skeleton_create();
                if (!rig) throw Error("Could not allocate skeleton");
                rigs.set(skeletonId, rig);
            }
            switch (op) {
                case "add": return k.dm_skeleton_add_bone(rig, ...args);
                case "duplicate": {
                    const copy = k.dm_skeleton_duplicate(rig) >>> 0;
                    if (!copy) throw Error("Could not copy the skeleton");
                    rigs.set(BigInt(args[0]), copy);
                    return true;
                }
                case "bind": return Boolean(rig && k.dm_skeleton_compute_heat_weights(rig, scene, meshId, 6)
                    && k.dm_skeleton_evaluate_and_skin(rig, scene, meshId, 1));
                case "subdiv-bone": return rig && k.dm_skeleton_subdivide_bone(rig, args[0], 1);
                case "sym-x": return rig && k.dm_skeleton_symmetrize_x(rig);
                case "recalc-roll": return rig && k.dm_skeleton_recalculate_roll(rig, 0, 0, 1, 0);
                case "place": return rig && k.dm_skeleton_place_bone(rig, ...args);
                case "transform":
                case "transform-skin": return withAllocation(k, 64, ptr => {
                    new Float32Array(k.memory.buffer, ptr, 16).set(args);
                    return op === "transform" ? rig && k.dm_skeleton_transform(rig, ptr) : k.dm_skin_transform(scene, meshId, ptr);
                });
                case "name": {
                    const name = Uint8Array.from(args.slice(1));
                    return rig && withAllocation(k, name.length + 1, ptr => {
                        new Uint8Array(k.memory.buffer, ptr, name.length).set(name);
                        return k.dm_skeleton_set_bone_name(rig, args[0], ptr, name.length);
                    });
                }
                case "position": return rig ? Number(k.dm_skeleton_history_position(rig)) : 0;
                case "seek": return rig && k.dm_skeleton_seek_history(rig, BigInt(args[0]));
                case "skin": return rig && k.dm_skeleton_evaluate_and_skin(rig, scene, meshId, 1);
                case "rest-mesh": return k.dm_skin_capture_rest_pose(scene, meshId);
                case "apply-pose": return rig && k.dm_skeleton_apply_pose(rig);
                case "retire-bone": return rig && k.dm_skeleton_retire_bone(rig, args[0]);
                case "env-weights": return rig && k.dm_skeleton_compute_envelope_weights(rig, scene, meshId);
                case "pose":
                    return rig && k.dm_skeleton_set_pose_trs(rig, args[0], 0, 0, 0, ...args.slice(1), 1, 1, 1)
                        && k.dm_skeleton_evaluate_and_skin(rig, scene, meshId, 1);
                case "world": {
                    const count = rig ? k.dm_skeleton_bone_count(rig) : 0;
                    if (!count) return [];
                    return withAllocation(k, count * 28, ptr => {
                        const written = k.dm_skeleton_eval_world_bones(rig, ptr, ptr + count * 12, count);
                        if (written !== count) throw Error("Skeleton changed during evaluation");
                        k.dm_skeleton_get_rolls(rig, ptr + count * 24, count);
                        return Array.from(new Float32Array(k.memory.buffer, ptr, count * 7));
                    });
                }
                case "clips": return rig ? readClips(k, rig).flat() : [];
                case "dab":
                    k.dm_weight_paint_dab(scene, meshId, ...args);
                    return k.dm_weight_preview_to_color0(scene, meshId, args[6]);
                default: throw Error("Unknown rig command");
            }
        }
        case "ingestCad":
            return ingestCad(k, bytes);
        case "primitive": {
            const id = bytes.symbol.startsWith("nodes:")
                ? evaluateNodes(k, bytes.symbol.slice(6))
                : k["dm_mesh_create_" + bytes.symbol](scene, ...bytes.parameters);
            if (!id) throw Error("Kernel rejected primitive");
            return id.toString();
        }
        case "evalGeoGraph": {
            const { targetId, kinds, in0s, in1s, params, outputIdx } = bytes;
            const totalBytes = kinds.byteLength + in0s.byteLength + in1s.byteLength + params.byteLength;
            const id = withAllocation(k, totalBytes, ptr => {
                let p = ptr;
                const kp = p; new Uint8Array(k.memory.buffer, kp, kinds.byteLength).set(new Uint8Array(kinds.buffer, kinds.byteOffset, kinds.byteLength)); p += kinds.byteLength;
                const i0p = p; new Uint8Array(k.memory.buffer, i0p, in0s.byteLength).set(new Uint8Array(in0s.buffer, in0s.byteOffset, in0s.byteLength)); p += in0s.byteLength;
                const i1p = p; new Uint8Array(k.memory.buffer, i1p, in1s.byteLength).set(new Uint8Array(in1s.buffer, in1s.byteOffset, in1s.byteLength)); p += in1s.byteLength;
                const pp = p; new Uint8Array(k.memory.buffer, pp, params.byteLength).set(new Uint8Array(params.buffer, params.byteOffset, params.byteLength));
                return k.dm_geo_graph_eval_bytecode(scene, targetId, kinds.length, kp, i0p, i1p, pp, outputIdx >>> 0);
            });
            if (!id) throw Error("Geometry graph evaluation failed");
            return id.toString();
        }
        case "surfaceSnapshot":
            return surfaceSnapshot(k, bytes.id ?? bytes, bytes.version);
        case "editSnapshot":
            return { ...snapshot(k, bytes.id, bytes.version), ...overlays(k, bytes.id, bytes.op) };
        case "snapshot":
            return { ...snapshot(k, bytes), ...overlays(k, bytes) };
        case "faceGroupFill":
            return faceGroupFill(k, bytes);
        case "summary":
            return summary(k, bytes);
        case "uvOverlay":
            return withAllocation(k, 16, ptr => {
                if (!k.dm_mesh_sync_uv_overlay(scene, bytes, ptr)) throw Error("Invalid UV mesh");
                const view = new DataView(k.memory.buffer, ptr, 16);
                const count = view.getUint32(8, true);
                return {
                    pairs: new Float32Array(k.memory.buffer, view.getUint32(0, true), count * 4).slice(),
                    flags: new Uint8Array(k.memory.buffer, view.getUint32(4, true), count).slice(),
                };
            });
        case "duplicate": {
            const id = k.dm_scene_duplicate_mesh(scene, bytes);
            if (!id) throw Error("Could not duplicate mesh");
            return id.toString();
        }
        case "faceGroups": {
            const count = k.dm_mesh_list_face_groups(scene, bytes, 0, 0, 0);
            if (!count) return [];
            return withAllocation(k, count * 8, ids => {
                const counts = ids + count * 4;
                k.dm_mesh_list_face_groups(scene, bytes, ids, counts, count);
                const view = new DataView(k.memory.buffer);
                return Array.from({length: count}, (_, i) =>
                    [view.getInt32(ids + 4*i, true), view.getUint32(counts + 4*i, true)]).flat();
            });
        }
        case "meshOperation":
            return meshOperation(k, bytes);
        case "enforceSelectionInvariant": {
            if (typeof k.dm_scene_enforce_selection_invariant !== "function") return 0;
            const ids = bytes.allowedIds ?? [];
            const domain = bytes.allowedDomain | 0;
            if (!ids.length) return k.dm_scene_enforce_selection_invariant(scene, 0, 0, domain);
            return withAllocation(k, ids.length * 8, ptr => {
                const arr = new BigUint64Array(k.memory.buffer, ptr, ids.length);
                for (let i = 0; i < ids.length; i++) arr[i] = BigInt(ids[i]);
                return k.dm_scene_enforce_selection_invariant(scene, ptr, ids.length, domain);
            });
        }
        case "remove":
            surfaces.delete(BigInt(bytes));
            releasePaint(k, bytes);
            return k.dm_scene_remove_mesh(scene, bytes);
        case "paintCommand":
            return paintCommand(k, scene, bytes);
        case "raycast": {
            const ptr = sceneScratch(k);
            k.dm_scene_raycast(ptr, scene, ...bytes);
            const view = new DataView(k.memory.buffer, ptr, 56);
            if (!view.getUint32(28, true)) return null;
            return {
                meshId: view.getBigUint64(0, true).toString(),
                t: view.getFloat32(8, true),
                triIndex: view.getUint32(20, true), faceIndex: view.getUint32(24, true),
                posX: view.getFloat32(32, true), posY: view.getFloat32(36, true), posZ: view.getFloat32(40, true),
                normX: view.getFloat32(44, true), normY: view.getFloat32(48, true), normZ: view.getFloat32(52, true)
            };
        }
        case "raycastAll": {
            const [ray, most] = [bytes.slice(0, 7).map(Number), Number(bytes[7])];
            return withAllocation(k, 12 * most, ids => {
                const depths = ids + 8 * most;
                const count = k.dm_scene_raycast_all(scene, ...ray, ids, depths, most);
                const view = new DataView(k.memory.buffer);
                return Array.from({ length: count }, (_, i) =>
                    [view.getBigUint64(ids + 8 * i, true).toString(), String(view.getFloat32(depths + 4 * i, true))]).flat();
            });
        }
        case "export": {
            const skeleton = bytes.skeletonId == null ? 0 : rigs.get(BigInt(bytes.skeletonId)) ?? 0;
            return withPaint(k, bytes.sets ?? [], (...stacks) => writeSceneFile(k, scene, skeleton, bytes.id, bytes.format, stacks, bytes));
        }
        case "projectMeshIds": return meshIds(k, scene).map(String);
        case "materialNames": return materialNames(k, scene, bytes);
        case "exportProject": {
            const [names, meshes, skeletons] = bytes;
            for (let i = 0; i < names.length; i += 2) {
                const name = utf8Encoder.encode(names[i + 1]);
                withAllocation(k, name.length + 1, ptr => {
                    new Uint8Array(k.memory.buffer, ptr, name.length).set(name);
                    if (!k.dm_mesh_set_name(scene, BigInt(names[i]), ptr, name.length)) throw Error("Could not save mesh name");
                });
            }
            const used = skeletons.map(id => rigs.get(BigInt(id)));
            if (!used.every(Boolean)) throw Error("Missing skeleton");
            return writeProject(k, scene, meshes.map(BigInt), used);
        }
        case "readProject": return readProject(k, scene, bytes);
        case "readSceneFile":
            return readSceneFile(k, scene, bytes.extension, bytes.contents);
        case "sculptLayers": {
            const id = BigInt(bytes[0]);
            const out = [String(k.dm_sculpt_layer_active(scene, id))];
            withAllocation(k, 264, ptr => {
                for (let i = 0; i < k.dm_sculpt_layer_count(scene, id); i++) {
                    if (!k.dm_sculpt_layer_get(scene, id, i, ptr, ptr + 4)) throw Error("Invalid sculpt layer");
                    const length = k.dm_sculpt_layer_name(scene, id, i, ptr + 8, 256);
                    const name = utf8Decoder.decode(new Uint8Array(k.memory.buffer, ptr + 8, length)).replace(/\0+$/, "");
                    const view = new DataView(k.memory.buffer);
                    out.push(name, String(view.getFloat32(ptr, true)), String(view.getUint32(ptr + 4, true)));
                }
            });
            return out;
        }
        case "setTriangleColors": {
            const {id, colors} = bytes;
            return withAllocation(k, Math.max(1, colors.length * 48), ptr => {
                const corners = new Float32Array(k.memory.buffer, ptr, colors.length * 12);
                const inv255 = 1 / 255;
                for (let triangle = 0; triangle < colors.length; triangle++) {
                    const color = colors[triangle];
                    const rgb = color < 0 ? 0xffffff : color;
                    const r = ((rgb >> 16) & 255) * inv255;
                    const g = ((rgb >> 8) & 255) * inv255;
                    const b = (rgb & 255) * inv255;
                    const base = triangle * 12;
                    corners[base] = r; corners[base + 1] = g; corners[base + 2] = b; corners[base + 3] = 1;
                    corners[base + 4] = r; corners[base + 5] = g; corners[base + 6] = b; corners[base + 7] = 1;
                    corners[base + 8] = r; corners[base + 9] = g; corners[base + 10] = b; corners[base + 11] = 1;
                }
                return Boolean(k.dm_mesh_set_corner_colors(scene, id, ptr, colors.length * 3));
            });
        }
        case "multiresInfo": {
            const id = BigInt(bytes[0]);
            return [k.dm_multires_level_count(scene, id), k.dm_multires_active_level(scene, id)];
        }
        case "multiresOp": {
            const id = BigInt(bytes[0]), op = bytes[1];
            if (op === "add") return k.dm_multires_add_level(scene, id);
            if (op === "switch") return k.dm_multires_switch_level(scene, id, Number(bytes[2]));
            if (op === "conform") return k.dm_multires_conform_base(scene, id);
            if (op === "apply") return k.dm_multires_apply_base(scene, id);
            if (op === "rebuild") return k.dm_multires_rebuild_subdivisions(scene, id, Number(bytes[2]));
            return 0;
        }
        case "sculptMeshFilter":
            return k.dm_sculpt_mesh_filter(scene, BigInt(bytes[0]), Number(bytes[1]), Number(bytes[2]), Number(bytes[3]));
        case "sculptSetAutoMask":
            return typeof k.dm_sculpt_set_auto_mask === "function"
                ? k.dm_sculpt_set_auto_mask(scene, BigInt(bytes[0]), Number(bytes[1]))
                : 0;
        case "sculptGetAutoMask":
            return typeof k.dm_sculpt_get_auto_mask === "function"
                ? k.dm_sculpt_get_auto_mask(scene, BigInt(bytes[0]))
                : 0;
        case "sculptClothFilter":
            return typeof k.dm_sculpt_cloth_step === "function"
                ? k.dm_sculpt_cloth_step(scene, BigInt(bytes[0]), Number(bytes[1]), 0, 0, 0, 0, -1, 0, 0, Number(bytes[2]), Number(bytes[3]))
                : 0;
        case "sculptColorFilter":
            return typeof k.dm_sculpt_color_filter === "function"
                ? k.dm_sculpt_color_filter(
                    scene, BigInt(bytes[0]), Number(bytes[1]),
                    Number(bytes[2]), Number(bytes[3]), Number(bytes[4]), Number(bytes[5]), Number(bytes[6]),
                )
                : 0;
        case "meshTransferData":
            return typeof k.dm_mesh_transfer_data === "function"
                ? k.dm_mesh_transfer_data(scene, BigInt(bytes[0]), BigInt(bytes[1]), Number(bytes[2]), Number(bytes[3]))
                : 0;
        case "retopoCreateEmpty":
            return typeof k.dm_scene_create_empty_mesh === "function"
                ? Number(k.dm_scene_create_empty_mesh(scene))
                : 0;
        case "retopoSnapPoint":
            if (typeof k.dm_retopo_snap_point !== "function") return [];
            return withAllocation(k, 24, ptr => {
                const ok = k.dm_retopo_snap_point(
                    scene, BigInt(bytes[0]), Number(bytes[1]), Number(bytes[2]), Number(bytes[3]), Number(bytes[4]), ptr,
                );
                if (!ok) return [];
                const view = new DataView(k.memory.buffer);
                return [0, 4, 8, 12, 16, 20].map(off => String(view.getFloat32(ptr + off, true)));
            });
        case "retopoAddQuad":
            if (typeof k.dm_retopo_add_quad !== "function") return 0;
            return withAllocation(k, 64, ptr => {
                const cornersPtr = ptr + 16;
                const view = new DataView(k.memory.buffer);
                for (let i = 0; i < 12; i++) view.setFloat32(cornersPtr + i * 4, Number(bytes[2 + i]), true);
                k.dm_retopo_add_quad(
                    ptr, scene, BigInt(bytes[0]), BigInt(bytes[1]), cornersPtr, Number(bytes[14]), Number(bytes[15]),
                );
                return new DataView(k.memory.buffer).getUint32(ptr + 8, true);
            });
        case "retopoExtrudeEdge":
            if (typeof k.dm_retopo_extrude_edge !== "function") return 0;
            return withAllocation(k, 16, ptr => {
                k.dm_retopo_extrude_edge(
                    ptr, scene, BigInt(bytes[0]), BigInt(bytes[1]),
                    Number(bytes[2]), Number(bytes[3]), Number(bytes[4]), Number(bytes[5]), Number(bytes[6]),
                );
                return new DataView(k.memory.buffer).getUint32(ptr + 8, true);
            });
        case "retopoSnapRelax":
            return typeof k.dm_retopo_snap_relax === "function"
                ? k.dm_retopo_snap_relax(
                    scene, BigInt(bytes[0]), BigInt(bytes[1]),
                    Number(bytes[2]), Number(bytes[3]), Number(bytes[4]) >>> 0, Number(bytes[5]) ? 1 : 0,
                )
                : 0;
        case "modelingLoopCutMulti":
            if (typeof k.dm_edit_loop_cut_multi !== "function") return 0;
            return withAllocation(k, 16, ptr => {
                k.dm_edit_loop_cut_multi(ptr, scene, BigInt(bytes[0]), Number(bytes[1]) >>> 0, Number(bytes[2]) >>> 0, Number(bytes[3]));
                return new DataView(k.memory.buffer).getUint32(ptr + 8, true);
            });
        case "modelingEdgeSlide":
            return typeof k.dm_edit_edge_slide === "function"
                ? k.dm_edit_edge_slide(scene, BigInt(bytes[0]), Number(bytes[1]), Number(bytes[2]) ? 1 : 0, Number(bytes[3]) ? 1 : 0)
                : 0;
        case "modelingVertexSlide":
            return typeof k.dm_edit_vertex_slide === "function"
                ? k.dm_edit_vertex_slide(
                    scene, BigInt(bytes[0]), Number(bytes[1]),
                    Number(bytes[2]), Number(bytes[3]), Number(bytes[4]), Number(bytes[5]) ? 1 : 0,
                )
                : 0;
        case "modelingLoopCutLines":
            return readLines(k, 6, (out, max) => k.dm_preview_loop_cut(
                scene, BigInt(bytes[0]), Number(bytes[1]) >>> 0, Number(bytes[2]) >>> 0, Number(bytes[3]), out, max,
            ));
        case "modelingEdgeSlideLines":
            return readLines(k, 12, (out, max) => k.dm_preview_edge_slide(
                scene, BigInt(bytes[0]), Number(bytes[1]), Number(bytes[2]), Number(bytes[3]), out, max,
            ));
        case "modelingVertexSlideLines":
            return readLines(k, 12, (out, max) => k.dm_preview_vertex_slide(
                scene, BigInt(bytes[0]), Number(bytes[1]),
                Number(bytes[2]), Number(bytes[3]), Number(bytes[4]), Number(bytes[5]), out, max,
            ));
        case "modelingKnifeCut":
            if (typeof k.dm_edit_knife_cut_polyline !== "function") return 0;
            {
                const count = Number(bytes[1]) >>> 0;
                if (count < 2) return 0;
                return withAllocation(k, 16 + count * 12, ptr => {
                    const ptsPtr = ptr + 16;
                    const view = new DataView(k.memory.buffer);
                    for (let i = 0; i < count * 3; i++) view.setFloat32(ptsPtr + i * 4, Number(bytes[5 + i]), true);
                    k.dm_edit_knife_cut_polyline(
                        ptr, scene, BigInt(bytes[0]), ptsPtr, count,
                        Number(bytes[2]), Number(bytes[3]), Number(bytes[4]),
                    );
                    return new DataView(k.memory.buffer).getUint32(ptr + 8, true);
                });
            }
        case "modelingBisectPlane":
            if (typeof k.dm_edit_bisect_plane !== "function") return 0;
            return withAllocation(k, 16, ptr => {
                k.dm_edit_bisect_plane(
                    ptr, scene, BigInt(bytes[0]),
                    Number(bytes[1]), Number(bytes[2]), Number(bytes[3]),
                    Number(bytes[4]), Number(bytes[5]), Number(bytes[6]),
                    Number(bytes[7]) ? 1 : 0, Number(bytes[8]) ? 1 : 0, Number(bytes[9]) ? 1 : 0,
                );
                return new DataView(k.memory.buffer).getUint32(ptr + 8, true);
            });
        case "modelingBridgeLoops":
            if (typeof k.dm_edit_bridge_selected_loops !== "function") return 0;
            return withAllocation(k, 16, ptr => {
                k.dm_edit_bridge_selected_loops(ptr, scene, BigInt(bytes[0]), Number(bytes[1]) >>> 0);
                return new DataView(k.memory.buffer).getUint32(ptr + 8, true);
            });
        case "modelingGridFill":
            if (typeof k.dm_edit_grid_fill !== "function") return 0;
            return withAllocation(k, 16, ptr => {
                k.dm_edit_grid_fill(ptr, scene, BigInt(bytes[0]), Number(bytes[1]) >>> 0, Number(bytes[2]) | 0);
                return new DataView(k.memory.buffer).getUint32(ptr + 8, true);
            });
        case "modelingSnapQuery":
            if (typeof k.dm_snap_query !== "function") return [];
            return withAllocation(k, 24, ptr => {
                const kind = k.dm_snap_query(
                    scene, BigInt(bytes[0]),
                    Number(bytes[1]), Number(bytes[2]), Number(bytes[3]),
                    Number(bytes[4]) >>> 0, Number(bytes[5]), ptr,
                );
                if (!kind) return [];
                const view = new DataView(k.memory.buffer);
                return [String(kind), ...[0, 4, 8, 12, 16, 20].map(off => String(view.getFloat32(ptr + off, true)))];
            });
        case "sculptLineTrim":
            if (typeof k.dm_sculpt_line_trim !== "function") return 0;
            return withAllocation(k, 16, ptr => {
                k.dm_sculpt_line_trim(
                    ptr, scene, BigInt(bytes[0]),
                    Number(bytes[1]), Number(bytes[2]), Number(bytes[3]),
                    Number(bytes[4]), Number(bytes[5]), Number(bytes[6]),
                    Number(bytes[7]) ? 1 : 0,
                );
                return new DataView(k.memory.buffer).getUint32(ptr + 12, true);
            });
        case "sculptBoxTrim":
            if (typeof k.dm_sculpt_box_trim !== "function") return 0;
            return withAllocation(k, 16, ptr => {
                k.dm_sculpt_box_trim(
                    ptr, scene, BigInt(bytes[0]),
                    Number(bytes[1]), Number(bytes[2]), Number(bytes[3]),
                    Number(bytes[4]), Number(bytes[5]), Number(bytes[6]),
                );
                return new DataView(k.memory.buffer).getUint32(ptr + 12, true);
            });
        case "sculptLassoTrim":
            if (typeof k.dm_sculpt_lasso_trim !== "function") return 0;
            {
                const count = Number(bytes[1]) >>> 0;
                if (count < 3) return 0;
                return withAllocation(k, 16 + count * 8, ptr => {
                    const polyPtr = ptr + 16;
                    const view = new DataView(k.memory.buffer);
                    for (let i = 0; i < count * 2; i++) view.setFloat32(polyPtr + i * 4, Number(bytes[9 + i]), true);
                    k.dm_sculpt_lasso_trim(
                        ptr, scene, BigInt(bytes[0]), polyPtr, count,
                        Number(bytes[2]), Number(bytes[3]), Number(bytes[4]),
                        Number(bytes[5]), Number(bytes[6]), Number(bytes[7]),
                        Number(bytes[8]) ? 1 : 0,
                    );
                    return new DataView(k.memory.buffer).getUint32(ptr + 12, true);
                });
            }
        case "sculptLineProject":
            return typeof k.dm_sculpt_line_project === "function"
                ? k.dm_sculpt_line_project(
                    scene, BigInt(bytes[0]),
                    Number(bytes[1]), Number(bytes[2]), Number(bytes[3]),
                    Number(bytes[4]), Number(bytes[5]), Number(bytes[6]),
                )
                : 0;
        case "sculptMaskExtract":
            return typeof k.dm_sculpt_mask_extract === "function"
                ? Number(k.dm_sculpt_mask_extract(scene, BigInt(bytes[0]), Number(bytes[1]), Number(bytes[2])))
                : 0;
        case "sculptMaskSlice":
            if (typeof k.dm_sculpt_mask_slice !== "function") return 0;
            return withAllocation(k, 16, ptr => {
                k.dm_sculpt_mask_slice(ptr, scene, BigInt(bytes[0]), Number(bytes[1]));
                return new DataView(k.memory.buffer).getUint32(ptr + 12, true);
            });
        case "sculptComputePivot":
            if (typeof k.dm_sculpt_compute_pivot !== "function") return [];
            return withAllocation(k, 12, ptr => {
                const ok = k.dm_sculpt_compute_pivot(
                    scene, BigInt(bytes[0]), Number(bytes[1]) >>> 0, 0xffffffff,
                    Number(bytes[2]), Number(bytes[3]), Number(bytes[4]), ptr,
                );
                if (!ok) return [];
                const view = new DataView(k.memory.buffer);
                return [0, 4, 8].map(off => String(view.getFloat32(ptr + off, true)));
            });
        case "sculptTransform":
            return typeof k.dm_sculpt_transform === "function"
                ? k.dm_sculpt_transform(
                    scene, BigInt(bytes[0]),
                    Number(bytes[1]), Number(bytes[2]), Number(bytes[3]),
                    Number(bytes[4]), Number(bytes[5]), Number(bytes[6]),
                    Number(bytes[7]), Number(bytes[8]), Number(bytes[9]), Number(bytes[10]),
                    Number(bytes[11]), Number(bytes[12]), Number(bytes[13]),
                )
                : 0;
        case "sculptDabVdm":
            return typeof k.dm_sculpt_dab_vdm_preset === "function"
                ? k.dm_sculpt_dab_vdm_preset(
                    scene, BigInt(bytes[0]), Number(bytes[1]) >>> 0,
                    Number(bytes[2]), Number(bytes[3]), Number(bytes[4]),
                    Number(bytes[5]), Number(bytes[6]), Number(bytes[7]),
                    Number(bytes[8]), Number(bytes[9]), Number(bytes[10]),
                    Number(bytes[11]), Number(bytes[12]), Number(bytes[13]),
                    Number(bytes[14]) ? 1 : 0,
                )
                : 0;
        case "sculptDabTextured":
            return typeof k.dm_sculpt_dab_textured_preset === "function"
                ? k.dm_sculpt_dab_textured_preset(
                    scene, BigInt(bytes[0]), Number(bytes[1]) >>> 0, Number(bytes[2]) >>> 0,
                    Number(bytes[3]), Number(bytes[4]), Number(bytes[5]),
                    Number(bytes[6]), Number(bytes[7]), Number(bytes[8]),
                    Number(bytes[9]), Number(bytes[10]), Number(bytes[11]),
                    Number(bytes[12]), Number(bytes[13]), Number(bytes[14]), Number(bytes[15]),
                    Number(bytes[16]) ? 1 : 0,
                )
                : 0;
        case "sculptMultiPlaneScrape":
            return typeof k.dm_sculpt_multi_plane_scrape === "function"
                ? k.dm_sculpt_multi_plane_scrape(
                    scene, BigInt(bytes[0]),
                    Number(bytes[1]), Number(bytes[2]), Number(bytes[3]),
                    Number(bytes[4]), Number(bytes[5]), Number(bytes[6]),
                    Number(bytes[7]), Number(bytes[8]), Number(bytes[9]),
                    Number(bytes[10]), Number(bytes[11]), Number(bytes[12]),
                    Number(bytes[13]) ? 1 : 0,
                )
                : 0;
        case "sculptBoundaryDeform":
            return typeof k.dm_sculpt_boundary_deform === "function"
                ? k.dm_sculpt_boundary_deform(
                    scene, BigInt(bytes[0]),
                    Number(bytes[1]), Number(bytes[2]), Number(bytes[3]),
                    Number(bytes[4]), Number(bytes[5]), Number(bytes[6]),
                    Number(bytes[7]), Number(bytes[8]), Number(bytes[9]),
                    Number(bytes[10]), Number(bytes[11]), Number(bytes[12]) >>> 0,
                )
                : 0;
        case "sculptSceneProject":
            return typeof k.dm_sculpt_scene_project === "function"
                ? k.dm_sculpt_scene_project(
                    scene, BigInt(bytes[0]), BigInt(bytes[1]),
                    Number(bytes[2]), Number(bytes[3]), Number(bytes[4]),
                    Number(bytes[5]), Number(bytes[6]), Number(bytes[7]),
                    Number(bytes[8]), Number(bytes[9]), Number(bytes[10]),
                )
                : 0;
        case "organicBezierCurve":
            if (typeof k.dm_curve_bezier_mesh !== "function") return 0;
            {
                const count = Number(bytes[1]) >>> 0;
                if (count < 2) return 0;
                return withAllocation(k, count * 20, ptr => {
                    const view = new DataView(k.memory.buffer);
                    for (let i = 0; i < count * 5; i++) view.setFloat32(ptr + i * 4, Number(bytes[8 + i]), true);
                    return Number(k.dm_curve_bezier_mesh(
                        scene, BigInt(bytes[0]), ptr, count,
                        Number(bytes[2]) ? 1 : 0, Number(bytes[3]) >>> 0,
                        Number(bytes[4]), Number(bytes[5]) >>> 0,
                        Number(bytes[6]) >>> 0, Number(bytes[7]) ? 1 : 0,
                    ));
                });
            }
        case "organicNurbsSurface":
            if (typeof k.dm_nurbs_surface_mesh !== "function") return 0;
            {
                const nu = Number(bytes[1]) >>> 0;
                const nv = Number(bytes[2]) >>> 0;
                if (nu < 2 || nv < 2) return 0;
                return withAllocation(k, nu * nv * 16, ptr => {
                    const view = new DataView(k.memory.buffer);
                    for (let i = 0; i < nu * nv * 4; i++) view.setFloat32(ptr + i * 4, Number(bytes[7 + i]), true);
                    return Number(k.dm_nurbs_surface_mesh(
                        scene, BigInt(bytes[0]), nu, nv,
                        Number(bytes[3]) >>> 0, Number(bytes[4]) >>> 0,
                        ptr, Number(bytes[5]) >>> 0, Number(bytes[6]) >>> 0,
                    ));
                });
            }
        case "organicMetaballField":
            if (typeof k.dm_metaball_field_mesh !== "function") return 0;
            {
                const count = Number(bytes[1]) >>> 0;
                if (count === 0) return 0;
                return withAllocation(k, count * 40, ptr => {
                    const view = new DataView(k.memory.buffer);
                    for (let i = 0; i < count * 10; i++) view.setFloat32(ptr + i * 4, Number(bytes[4 + i]), true);
                    return Number(k.dm_metaball_field_mesh(
                        scene, BigInt(bytes[0]), ptr, count, Number(bytes[2]), Number(bytes[3]),
                    ));
                });
            }
        case "productionAuditMesh":
            if (typeof k.dm_mesh_audit_stats !== "function") return [];
            return withAllocation(k, 48, ptr => {
                const ok = k.dm_mesh_audit_stats(scene, BigInt(bytes[0]), ptr);
                if (!ok) return [];
                const v = new DataView(k.memory.buffer);
                return [
                    String(v.getUint32(ptr, true)),
                    String(v.getUint32(ptr + 4, true)),
                    String(v.getUint32(ptr + 8, true)),
                    String(v.getUint32(ptr + 12, true)),
                    String(v.getUint32(ptr + 16, true)),
                    String(v.getUint32(ptr + 20, true)),
                    String(v.getUint32(ptr + 24, true)),
                    String(v.getUint32(ptr + 28, true)),
                    String(v.getFloat32(ptr + 32, true)),
                    String(v.getFloat32(ptr + 36, true)),
                ];
            });
        case "productionRepairManifold":
            return typeof k.dm_mesh_repair_manifold === "function"
                ? k.dm_mesh_repair_manifold(scene, BigInt(bytes[0]), Number(bytes[1]))
                : 0;
        case "productionCadProvenance":
            if (typeof k.dm_cad_provenance_of_face !== "function") return [];
            return withAllocation(k, 16, ptr => {
                k.dm_cad_provenance_of_face(ptr, scene, BigInt(bytes[0]), Number(bytes[1]) >>> 0);
                const v = new DataView(k.memory.buffer);
                return [String(v.getBigUint64(ptr, true)), String(v.getUint32(ptr + 8, true))];
            });
        case "productionCadSelect":
            return typeof k.dm_cad_select_by_face === "function"
                ? k.dm_cad_select_by_face(scene, BigInt(bytes[0]), BigInt(bytes[1]), Number(bytes[2]) >>> 0)
                : 0;
        case "productionWeightMirror":
            return typeof k.dm_weight_mirror_group === "function"
                ? k.dm_weight_mirror_group(
                    scene, BigInt(bytes[0]), Number(bytes[1]) & 0xffff, Number(bytes[2]) & 0xffff, Number(bytes[3]) ? 1 : 0,
                )
                : 0;
        case "productionWeightTransfer":
            return typeof k.dm_weight_transfer === "function"
                ? k.dm_weight_transfer(scene, BigInt(bytes[0]), BigInt(bytes[1]))
                : 0;
        case "productionWeightNormalize":
            return typeof k.dm_weight_normalize_all === "function"
                ? k.dm_weight_normalize_all(scene, BigInt(bytes[0]), Number(bytes[1]) | 0)
                : 0;
        case "productionWeightLimit":
            return typeof k.dm_weight_limit_total === "function"
                ? k.dm_weight_limit_total(scene, BigInt(bytes[0]), Number(bytes[1]) >>> 0)
                : 0;
        case "shapeKeysList": {
            const id = BigInt(bytes[0]), count = k.dm_shapekey_count(scene, id), out = [];
            if (count <= 0) return out;
            return withAllocation(k, 272, ptr => {
                const view = new DataView(k.memory.buffer);
                for (let i = 0; i < count; i++) {
                    const nlen = k.dm_shapekey_get_info(scene, id, i, ptr, ptr + 4, ptr + 8, 256);
                    if (nlen < 0) continue;
                    const name = utf8Decoder.decode(new Uint8Array(k.memory.buffer, ptr + 8, nlen));
                    out.push(name, String(view.getFloat32(ptr, true)), String(view.getUint32(ptr + 4, true)));
                }
                return out;
            });
        }
        case "shapeKeyOp": {
            const id = BigInt(bytes[0]), op = bytes[1];
            if (op === "captureBasis") return k.dm_shapekey_capture_basis(scene, id);
            if (op === "resetBasis") return k.dm_shapekey_reset_to_basis(scene, id);
            if (op === "add" || op === "bakeMix") {
                const enc = utf8Encoder.encode(bytes[2] || "Key");
                return withAllocation(k, Math.max(1, enc.length), ptr => {
                    if (enc.length > 0) new Uint8Array(k.memory.buffer, ptr, enc.length).set(enc);
                    return op === "add"
                        ? k.dm_shapekey_add_from_current(scene, id, ptr, enc.length)
                        : k.dm_shapekey_bake_mix(scene, id, ptr, enc.length);
                });
            }
            if (op === "weight") {
                const ok = k.dm_shapekey_set_weight(scene, id, Number(bytes[2]), Number(bytes[3]));
                return ok ? k.dm_shapekey_evaluate(scene, id) : 0;
            }
            if (op === "mute") return k.dm_shapekey_set_muted(scene, id, Number(bytes[2]), Number(bytes[3]));
            if (op === "remove") return k.dm_shapekey_remove(scene, id, Number(bytes[2]));
            return 0;
        }
        default:
            throw Error("Unknown scene command");
    }
}

/** The triangles of a face group with a position and a colour for each corner. The colour follows the ids of the mesh and the group. */
function faceGroupFill(k, [mesh, group, ...rgba]) {
    const id = BigInt(mesh), number = Number(group);
    const triangles = k.dm_mesh_face_group_fill(scene, id, number, 0, 0, 0) >>> 0;
    if (!triangles) return new Float32Array();
    return withAllocation(k, 16 + triangles * 84, ptr => {
        new Float32Array(k.memory.buffer, ptr, 4).set(rgba.map(Number));
        k.dm_mesh_face_group_fill(scene, id, number, ptr, ptr + 16, triangles);
        return new Float32Array(k.memory.buffer, ptr + 16, triangles * 21).slice();
    });
}

function overlays(k, id, context = "Vertex") {
    const ptr = sceneScratch(k);
    const edit = ptr + 80;
    if (!k.dm_mesh_sync_render_view(scene, id, ptr) || !k.dm_mesh_sync_edit_overlay(scene, id, edit))
        throw Error("Invalid overlay");
    const faceMap = k.dm_mesh_tri_to_face(scene, id, ptr + 136) >>> 0;
    const mem = k.memory.buffer, view = new DataView(mem);
    const word = p => view.getUint32(p, true);
    const count = word(ptr + 36);
    const ax0 = new Float32Array(mem, word(ptr), count);
    const ax1 = new Float32Array(mem, word(ptr + 4), count);
    const ax2 = new Float32Array(mem, word(ptr + 8), count);
    const vertexWords = word(edit + 20), vertexLimit = Math.min(count, vertexWords * 64);
    const vertexPtr = word(edit + 16);
    const vertexU32 = vertexWords ? new Uint32Array(mem, vertexPtr, vertexWords * 2) : null;
    const faceWords = word(edit + 24), faceLimit = faceWords * 64;
    const facePtr = word(edit + 28);
    const faceU32 = faceWords ? new Uint32Array(mem, facePtr, faceWords * 2) : null;
    const vertexSelected = i => i < vertexLimit && !!((vertexU32[i >>> 5] >>> (i & 31)) & 1);
    const faceSelected = i => i < faceLimit && !!((faceU32[i >>> 5] >>> (i & 31)) & 1);
    const selection = { vertices: 0, edges: 0, faces: 0, center: null };
    let x = 0, y = 0, z = 0, n = 0;
    function accumulate(i) {
        x += ax0[i]; y += ax1[i]; z += ax2[i]; n++;
    }
    // Match desktop's bounded idle markers and full-resolution highlighted points.
    const step = Math.max(1, Math.ceil(count / 16384));
    const isVertexCtx = context === "Vertex";
    selection.vertices = vertexU32 ? countBits(vertexU32, vertexLimit) : 0;
    const writePoint = (points, offset, i, on) => {
        const px = ax0[i], py = ax1[i], pz = ax2[i];
        const cr = on ? 1 : .68, cg = on ? .22 : .64, cb = on ? .84 : .98, ca = on ? 1 : .8, sz = on ? 9 : 5.5;
        // Six billboard quad corners: (-1,-1), (1,-1), (-1,1), (-1,1), (1,-1), (1,1).
        points[offset] = px; points[offset + 1] = py; points[offset + 2] = pz; points[offset + 3] = -1; points[offset + 4] = -1;
        points[offset + 5] = cr; points[offset + 6] = cg; points[offset + 7] = cb; points[offset + 8] = ca; points[offset + 9] = sz;
        points[offset + 10] = px; points[offset + 11] = py; points[offset + 12] = pz; points[offset + 13] = 1; points[offset + 14] = -1;
        points[offset + 15] = cr; points[offset + 16] = cg; points[offset + 17] = cb; points[offset + 18] = ca; points[offset + 19] = sz;
        points[offset + 20] = px; points[offset + 21] = py; points[offset + 22] = pz; points[offset + 23] = -1; points[offset + 24] = 1;
        points[offset + 25] = cr; points[offset + 26] = cg; points[offset + 27] = cb; points[offset + 28] = ca; points[offset + 29] = sz;
        points[offset + 30] = px; points[offset + 31] = py; points[offset + 32] = pz; points[offset + 33] = -1; points[offset + 34] = 1;
        points[offset + 35] = cr; points[offset + 36] = cg; points[offset + 37] = cb; points[offset + 38] = ca; points[offset + 39] = sz;
        points[offset + 40] = px; points[offset + 41] = py; points[offset + 42] = pz; points[offset + 43] = 1; points[offset + 44] = -1;
        points[offset + 45] = cr; points[offset + 46] = cg; points[offset + 47] = cb; points[offset + 48] = ca; points[offset + 49] = sz;
        points[offset + 50] = px; points[offset + 51] = py; points[offset + 52] = pz; points[offset + 53] = 1; points[offset + 54] = 1;
        points[offset + 55] = cr; points[offset + 56] = cg; points[offset + 57] = cb; points[offset + 58] = ca; points[offset + 59] = sz;
        return offset + 60;
    };
    let points;
    const forEachSelectedVertex = fn => {
        if (!vertexU32 || selection.vertices === 0) return;
        const totalWords = (vertexLimit + 31) >>> 5;
        for (let w = 0; w < totalWords; w++) {
            let bits = vertexU32[w];
            if (!bits) continue;
            const base = w << 5;
            while (bits) {
                const lsb = bits & -bits;
                const i = base + 31 - Math.clz32(lsb);
                if (i < vertexLimit) fn(i);
                bits ^= lsb;
            }
        }
    };
    if (!isVertexCtx) {
        points = new Float32Array(selection.vertices * 60);
        let offset = 0;
        forEachSelectedVertex(i => { offset = writePoint(points, offset, i, true); });
    } else if (selection.vertices === 0) {
        const markers = count ? Math.floor((count - 1) / step) + 1 : 0;
        points = new Float32Array(markers * 60);
        let offset = 0;
        for (let i = 0; i < count; i += step) offset = writePoint(points, offset, i, false);
    } else {
        let idleMarkers = 0;
        for (let i = 0; i < count; i += step) {
            if (!vertexSelected(i)) idleMarkers++;
        }
        points = new Float32Array((idleMarkers + selection.vertices) * 60);
        let offset = 0;
        for (let i = 0; i < count; i += step) {
            if (!vertexSelected(i)) offset = writePoint(points, offset, i, false);
        }
        forEachSelectedVertex(i => {
            accumulate(i);
            offset = writePoint(points, offset, i, true);
        });
    }
    const edges = word(edit + 8), flags = new Uint8Array(mem, word(edit + 4), edges);
    const pairs = new Uint32Array(mem, word(edit), 2 * edges);
    const isEdgeCtx = context === "Edge";
    let edgeLines = 0;
    for (let i = 0; i < edges; i++) {
        const fl = flags[i];
        if (fl & 1) {
            selection.edges++;
            if (isEdgeCtx) { accumulate(pairs[2 * i]); accumulate(pairs[2 * i + 1]); }
            edgeLines++;
        } else if (fl & 18) edgeLines++;
    }
    const faceCount = word(edit + 52);
    selection.faces = faceU32 ? countBits(faceU32, Math.min(faceCount, faceLimit)) : 0;
    let boundary = null;
    if (selection.faces && context === "Face") {
        const triangles = word(ptr + 40);
        const indices = new Uint32Array(mem, word(ptr + 24), 3 * triangles);
        const faceMapLen = faceMap ? word(ptr + 136) : 0;
        const faceMapArr = faceMapLen ? new Uint32Array(mem, faceMap, faceMapLen) : null;
        boundary = new Set();
        for (let t = 0; t < triangles; t++) {
            const f = faceMapArr && t < faceMapLen ? faceMapArr[t] : t;
            if (!faceSelected(f)) continue;
            const tb = t * 3;
            const v0 = indices[tb], v1 = indices[tb + 1], v2 = indices[tb + 2];
            accumulate(v0); accumulate(v1); accumulate(v2);
            const k0 = (v0 < v1 ? v0 * count + v1 : v1 * count + v0);
            if (!boundary.delete(k0)) boundary.add(k0);
            const k1 = (v1 < v2 ? v1 * count + v2 : v2 * count + v1);
            if (!boundary.delete(k1)) boundary.add(k1);
            const k2 = (v2 < v0 ? v2 * count + v0 : v0 * count + v2);
            if (!boundary.delete(k2)) boundary.add(k2);
        }
    }
    const seams = new Float32Array((edgeLines + (boundary ? boundary.size : 0)) * 14);
    let lineOff = 0;
    const pushLine = (a, b, r, g, bl, al) => {
        seams[lineOff] = ax0[a]; seams[lineOff + 1] = ax1[a]; seams[lineOff + 2] = ax2[a];
        seams[lineOff + 3] = r; seams[lineOff + 4] = g; seams[lineOff + 5] = bl; seams[lineOff + 6] = al;
        seams[lineOff + 7] = ax0[b]; seams[lineOff + 8] = ax1[b]; seams[lineOff + 9] = ax2[b];
        seams[lineOff + 10] = r; seams[lineOff + 11] = g; seams[lineOff + 12] = bl; seams[lineOff + 13] = al;
        lineOff += 14;
    };
    if (edgeLines) {
        for (let i = 0; i < edges; i++) {
            const fl = flags[i];
            if (fl & 1) pushLine(pairs[2 * i], pairs[2 * i + 1], 1, .22, .84, 1);
            else if (fl & 18) {
                const a = pairs[2 * i], b = pairs[2 * i + 1];
                if (fl & 2) pushLine(a, b, 1, .22, .22, 1);
                else pushLine(a, b, 1, .56, .22, .92);
            }
        }
    }
    if (boundary) {
        for (const key of boundary) {
            const a = Math.floor(key / count);
            const b = key - a * count;
            pushLine(a, b, 1, .22, .84, 1);
        }
    }
    if (n) selection.center = {x:x/n, y:y/n, z:z/n};
    return {points: points.buffer, seams: seams.buffer, selection};
}

async function fitConstruction(k, { id, context, kind }) {
    const { fitConstructionSelection } = await import("./dittomat-worker.mjs");
    return withAllocation(k, 140, ptr => {
        if (!k.dm_mesh_sync_render_view(scene, id, ptr) || !k.dm_mesh_sync_edit_overlay(scene, id, ptr + 80)) {
            throw Error("Invalid construction mesh");
        }
        const faces = k.dm_mesh_tri_to_face(scene, id, ptr + 136) >>> 0;
        return fitConstructionSelection(k.memory, ptr, faces, context, kind);
    });
}

const handleRequest = async ({
    data: {
        request,
        op,
        bytes
    }
}) => {
    try {
        const k = await ready;
        const mesh = op === "fitConstruction" ? await fitConstruction(k, bytes) : execute(k, op, bytes);
        const buffers = mesh?.pairs && mesh?.flags ? [mesh.pairs.buffer, mesh.flags.buffer] : mesh?.maps ? mesh.maps.filter(Boolean).map(map => map.buffer) : mesh instanceof Uint8Array || mesh instanceof Float32Array ? [mesh.buffer] :
            mesh?.patches ? [...mesh.patches.map(p => p.bytes.buffer), mesh.points, mesh.seams] :
            mesh?.vertices ? [mesh.vertices, mesh.indices, mesh.points, mesh.seams] : [];
        self.postMessage({
            request,
            mesh
        }, buffers);
    } catch (error) {
        self.postMessage({
            request,
            error: String(error)
        });
    }
};


// Preserve command order while the worker's Kotlin module is loading.
let pending = Promise.resolve();
self.onmessage = event => {
    pending = pending.then(() => handleRequest(event));
};

function evaluateNodes(k, preset) {
    const g = k.dm_geo_graph_create();
    try {
        let output;
        if (preset === "helix") {
            const curve = k.dm_geo_graph_add_curve_helix(g, 0.8, 2.4, 3, 48);
            output = k.dm_geo_graph_add_curve_to_mesh(g, curve, 0.14, 12, 1);
        } else if (preset === "scatter") {
            const base = k.dm_geo_graph_add_icosphere(g, 1.4, 2);
            const cube = k.dm_geo_graph_add_cube(g, 0.25);
            const points = k.dm_geo_graph_add_distribute_points(g, base, 24, 0.2, 7);
            output = k.dm_geo_graph_add_instance_on_points(g, points, cube, 1, 0.6, 1.3, 1, 7);
        } else {
            const sphere = k.dm_geo_graph_add_icosphere(g, 1.2, 3);
            output = k.dm_geo_graph_add_set_position_noise(g, sphere, 2.5, 0.25, 3, 1, 1);
        }
        k.dm_geo_graph_set_output(g, output);
        return k.dm_geo_graph_evaluate_into_scene(g, scene);
    } finally {
        k.dm_geo_graph_destroy(g);
    }
}
