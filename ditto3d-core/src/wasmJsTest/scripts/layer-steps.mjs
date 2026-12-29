// Strokes and pixels that a layer keeps, as the browser hands them to the kernel and reads them back.
import {paintCommand, releasePaint} from "../../wasmJsMain/resources/scene-paint.mjs";

globalThis.TextDecoder ??= class { decode(bytes) { return String.fromCharCode(...bytes); } };
const {instance} = await WebAssembly.instantiate(readbuffer(arguments[0]));
const k = instance.exports;
const scene = k.dm_scene_create();
const mesh = k.dm_mesh_create_cube(scene, 2);
const size = 64;
const call = (command, args = [], maps) => paintCommand(k, scene, {mesh, command, args, maps});
const check = (test, why) => { if (!test) throw Error(why); };
const words = values => new Int8Array(Int32Array.from(values.flat()).buffer);
const f = value => new Int32Array(Float32Array.of(value).buffer)[0];
const roughness = (x, y) => new Uint8Array(call("snapshotRgba").maps[1].buffer)[(y * size + x) * 4 + 1];
const NEW = -1, NONE = -1, ROUGHNESS = 2, TEXTURE = 2;
const brush = [0, f(.9), f(1e-4), 512, f(.25), TEXTURE, TEXTURE, f(1), f(.1), f(0), 0, 0, f(0), f(1), f(1), f(0), f(0), f(0), f(0), f(0), 0, 0];
const paint = [ROUGHNESS, 0, f(1), 0, f(1), f(1), f(1)];
const stroke = [7, 0, 2, f(.1), f(.5), f(0), f(.9), f(.5), f(1), 0];
const step = (kind, visible = 1) => [kind, NEW, 0, visible, 0, f(1)];
const steps = visible => words([
    1, f(0), 1, 1, 0, 1, 1, 1, 0, 0, 2,
    step(1), 1, ROUGHNESS, 0, 0, NONE,
    step(0, visible), 1, 1, 0, f(1), brush, 1, paint, 1, stroke,
]);
try {
    call("create", [size, call("prepare", [.95, .02]), 0]);
    const layer = call("paint");
    check(call("layerSteps", [layer, 0]).length === 0, "A new layer has steps");
    check(call("setLayerSteps", [layer, 0], [steps(1)]) === 0, "Steps without their picture were taken");
    check(call("stepPicture", [1, 1, 1, 0, 0], [new Int8Array(1)]) === 0, "The picture was refused");
    check(call("setLayerSteps", [layer, 0], [steps(1)]) === 1, "The steps were refused");
    check(roughness(32, 32) === 255 && roughness(32, 4) === 0, "The stroke is not where it was drawn");
    const kept = call("layerSteps", [layer, 0]);
    check(kept.length > 0 && call("setLayerSteps", [layer, 0], [new Int8Array(kept.buffer)]) === 1, "The steps don't go back");
    check(roughness(32, 32) === 255, "The stroke is gone");
    call("stepPicture", [1, 1, 1, 0, 0], [new Int8Array(1)]);
    check(call("setLayerSteps", [layer, 0], [steps(0)]) === 1 && roughness(32, 32) === 0, "A hidden stroke shows");
    print("Layer steps: strokes and pixels arrive, come back and hide");
} finally {
    releasePaint(k, mesh);
    k.dm_scene_destroy(scene);
}
