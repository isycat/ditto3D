// Match the new-scene Wasm default checked in PaintResolutionTest.
import {paintCommand, releasePaint} from "../../wasmJsMain/resources/scene-paint.mjs";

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
    if (initial > 256 * mib) throw Error("Default stack exceeded 256 MiB of Wasm memory");
    const positions = [call("historyPosition")];
    const edit = (...change) => {
        call("beginEdit");
        call(...change);
        call("endEdit", 1);
        positions.push(call("historyPosition"));
    };
    edit("properties", fill, 0, .35, 0, 7);
    if (call("layers")[0].visible) throw Error("Layer visibility did not change");
    if (!call("seekHistory", positions[0]) || !call("layers")[0].visible) throw Error("Layer undo failed");
    if (!call("seekHistory", positions[1]) || call("layers")[0].visible) throw Error("Layer redo failed");
    const peak = k.memory.buffer.byteLength;
    if (peak > initial + 16 * mib) throw Error("Layer properties undo copied pixel buffers");
    // Five active RGBA float buffers per 1K layer cost 80 MiB. Untouched normal,
    // AO and emissive would cost another 48 MiB each time if allocated eagerly.
    for (let i = 0; i < 2; i++) {
        edit("paint");
        if (call("snapshotRgba").width !== size) throw Error("Paint layer readback failed");
    }
    const expanded = k.memory.buffer.byteLength;
    if (expanded > peak + 192 * mib) throw Error("Two extra Paint layers exceeded 192 MiB of growth");
    for (const [step, count] of [[2, 3], [1, 2], [2, 3], [3, 4]]) {
        if (!call("seekHistory", positions[step]) || call("layers").length !== count) throw Error("Structural undo/redo failed at " + count + " layers");
    }
    const restored = k.memory.buffer.byteLength;
    if (restored > expanded + 16 * mib) throw Error("Structural undo/redo copied pixel buffers");
    print("Paint Wasm MiB, initial, properties, two layers, undo/redo:", initial / mib, peak / mib, expanded / mib, restored / mib);
} finally {
    releasePaint(k, mesh);
    k.dm_scene_destroy(scene);
}
