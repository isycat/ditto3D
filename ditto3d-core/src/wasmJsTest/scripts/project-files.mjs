import {readSceneFile, withAllocation, writeSceneFile} from "../../wasmJsMain/resources/scene-files.mjs";

// d8 has no browser TextDecoder. The Wasm runner supplies it for the worker's UTF-8 metadata.
globalThis.TextDecoder ??= class {
    decode(bytes) {
        return decodeURIComponent(Array.from(bytes, byte => "%" + byte.toString(16).padStart(2, "0")).join(""));
    }
};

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
    const archive = writeSceneFile(k, first, 0, 0n, "ditto3d");
    const noRig = () => { throw Error("unexpected skeleton"); };
    const restored = readSceneFile(k, second, "ditto3d", archive, noRig);
    check(restored.length === 2 && restored.some(mesh => mesh.name === "Cubé"), "project objects and names");
    const copy = writeSceneFile(k, second, 0, 0n, "ditto3d");
    check(copy.length === archive.length && copy.every((byte, i) => byte === archive[i]), "project round-trip differs");
    let failed = false;
    try { readSceneFile(k, second, "ditto3d", archive.slice(0, -12), noRig); } catch { failed = true; }
    check(failed && k.dm_scene_mesh_count(second) === 2, "failed import changed the existing scene");
    for (const [format, extension] of [["Glb", "glb"], ["Stl", "stl"], ["Usda", "usda"], ["Fbx", "fbx"]]) {
        const bytes = writeSceneFile(k, first, 0, cube, format);
        const meshes = readSceneFile(k, second, extension, bytes, noRig);
        check(meshes.length === 1, extension + " round-trip");
    }
    print("Scene archive round-trip, rollback, GLB, STL, USDA and FBX passed.");
} finally {
    k.dm_scene_destroy(second);
    k.dm_scene_destroy(first);
}
