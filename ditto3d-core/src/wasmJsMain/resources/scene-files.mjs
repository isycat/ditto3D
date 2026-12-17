export function withAllocation(kernel, size, action) {
    const ptr = kernel.dm_wasm_alloc(size);
    if (!ptr) throw Error("Kernel allocation failed");
    try {
        return action(ptr);
    } finally {
        kernel.dm_wasm_free(ptr, size);
    }
}

function nativeString(kernel, copy) {
    const length = copy(0, 0);
    if (!length) return "";
    return withAllocation(kernel, length + 1, ptr => {
        const written = copy(ptr, length + 1);
        return new TextDecoder().decode(new Uint8Array(kernel.memory.buffer, ptr, written));
    });
}

export function meshIds(kernel, scene) {
    const count = kernel.dm_scene_mesh_count(scene);
    if (!count) return [];
    return withAllocation(kernel, 8 * count, ptr => {
        const written = kernel.dm_scene_mesh_ids(scene, ptr, count);
        return Array.from(new BigUint64Array(kernel.memory.buffer, ptr, written));
    });
}

function importProject(kernel, scene, ptr, size, rig) {
    const before = new Set(meshIds(kernel, scene));
    const count = kernel.dm_scene_import_d3d(scene, ptr, size, 0, 0, rig);
    const added = meshIds(kernel, scene).filter(id => !before.has(id));
    if (kernel.dm_last_error_len() || added.length !== count) {
        const reason = nativeString(kernel, (out, cap) => kernel.dm_last_error_copy(out, cap));
        for (const id of added) kernel.dm_scene_remove_mesh(scene, id);
        throw Error(reason || "Incomplete scene import");
    }
    return added;
}

/** Project archives and interchange files are interpreted by the same native readers used on desktop. */
export function readSceneFile(kernel, scene, extension, bytes, setRig) {
    if (!bytes.length) throw Error("Empty scene file");
    return withAllocation(kernel, bytes.length, ptr => {
        new Uint8Array(kernel.memory.buffer, ptr, bytes.length).set(bytes);
        return withAllocation(kernel, 4, rig => {
            new DataView(kernel.memory.buffer).setUint32(rig, 0, true);
            let ids;
            if (extension === "ditto3d") {
                ids = importProject(kernel, scene, ptr, bytes.length, rig);
            } else {
                let id;
                switch (extension) {
                    case "glb": case "gltf": id = kernel.dm_io_import_glb_scene(scene, ptr, bytes.length, rig); break;
                    case "usd": case "usda": id = kernel.dm_io_import_usda(scene, ptr, bytes.length, rig); break;
                    case "fbx": id = kernel.dm_io_import_fbx_auto(scene, ptr, bytes.length, rig); break;
                    case "obj": id = kernel.dm_mesh_import_obj(scene, ptr, bytes.length); break;
                    case "stl": id = kernel.dm_mesh_import_stl(scene, ptr, bytes.length); break;
                    default: throw Error("Unsupported file extension: " + extension);
                }
                if (!id) throw Error(nativeString(kernel, (out, cap) => kernel.dm_last_error_copy(out, cap)) || "Scene import failed");
                ids = [id];
            }
            const importedRig = new DataView(kernel.memory.buffer).getUint32(rig, true);
            if (importedRig) setRig(importedRig);
            return ids.map(id => ({
                id: id.toString(),
                name: nativeString(kernel, (out, cap) => kernel.dm_mesh_get_name(scene, id, out, cap)),
                materials: Array.from({length: kernel.dm_mesh_material_count(scene, id)}, (_, slot) =>
                    nativeString(kernel, (out, cap) => kernel.dm_mesh_material_name(scene, id, slot, out, cap))),
            }));
        });
    });
}

function exportThreeMf(kernel, scene, id, stack, {name, maxColors = 8, scaleToMm = 1000, maxSubdiv = 2}, length) {
    if (stack) kernel.dm_mat_stack_evaluate_dirty(stack);
    const write = ptr => kernel.dm_mesh_export_3mf(scene, id, stack, ptr, maxColors, scaleToMm, maxSubdiv, length);
    if (!name) return write(0);
    const utf8 = new TextEncoder().encode(name + "\0");
    return withAllocation(kernel, utf8.length, ptr => {
        new Uint8Array(kernel.memory.buffer, ptr, utf8.length).set(utf8);
        return write(ptr);
    });
}

export function writeSceneFile(kernel, scene, rig, id, format, stack = 0, options = {}) {
    return withAllocation(kernel, 4, length => {
        let ptr;
        switch (format) {
            case "ditto3d": ptr = kernel.dm_scene_export_d3d(scene, rig, length); break;
            case "Stl": ptr = kernel.dm_mesh_export_stl(scene, id, length); break;
            case "Glb": ptr = kernel.dm_io_export_glb_scene(scene, id, rig, length); break;
            case "Fbx": ptr = kernel.dm_io_export_fbx_binary(scene, id, rig, length); break;
            case "Usda": ptr = kernel.dm_io_export_usda(scene, id, rig, length); break;
            case "ThreeMf": ptr = exportThreeMf(kernel, scene, id, stack, options, length); break;
            default: throw Error("Unknown mesh export format");
        }
        if (!ptr) throw Error("Scene export failed");
        const size = new DataView(kernel.memory.buffer).getUint32(length, true);
        try {
            return new Uint8Array(kernel.memory.buffer, ptr, size).slice();
        } finally {
            kernel.dm_bytes_free(ptr, size);
        }
    });
}
