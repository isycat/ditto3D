// Finished pixels in a paint layer and in a mask, as the browser hands those of an imported painting to the kernel.
import {paintCommand, releasePaint} from "../../wasmJsMain/resources/scene-paint.mjs";

globalThis.TextDecoder ??= class { decode(bytes) { return String.fromCharCode(...bytes); } };
const {instance} = await WebAssembly.instantiate(readbuffer(arguments[0]));
const k = instance.exports;
const scene = k.dm_scene_create();
const mesh = k.dm_mesh_create_cube(scene, 2);
const size = 64;
const call = (command, args = [], maps) => paintCommand(k, scene, {mesh, command, args, maps});
const check = (test, why) => { if (!test) throw Error(why); };
const bytes = text => Int8Array.from(text, letter => letter.charCodeAt(0));
/** Green is the roughness and stands second in the maps that the viewport gets. */
const roughness = (x, y) => new Uint8Array(call("snapshotRgba").maps[1].buffer)[(y * size + x) * 4 + 1];
try {
    call("create", [size, call("prepare", [.95, .02]), 0]);
    call("fill", [.5, .5, .5, 1, 0, 1, .5]);
    const layer = call("paint");
    call("properties", [layer, 1, 1, 0, 1 << 2]);
    const dark = new Int8Array(size * size);
    const left = Int8Array.from({length: size * size}, (_, i) => i % size < size / 2 ? -1 : 0);
    check(call("pixels", [layer, 2, size, size, 1, 0, 0, 0], [dark, left, null]) === 1, "The pixels were refused");
    check(roughness(2, 9) === 0 && roughness(size - 2, 9) === 255, "The coverage was not followed");

    // Half as wide, 16 bits for each number, and in a mask in place of a channel.
    const right = new Uint16Array(size * size / 2).map((_, i) => i % (size / 2) < size / 4 ? 0 : 65535);
    check(call("pixels", [layer, 9, size / 2, size, 1, 1, 0, 0], [new Int8Array(right.buffer), null, null]) === 1, "The mask was refused");
    check(roughness(2, 9) === 255, "The mask hides nothing");

    check(call("pixels", [layer, 8, size, size, 1, 0, 0, 0], [dark, null, bytes("Wetness")]) === 0, "An unknown channel was taken");
    call("channel", [], [bytes("Wetness")]);
    check(call("pixels", [layer, 8, size, size, 1, 0, 0, 0], [dark, null, bytes("Wetness")]) === 1, "A custom channel was refused");
    print("Layer pixels: coverage, mask and custom channel arrive");
} finally {
    releasePaint(k, mesh);
    k.dm_scene_destroy(scene);
}
