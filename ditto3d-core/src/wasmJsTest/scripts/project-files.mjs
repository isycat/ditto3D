import {hiddenBacks, materialNames, meshIds, readProject, readSceneFile, withAllocation, writeProject, writeSceneFile} from "../../wasmJsMain/resources/scene-files.mjs";
import {surfaceTriangles} from "../../wasmJsMain/resources/surface-runs.mjs";

// d8 has no browser TextDecoder. The Wasm runner supplies it for the worker's UTF-8 metadata.
globalThis.TextDecoder ??= class {
    decode(bytes) {
        return decodeURIComponent(Array.from(bytes, byte => "%" + byte.toString(16).padStart(2, "0")).join(""));
    }
};

function glb(json, binary) {
    const text = JSON.stringify(json).padEnd(Math.ceil(JSON.stringify(json).length / 4) * 4);
    const bytes = new Uint8Array(28 + text.length + binary.length);
    new Uint32Array(bytes.buffer, 0, 5).set([0x46546c67, 2, bytes.length, text.length, 0x4e4f534a]);
    bytes.set(Array.from(text, ch => ch.charCodeAt(0)), 20);
    new Uint32Array(bytes.buffer, 20 + text.length, 2).set([binary.length, 0x004e4942]);
    bytes.set(binary, 28 + text.length);
    return bytes;
}

const check = (condition, message) => { if (!condition) throw Error(message); };
const {instance} = await WebAssembly.instantiate(readbuffer(arguments[0]));
const k = instance.exports;
const first = k.dm_scene_create();
const second = k.dm_scene_create();
try {
    const cube = k.dm_mesh_create_cube(first, 2);
    k.dm_mesh_create_uv_sphere(first, 1, 16, 8);
    const name = Uint8Array.of(0x43, 0x75, 0x62, 0xc3, 0xa9);
    withAllocation(k, name.length, ptr => {
        new Uint8Array(k.memory.buffer, ptr, name.length).set(name);
        check(k.dm_mesh_set_name(first, cube, ptr, name.length), "rename failed");
    });
    const rig = k.dm_skeleton_create();
    k.dm_skeleton_add_bone(rig, -1, 0, 0, 0, 0, 1, 0, 0);
    k.dm_skeleton_add_bone(rig, 0, 0, 1, 0, 0, 2, 0, 0);
    withAllocation(k, name.length, ptr => {
        new Uint8Array(k.memory.buffer, ptr, name.length).set(name);
        check(k.dm_skeleton_set_bone_name(rig, 1, ptr, name.length), "bone rename failed");
    });
    k.dm_mesh_set_visible(first, cube, 0);
    const deleted = k.dm_mesh_create_cube(first, 1);
    const ids = meshIds(k, first).filter(id => id !== deleted).reverse();
    const archive = writeProject(k, first, ids, [rig, rig]);
    const restored = readProject(k, second, archive);
    check(restored.meshes.length === 2 && restored.meshes[1].name === "Cubé", "project objects, order and names");
    check(restored.meshes[0].visible && !restored.meshes[1].visible, "hidden objects");
    check(restored.skeletons.length === 2 && restored.skeletons[1].bones.length === 2, "skeletons");
    check(restored.skeletons[0].bones[1].name === "Cubé" && restored.skeletons[0].bones[1].parent === 0, "bones");
    const copy = writeProject(k, second, restored.meshes.map(mesh => BigInt(mesh.id)), restored.skeletons.map(it => it.handle));
    check(copy.length === archive.length && copy.every((byte, i) => byte === archive[i]), "project round-trip differs");
    let failed = false;
    try { readProject(k, second, archive.slice(0, 100)); } catch { failed = true; }
    check(failed && k.dm_scene_mesh_count(second) === 2, "failed import changed the existing scene");
    for (const [format, extension] of [["Glb", "glb"], ["Stl", "stl"], ["Usda", "usda"], ["Fbx", "fbx"]]) {
        const bytes = writeSceneFile(k, first, 0, cube, format);
        const {meshes, skeletons, pictures} = readSceneFile(k, second, extension, bytes);
        check(meshes.length === 1 && !skeletons.length, extension + " round-trip");
        check(!pictures.length && meshes[0].looks.length === meshes[0].materials.length, extension + " materials");
    }
    const triangle = [[0, 0, 0, 1, 0, 0, 0, 1, 0], [2, 0, 0, 3, 0, 0, 2, 1, 0]];
    const binary = new Uint8Array(new Float32Array(triangle.flat()).buffer);
    const material = (color, texture) => ({pbrMetallicRoughness: {baseColorFactor: color, ...texture}});
    const model = readSceneFile(k, second, "glb", glb({
        asset: {version: "2.0"}, scenes: [{nodes: [0]}], nodes: [{mesh: 0}],
        meshes: [{primitives: [0, 1].map(i => ({attributes: {POSITION: i}, material: i}))}],
        accessors: [0, 1].map(bufferView => ({bufferView, componentType: 5126, count: 3, type: "VEC3"})),
        bufferViews: [{buffer: 0, byteOffset: 0, byteLength: 36}, {buffer: 0, byteOffset: 36, byteLength: 36},
            {buffer: 0, byteOffset: 72, byteLength: 4}],
        images: [{bufferView: 2, mimeType: "image/png", name: "fur"}], textures: [{source: 0}],
        materials: [material([0.25, 0.5, 1, 1]), material([1, 1, 1, 1], {baseColorTexture: {index: 0}})],
        buffers: [{byteLength: 76}],
    }, [...binary, 0x89, 0x50, 0x4e, 0x47]));
    const [plain, pictured] = model.meshes[0].looks;
    const numbers = new Float32Array(plain.buffer);
    check(numbers[0] === 0.25 && numbers[2] === 1 && plain[12] === -1, "a plain colour");
    check(pictured[12] === 0 && model.pictures.length === 1 && model.pictures[0].name === "fur.png", "a picture inside");
    check(model.pictures[0].bytes.join() === "137,80,78,71", "the bytes of a picture");
    const {indices, runs} = withAllocation(k, 80, ptr => {
        k.dm_mesh_sync_surface_render_view(second, BigInt(model.meshes[0].id), ptr);
        return surfaceTriangles(k.memory.buffer, new DataView(k.memory.buffer, ptr, 80));
    });
    check(runs.join() === "0,0,3,1,3,3" && indices.byteLength === 24, "a run of triangles for each material " + runs);
    const shell = BigInt(model.meshes[0].id);
    check(materialNames(k, second, shell).length === 2, "the names of the materials");
    k.dm_mesh_set_material_hides_backs(second, shell, 0, 0);
    k.dm_mesh_set_material_hides_backs(second, shell, 1, 1);
    const copied = readSceneFile(k, second, "glb", writeSceneFile(k, second, 0, shell, "Glb")).meshes[0];
    check(hiddenBacks(k, second, BigInt(copied.id)).join() === "false,true", "materials that hide their backs");
    check(hiddenBacks(k, first, cube).join() === "false", "a mesh without materials");
    print("Scene archive round-trip, rollback, GLB, STL, USDA and FBX passed.");
} finally {
    k.dm_scene_destroy(second);
    k.dm_scene_destroy(first);
}
