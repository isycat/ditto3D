// Exercise the real browser worker message handler and native Wasm ABI in V8.
const wasmBytes = readbuffer(arguments[0]);
globalThis.self = globalThis;
globalThis.URL ??= class { constructor(path) { this.pathname = path; } };
globalThis.fetch = async () => ({ok: true});
WebAssembly.instantiateStreaming = async () => WebAssembly.instantiate(wasmBytes);
await import("../../wasmJsMain/resources/scene-worker.mjs");

let request = 0;
function send(op, bytes) {
    return new Promise((resolve, reject) => {
        self.postMessage = reply => reply.error ? reject(Error(reply.error)) : resolve(reply.mesh);
        self.onmessage({data: {request: ++request, op, bytes}});
    });
}
function check(test, why) { if (!test) throw Error(why); }

const id = BigInt(await send("primitive", {symbol: "cube", parameters: [2]}));
const operation = (op, ...parameters) => send("meshOperation", {op, id, parameters});

const menu = (op, ...args) => send("sceneMenu", {op, id, args, other: 0n});
await operation("setMode", 1);
const before = await operation("historyPosition");
await operation("beginEdit");
check(await menu("subdivideSimple", 1) === "48", "linear subdivision");
check((await send("summary", id)).triangleCount === 48, "subdivide");
check(await operation("endEdit"), "the subdivision is a step");
const after = await operation("historyPosition");
await operation("seekHistory", before);
check((await send("summary", id)).triangleCount === 12, "undo");
await operation("seekHistory", after);
check((await send("summary", id)).triangleCount === 48, "redo");

const other = BigInt(await send("primitive", {symbol: "cube", parameters: [1]}));
const result = await send("sceneMenu", {op: "booleanSplit", id, args: [], other});
const children = result.split(",").map(BigInt);
check(children.length === 2 && children[0] !== children[1], "boolean split");
for (const part of children) check((await send("summary", part)).triangleCount > 0, "boolean child");

check(await menu("selectFacesBySides", 4, 4) > 0, "quad selection");
check(await menu("extrudeSelectedFaces", 0, 0, 0, 0.25) > 0, "extrude");
check(await menu("recalculateNormalsOutside") > 0, "recalculate normals");
check(await menu("lightmapPack", 0.02) > 0, "pack UVs");
await menu("followActiveQuads", 0);
await menu("mirrorSelected", 0);
const halves = (await menu("planarSplit", 0, 0, 0, 0, 1, 0, 1)).split(",").map(BigInt);
check(halves.length === 2 && halves.every(value => value > 0n) && halves[0] !== halves[1], "plane split");
check(await menu("planarCut", 0, 0, 0, 0, 1, 0, 1, 1) > 0, "plane cut");
await operation("setMode", 2);
check(await menu("getMaskEnabled") === "1", "mask initially enabled");
await menu("showVertexColors", 0);
await menu("showVertexColors", 1);
check(await menu("setMaskEnabled", 0) === "1", "bypass mask");
check(await menu("getMaskEnabled") === "0", "read bypassed mask");
check(await menu("setMaskEnabled", 1) === "1", "enable mask");
check(await menu("getMaskEnabled") === "1", "read enabled mask");
check(await menu("maskInvert") === "1", "invert mask");
check(await menu("maskGrowShrink", 1, 1) === "1", "grow mask");
check(await menu("maskGrowShrink", 0, 1) === "1", "shrink mask");
check(BigInt(await menu("maskExtract", 0.5, 0.06)) > 0n, "mask extraction");
print("Scene menu topology, history, UV, cuts and sculpt passed.");
