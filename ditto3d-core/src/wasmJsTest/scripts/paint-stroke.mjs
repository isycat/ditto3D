// The strokes of docs/artist-comparison.md that the browser's scene worker lays itself, on the real kernel.
import {tracePaintPath} from "../../wasmJsMain/resources/paint-path.mjs";
import {paintCommand, releasePaint} from "../../wasmJsMain/resources/scene-paint.mjs";

globalThis.TextDecoder ??= class { decode(bytes) { return String.fromCharCode(...bytes); } };
const {instance} = await WebAssembly.instantiate(readbuffer(arguments[0]));
const k = instance.exports;
const scene = k.dm_scene_create();
const check = (test, why) => { if (!test) throw Error(why); };

const RADIUS = .06, SPACING = .015, T_MAX = 100;
const BRUSH = 0, SMUDGE = 2, CLONE = 3, STENCIL = 4, POLYGON = 5, PICK = 6;
const pen = {radius: RADIUS, strength: 1, alpha: 1, eraser: 0};
/** A place on the screen of a camera at z 4 looking at the origin, as the ray under it. */
const ray = (x, y) => { const length = Math.hypot(x, y, 4); return [0, 0, 4, x / length, y / length, -4 / length]; };

function painter(mesh) {
    const command = (name, args = [], maps) => paintCommand(k, scene, {mesh, command: name, args, maps});
    command("create", [512, command("prepare", [.95, .02]), 2]);
    command("fill", [.5, .5, .5, 1, 0, .5, .5]);
    const layer = command("paint");
    let end;
    const step = (tool, points, {color = [1, 0, 0], extras, ...change} = {}) => {
        const path = [...ray(...end.at), end.hit.length ? 1 : 0, ...(end.hit.length ? end.hit : [0, 0, 0]), end.sinceDab, ...end.lastDab];
        const {radius, strength, alpha, eraser} = {...pen, ...change};
        for (const at of points) path.push(...ray(...at), radius, strength, alpha, eraser, SPACING);
        const result = command("paintDragStep", [
            tool, layer, 0, T_MAX, 0, 0, 0, 0, 0, 0, 1, .5, 0, 0, 0, 1, 1, 0,
            31, ...color, 0, .5, .5, 0, 0, ...(extras ?? [0, 0, 0, 1, 0, 0]),
        ], [Float32Array.from(path)]);
        end = {...result, at: points[points.length - 1]};
        return result;
    };
    return {
        layer,
        command,
        step,
        /** Puts the pen down at a place without a dab, so that each check sees only what the drag lays. */
        press(at) {
            end = {at, hit: [], sinceDab: 0, lastDab: [0, 0, 0]};
            end = {...step(PICK, [at]), at, sinceDab: 0};
            command("begin", [layer]);
        },
        red: pos => { const [r, g] = command("sample", pos); return r - g; },
    };
}

const sphere = k.dm_mesh_create_icosphere(scene, 1, 5);
const {layer, command, step, press, red} = painter(sphere);
const front = (x, y) => step(PICK, [[x, y]]).hit;

// One quick pull is as even as a slow one.
press([-.6, .1]);
const pull = step(BRUSH, [[.6, .1]]);
check(pull.painted && pull.maps && pull.hit.length === 3 && pull.normal.length === 3, "A pull answers with paint and its end");
for (let x = -.55; x <= .55; x += .05) check(red(front(x, .1)) > .9, "A gap in a quick pull at " + x);
command("end");

// Angle jitter turns the tip of every dab, and afterwards the tip is back at its own angle. This tip is a thin upright line.
const line = Float32Array.from({length: 32 * 32}, (_, i) => i % 32 === 15 || i % 32 === 16 ? 1 : 0);
command("alpha", [32, 32, 0], [line]);
const across = angleJitter => {
    const before = command("historyPosition");
    press([-.3, .3]);
    step(BRUSH, [[.3, .3]], {extras: [0, 0, 0, 1, 0, 0, 0, angleJitter]});
    command("end");
    const paint = [];
    for (let x = -.2; x <= .2; x += .01) for (const y of [.26, .3, .34]) paint.push(red(front(x, y)));
    command("seekHistory", [before]);
    return String(paint);
};
const upright = across(0), turned = across(Math.PI);
check(upright !== turned, "Angle jitter turns the tip");
check(across(Math.PI) === turned, "The same stroke turns the same way");
check(across(0) === upright, "The tip is back at its own angle");

// A tip that follows the path lies along a pull to the side, where an upright one leaves a band.
const beside = (extras, tool = BRUSH) => {
    const before = command("historyPosition");
    press([-.3, .3]);
    step(tool, [[.3, .3]], {extras, radius: .1});
    command("end");
    const paint = [.24, .3, .36].map(y => red(front(.1, y)));
    command("seekHistory", [before]);
    return paint;
};
const banded = beside([0, 0, 0, 1, 0, 0, 0, 0, 0]), along = beside([0, 0, 0, 1, 0, 0, 0, 0, 1]);
check(banded.every(r => r > .3), "An upright line pulled to the side leaves a band: " + banded);
check(along[1] > .9 && Math.max(along[0], along[2]) < .1, "It follows the path: " + along);

// It does so too where the ball falls away from the eye, for a stroke that begins in the middle of it.
const FOLLOWS = [0, 0, 0, 1, 0, 0, 0, 0, 1];
const aroundEnd = (from, to, extras) => {
    const before = command("historyPosition");
    press(from);
    const {hit, lastDab} = step(BRUSH, [to], {extras, radius: .1});
    command("end");
    const length = Math.hypot(...lastDab), normal = lastDab.map(value => value / length);
    const dot = (a, b) => a.reduce((sum, value, axis) => sum + value * b[axis], 0);
    const eye = [-lastDab[0], -lastDab[1], 4 - lastDab[2]], pull = [to[0] - from[0], to[1] - from[1], 0];
    const flat = pull.map((value, axis) => value - eye[axis] * dot(pull, normal) / dot(eye, normal)), size = Math.hypot(...flat);
    const way = flat.map(value => value / size);
    const side = [normal[1] * way[2] - normal[2] * way[1], normal[2] * way[0] - normal[0] * way[2], normal[0] * way[1] - normal[1] * way[0]];
    const at = (direction, far) => red(lastDab.map((value, axis) => value + direction[axis] * far));
    const paint = [at(way, .05), at(side, .05), at(side, -.05)];
    command("seekHistory", [before]);
    return paint;
};
for (const [from, to] of [[[0, 0], [.9, 0]], [[0, 0], [.6, .65]], [[0, 0], [-.3, .85]], [[-.2, -.6], [.8, .3]], [[.5, 0], [.5, .75]]]) {
    const [ahead, ...sides] = aroundEnd(from, to, FOLLOWS);
    check(ahead > .5 && Math.max(...sides) < .1, "It follows the path towards the outline at " + to + ": " + [ahead, ...sides]);
}
command("alpha", [0, 0, 0]);

// Off the mesh there is no dab, and the stroke goes on where it comes back.
press([.6, -.4]);
const off = step(BRUSH, [[3, -.4]]);
check(off.painted && !off.hit.length, "A pull off the edge ends off the mesh");
const away = step(BRUSH, [[3, 0]]);
check(!away.painted && !away.maps, "No paint off the mesh");
const back = step(BRUSH, [[.6, -.2]]);
check(back.painted && red(front(.6, -.2)) > .9, "The stroke comes back onto the mesh");
command("end");

// Each place has its own pen.
press([0, .1]);
step(BRUSH, [[.05, .1]], {eraser: 1});
check(red(front(.03, .1)) < .3, "The eraser end erases");
command("end");

// A clone keeps its distance from the source over several steps.
press([-.4, .5]);
step(BRUSH, [[0, .5]], {color: [1, 0, 0]});
step(BRUSH, [[.4, .5]], {color: [0, 0, 1]});
command("end");
press([-.35, -.5]);
const offset = front(-.35, .5).map((value, axis) => value - front(-.35, -.5)[axis]);
press([-.35, -.5]);
for (const x of [-.2, 0, .2, .35]) step(CLONE, [[x, -.5]], {extras: offset});
command("end");
const [r1, , b1] = command("sample", front(-.25, -.5)), [r2, , b2] = command("sample", front(.25, -.5));
check(r1 > .8 && b1 < .3 && b2 > .8 && r2 < .3, "The clone follows its source: " + [r1, b1, r2, b2]);

// Smudge drags color over from the dab before.
press([.5, .1]);
check(step(SMUDGE, [[.5, .3]]).painted, "Smudge");
command("end");
const picked = step(PICK, [[0, .5]]);
check(picked.painted && !picked.maps, "The eyedropper paints nothing");
press([0, 0]);
check(step(POLYGON, [[.1, 0]], {extras: [0]}).painted, "Polygon fill");
command("end");

// A stencil projects the colours of its picture, turned as the brush is. This one is green on the left and blue on the right.
const picture = new Uint8Array(16 * 16 * 4);
for (let i = 0; i < 256; i++) picture.set(i % 16 < 8 ? [0, 255, 0, 255] : [0, 0, 255, 255], i * 4);
command("stencilImage", [16, 16], [picture]);
const stencil = (x, angle) => {
    press([x, -.6]);
    step(STENCIL, [[x + .02, -.6]], {radius: .2, extras: [1, 0, 0, 0, 1, 0, 1, angle, 0]});
    command("end");
    return [command("sample", front(x - .08, -.6)), command("sample", front(x + .08, -.6))];
};
const [left, right] = stencil(-.4, 0);
check(left[1] !== right[1] && left[1] + right[1] > .8 && left[2] + right[2] > .8 && left[0] < .3 && right[0] < .3,
    "The stencil's colours: " + [left, right]);
const [turnedLeft] = stencil(.3, Math.PI);
check(Math.abs(turnedLeft[1] - left[1]) > .5, "The stencil's angle: " + [left, turnedLeft]);
command("stencilImage", [0, 0]);

// The brush paints its custom channels, alone or with others, and the eraser puts their default value back.
const coat = Uint8Array.of(67, 111, 97, 116);
const coatPixels = () => { command("snapshotRgba"); return command("snapshotRgba").maps[4]; };
command("customBrush", [1, 0, 3, 4, 1], [coat]);
const coatless = coatPixels();
press([0, -.3]);
step(BRUSH, [[.1, -.3]]);
command("end");
const coated = coatPixels();
const more = coated.filter((pixel, i) => (pixel & 255) > (coatless[i] & 255)).length;
check(more > 100, "Texels with a coat: " + more);
press([0, -.3]);
step(BRUSH, [[.1, -.3]], {eraser: 1});
command("end");
check(coatPixels().filter((pixel, i) => (pixel & 255) > (coatless[i] & 255) + 128).length < more / 2, "The eraser takes the coat off");
command("customBrush", [], []);

// 2D dabs have the hardness of the brush.
const edge = hardness => {
    const id = command("paint");
    command("dabs2d", [id, 0, 0, 0, 0, hardness, 1, 1, 1, 1, 0, .5, .5, .1, 1, 0, 0, 0, 0], [Float32Array.of(.5, .5)]);
    const shown = command("snapshotRgba").maps[0].filter(pixel => (pixel & 0xFFFFFF) === 0xFFFFFF).length;
    command("remove", [id]);
    return shown;
};
check(edge(.9) > edge(0) * 2, "The hardness of 2D dabs: " + [edge(0), edge(.9)]);

// Another size keeps the tiles that the texture has.
command("reproject", [128, 2, 2]);
command("resize", [64]);
check(command("tiles") === 4 && command("snapshot").width === 128, "The tiles at another size");
command("reproject", [512, 1, 1]);

// A cancelled stroke is gone, and can't be brought back with redo.
const strokes = command("count"), position = command("historyPosition"), clean = command("sample", front(.3, -.2));
press([.3, -.2]);
step(BRUSH, [[.35, -.2]], {color: [0, 1, 0]});
check(String(command("sample", front(.3, -.2))) !== String(clean), "The stroke to cancel paints");
command("cancel");
check(String(command("sample", front(.3, -.2))) === String(clean), "Cancel puts the paint back");
command("seekHistory", [Number.MAX_SAFE_INTEGER]);
check(command("count") === strokes && command("historyPosition") === position, "Cancel leaves no stroke behind");

// A fill tells how detailed its maps are, and how detailed they should be for this texture of 512.
const fill = command("fill", [.5, .5, .5, 1, 0, .5, .5]);
check(command("fillDetail", [fill])[0] === 0, "A plain fill has no maps");
const grey = size => [new Int32Array(size * size).fill(0xFF808080 | 0), new Int32Array(size * size).fill(0x80FF8000 | 0), new Int32Array(size * size)];
for (const size of [64, 512]) {
    check(command("fillMaps", [fill, size, 0, 0, 0], grey(size)), "Fill maps of " + size);
    const [edge, wanted] = command("fillDetail", [fill]);
    check(edge === size && wanted === 512, "The detail of fill maps: " + [edge, wanted]);
}

// Baked maps for a material start with their top row, while the kernel starts with the bottom one.
check(command("bakedMaps", [16, 4]).length === 0, "Nothing is baked yet");
command("ensureBaked");
const [baked] = command("bakedMaps", [16, 4]);
check(baked.kind === 4 && baked.rgba.length === 16 * 16 * 4, "The baked position map");
check(new Set(baked.rgba).size > 50, "The position map varies over the sphere");
releasePaint(k, sphere);

k.dm_scene_destroy(scene);

// A fast stroke of a tiny brush has no gaps and lies on the surface.
const tiny = .001;
const wavy = ([x, y]) => ({pos: [x, y, .1 * Math.sin(40 * x)], normal: [0, 0, 1], triIndex: 0});
const thin = tracePaintPath({ray: [-.5, 0, 4, 0, 0, -1], hit: wavy([-.5, 0]).pos, sinceDab: 0, lastDab: wavy([-.5, 0]).pos},
    [{ray: [.5, 0, 4, 0, 0, -1], pen, radius: tiny, spacing: tiny * .08}], true, wavy).runs.flatMap(run => run.points);
check(thin.slice(1).every((at, i) => Math.hypot(...at.map((v, axis) => v - thin[i][axis])) < tiny * .7), "A tiny brush leaves no gaps");
check(thin.every(at => Math.abs(at[2] - wavy(at).pos[2]) < tiny) && thin.length < 5000, "A tiny brush stays on the surface: " + thin.length);

// Dabs do not cross the air between two parts: here a near strip to the left of x 0 and a far one to its right.
const twoParts = ([x, y]) => ({pos: [x, y, x < 0 ? 1 : 0], normal: [0, 0, 1], triIndex: 0});
const straight = x => [x, 0, 4, 0, 0, -1];
const jump = tracePaintPath({ray: straight(-.5), hit: [-.5, 0, 1], sinceDab: 0, lastDab: [-.5, 0, 1]},
    [{ray: straight(.5), pen, radius: RADIUS, spacing: SPACING}], true, twoParts);
const dabs = jump.runs.flatMap(run => run.points);
check(dabs.length > 60 && dabs.every(([, , z]) => z === 0 || z === 1), "Dabs between two parts");
check(dabs.some(([x]) => x > .45) && dabs.some(([x]) => x < -.45), "Both parts are painted");
// Where a stroke lands it goes the way of the pointer, not through the air from the dab before, and lies on the surface there.
const slope = Math.SQRT1_2;
const ontoSlope = ([x, y]) => x < .1 ? null : {pos: [x, y, -x], normal: [slope, 0, slope], triIndex: 0};
const [landed] = tracePaintPath({ray: straight(-.5), hit: null, sinceDab: 0, lastDab: [0, 0, 0]},
    [{ray: straight(.101), pen, radius: RADIUS, spacing: SPACING}], true, ontoSlope).runs;
const [way] = landed.landings.values();
check(landed.points.length === 1 && Math.abs(way[0] + way[2]) < 1e-6 && way[0] > .1 && Math.abs(way[1]) < 1e-6, "The way of a landing: " + way);
const [[index, onward]] = jump.runs[0].landings;
check(jump.runs[0].points[index][2] === 0 && jump.runs[0].points[index - 1][2] === 1 && onward[0] > 0 && Math.abs(onward[2]) < 1e-6,
    "The way after a jump: " + [index, ...onward]);
print("Browser strokes: even, broken off the mesh, and with the pen of each place");
