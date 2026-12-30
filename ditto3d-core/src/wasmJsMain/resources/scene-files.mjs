const utf8Decoder = new TextDecoder();
const utf8Encoder = new TextEncoder();

export function withAllocation(kernel, size, action) {
    // Addresses past 2 GB come back negative.
    const ptr = kernel.dm_wasm_alloc(size) >>> 0;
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
        return utf8Decoder.decode(new Uint8Array(kernel.memory.buffer, ptr, written));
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

function lastError(kernel) {
    return nativeString(kernel, (out, cap) => kernel.dm_last_error_copy(out, cap));
}

export function materialNames(kernel, scene, id) {
    return Array.from({length: kernel.dm_mesh_material_count(scene, id)}, (_, slot) =>
        nativeString(kernel, (out, cap) => kernel.dm_mesh_material_name(scene, id, slot, out, cap)));
}

/** Whether each material shows only the fronts of its faces. A mesh without materials has one entry too. */
export function hiddenBacks(kernel, scene, id) {
    return Array.from({length: Math.max(1, kernel.dm_mesh_material_count(scene, id))}, (_, slot) =>
        Boolean(kernel.dm_mesh_material_hides_backs(scene, id, slot)));
}

function fileMesh(kernel, scene, id) {
    return {
        id: id.toString(),
        name: nativeString(kernel, (out, cap) => kernel.dm_mesh_get_name(scene, id, out, cap)),
        materials: materialNames(kernel, scene, id),
        visible: Boolean(kernel.dm_mesh_get_visible(scene, id)),
    };
}

/** The pictures inside the file that a mesh was just read from. */
function importedPictures(kernel, scene, id) {
    return withAllocation(kernel, 4, length => {
        const pictures = [];
        for (let ptr; (ptr = kernel.dm_mesh_imported_picture(scene, id, pictures.length, length) >>> 0);) {
            const size = new DataView(kernel.memory.buffer).getUint32(length, true);
            const bytes = new Uint8Array(kernel.memory.buffer, ptr, size).slice();
            const name = nativeString(kernel, (out, cap) =>
                kernel.dm_mesh_imported_picture_name(scene, id, pictures.length, out, cap));
            pictures.push({name, bytes});
        }
        return pictures;
    });
}

const IMPORTED_MATERIAL_WORDS = 17;

/** What the file says about each material of a mesh that was just read. The kernel then lets go of it. */
function takeImportedMaterials(kernel, scene, id) {
    return withAllocation(kernel, IMPORTED_MATERIAL_WORDS * 4, ptr => {
        const materials = Array.from({length: kernel.dm_mesh_material_count(scene, id)}, (_, slot) =>
            kernel.dm_mesh_imported_material(scene, id, slot, ptr) ?
                new Int32Array(kernel.memory.buffer, ptr, IMPORTED_MATERIAL_WORDS).slice() : null);
        kernel.dm_mesh_forget_imported_materials(scene, id);
        return materials;
    });
}

const BONE_INFO_BYTES = 80;

function readBones(kernel, skeleton) {
    return withAllocation(kernel, BONE_INFO_BYTES, info => Array.from({length: kernel.dm_skeleton_bone_count(skeleton)}, (_, bone) => {
        if (!kernel.dm_skeleton_get_bone_info(skeleton, bone, info)) throw Error("Skeleton changed while it was read");
        const parent = new DataView(kernel.memory.buffer).getInt32(info, true);
        const name = nameOf(kernel, kernel.dm_skeleton_get_bone_name, skeleton, bone);
        return {name, parent};
    }));
}

/** The name and the seconds of every clip of a skeleton. */
export function readClips(kernel, skeleton) {
    return Array.from({length: kernel.dm_skeleton_clip_count(skeleton)}, (_, clip) => [
        nameOf(kernel, kernel.dm_skeleton_get_clip_name, skeleton, clip),
        kernel.dm_skeleton_get_clip_length(skeleton, clip),
    ]);
}

const NAME_BYTES = 256;

/** The name of a bone or a clip, which [read] writes. */
function nameOf(kernel, read, skeleton, index) {
    return withAllocation(kernel, NAME_BYTES, ptr => {
        const written = read(skeleton, index, ptr, NAME_BYTES);
        return utf8Decoder.decode(new Uint8Array(kernel.memory.buffer, ptr, written)).replace(/\0+$/, "");
    });
}

/** Adds the meshes of a project to the scene. The caller owns the skeletons, whose handles are their addresses. */
export function readProject(kernel, scene, bytes) {
    return withAllocation(kernel, Math.max(1, bytes.length), ptr => {
        new Uint8Array(kernel.memory.buffer, ptr, bytes.length).set(bytes);
        const count = kernel.dm_scene_import_project(scene, ptr, bytes.length);
        if (count < 0) throw Error(lastError(kernel) || "The project cannot be read");
        const skeletons = [];
        for (let skeleton; (skeleton = kernel.dm_scene_take_skeleton(scene) >>> 0);) {
            skeletons.push({handle: skeleton, bones: readBones(kernel, skeleton)});
        }
        const ids = meshIds(kernel, scene);
        return {meshes: ids.slice(ids.length - count).map(id => fileMesh(kernel, scene, id)), skeletons};
    });
}

/** Writes the meshes and skeletons in this order, by which the rest of the project names them. */
export function writeProject(kernel, scene, ids, skeletons) {
    return withAllocation(kernel, Math.max(8, ids.length * 8), meshes =>
        withAllocation(kernel, Math.max(4, skeletons.length * 4), rigs =>
            exported(kernel, length => {
                new BigUint64Array(kernel.memory.buffer, meshes, ids.length).set(ids);
                new Uint32Array(kernel.memory.buffer, rigs, skeletons.length).set(skeletons);
                return kernel.dm_scene_export_project(scene, meshes, ids.length, rigs, skeletons.length, length);
            })));
}

/** Copies out what [write] makes, which puts its length where it is told and returns its address. */
export function exported(kernel, write) {
    return withAllocation(kernel, 4, length => {
        const ptr = write(length) >>> 0;
        if (!ptr) throw Error(lastError(kernel) || "Export failed");
        const size = new DataView(kernel.memory.buffer).getUint32(length, true);
        try {
            return new Uint8Array(kernel.memory.buffer, ptr, size).slice();
        } finally {
            kernel.dm_bytes_free(ptr, size);
        }
    });
}

/** Takes the mesh of a file apart into the objects of the file, and returns their meshes. */
function splitImported(kernel, scene, id) {
    const count = kernel.dm_mesh_split_imported_parts(scene, id, 0, 0);
    if (!count) return [id];
    return withAllocation(kernel, count * 8, ids => {
        const written = kernel.dm_mesh_split_imported_parts(scene, id, ids, count);
        return written === count ? [...new BigUint64Array(kernel.memory.buffer, ids, count)] : [id];
    });
}

/** Reads files with the same readers as the desktop app. The caller owns the skeletons. */
export function readSceneFile(kernel, scene, extension, bytes) {
    if (!bytes.length) throw Error("Empty scene file");
    return withAllocation(kernel, bytes.length, ptr => {
        new Uint8Array(kernel.memory.buffer, ptr, bytes.length).set(bytes);
        return withAllocation(kernel, 4, rig => {
            new DataView(kernel.memory.buffer).setUint32(rig, 0, true);
            let id;
            switch (extension) {
                case "glb": case "gltf": id = kernel.dm_io_import_glb_scene(scene, ptr, bytes.length, rig); break;
                case "usd": case "usda": id = kernel.dm_io_import_usda(scene, ptr, bytes.length, rig); break;
                case "fbx": id = kernel.dm_io_import_fbx_auto(scene, ptr, bytes.length, rig); break;
                case "obj": id = kernel.dm_mesh_import_obj(scene, ptr, bytes.length); break;
                case "stl": id = kernel.dm_mesh_import_stl(scene, ptr, bytes.length); break;
                default: throw Error("Unsupported file extension: " + extension);
            }
            if (!id) throw Error(lastError(kernel) || "Scene import failed");
            const skeleton = new DataView(kernel.memory.buffer).getUint32(rig, true);
            const skeletons = skeleton ? [{handle: skeleton, bones: readBones(kernel, skeleton)}] : [];
            const pictures = importedPictures(kernel, scene, id);
            const meshes = splitImported(kernel, scene, id).map(mesh =>
                ({...fileMesh(kernel, scene, mesh), looks: takeImportedMaterials(kernel, scene, mesh)}));
            return {meshes, skeletons, pictures};
        });
    });
}

function exportThreeMf(kernel, scene, id, stacks, {name, maxColors = 8, scaleToMm = 1000, maxSubdiv = 2, paintMode = 2}, length) {
    const write = ptr => kernel.dm_mesh_export_3mf_with_stacks(
        scene, id, ...stacks, ptr, maxColors, scaleToMm, maxSubdiv, paintMode, length);
    if (!name) return write(0);
    const utf8 = utf8Encoder.encode(name + "\0");
    return withAllocation(kernel, utf8.length, ptr => {
        new Uint8Array(kernel.memory.buffer, ptr, utf8.length).set(utf8);
        return write(ptr);
    });
}

/** Writes a mesh. [stacks] are the address and number of its paint stacks. The textures of a GLB are PNG (0), WebP (1) or JPEG (2). */
export function writeSceneFile(kernel, scene, rig, id, format, stacks = [0, 0], options = {}) {
    return exported(kernel, length => {
        switch (format) {
            case "Stl": return kernel.dm_mesh_export_stl(scene, id, length);
            case "Glb": return kernel.dm_io_export_glb_scene_with_stacks(scene, id, rig, ...stacks, options.textures ?? 1, length);
            case "Fbx": return kernel.dm_io_export_fbx_binary(scene, id, rig, length);
            case "Usda": return kernel.dm_io_export_usda(scene, id, rig, length);
            case "ThreeMf": return exportThreeMf(kernel, scene, id, stacks, options, length);
            default: throw Error("Unknown mesh export format");
        }
    });
}
