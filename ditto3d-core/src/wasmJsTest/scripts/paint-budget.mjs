// Match the new-scene Wasm default checked in PaintResolutionTest.
import {paintCommand, releasePaintStack} from "../../wasmJsMain/resources/scene-paint.mjs";

globalThis.TextDecoder ??= class { decode(bytes) { return String.fromCharCode(...bytes); } };
const {instance} = await WebAssembly.instantiate(readbuffer(arguments[0]));
const k = instance.exports;
const scene = k.dm_scene_create();
const mesh = k.dm_mesh_create_cube(scene, 2);
const call = (command, ...args) => paintCommand(k, scene, {mesh, command, args});
const size = 1024;
const mib = 1024 * 1024;
try {
    call("create", size, call("prepare", .95, .02), 0);
    const fill = call("fill", .4, .45, .5, 1, .2, .4, 0);
    const paint = call("paint");
    call("bakeColors", paint);
    const layers = call("layers");
    if (layers.length !== 2 || layers[1].id !== paint || layers.maps) throw Error("Expected only layer metadata");
    const {maps, width, height} = call("snapshotRgba");
    if (width !== size || height !== size || maps.length !== 4 ||
        maps.some(m => m.byteLength !== size * size * 4 || m.buffer === k.memory.buffer)) {
        throw Error("Expected four transferable RGBA maps at the browser default");
    }
    // Keep room for the UI, the GPU worker, undo and the browser under the 2 GiB job limit.
    const initial = k.memory.buffer.byteLength;
    if (initial > 320 * mib) throw Error("Default stack exceeded 320 MiB of Wasm memory");
    call("saveUndo");
    call("properties", fill, 0, .35, 0, 7);
    if (call("layers")[0].visible) throw Error("Layer visibility did not change");
    if (!call("undo") || !call("layers")[0].visible) throw Error("Layer undo failed");
    if (!call("redo") || call("layers")[0].visible) throw Error("Layer redo failed");
    const peak = k.memory.buffer.byteLength;
    if (peak > 480 * mib) throw Error("Default stack and layer undo exceeded 480 MiB");
    print("Paint Wasm memory (MiB), initial and after layer undo/redo:", initial / mib, peak / mib);
} finally {
    releasePaintStack(k, mesh);
    k.dm_scene_destroy(scene);
}
