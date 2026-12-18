// Exercise the real browser worker message handler and native Wasm ABI in V8.
const wasmBytes = readbuffer(arguments[0]);
globalThis.self = globalThis;
globalThis.TextDecoder ??= class { decode(bytes) { return String.fromCharCode(...bytes); } };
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
await operation("subdivide", 4);
const before = await send("summary", id);
check(before.triangleCount === 3072 && before.minY < 0 && before.maxY > 0, "quad sphere bounds/topology " + JSON.stringify(before));
await operation("setMode", 1);
await operation("selectAll", 0);
await operation("translate", 0, -before.minY, 0);
await operation("clear", 0);
await operation("setMode", 0);
const onFloor = await send("summary", id);
check(Math.abs(onFloor.minY) < 1e-5, "New Scene ground placement");
const surface = await send("snapshot", id);
check(surface.vertices.byteLength > 0 && surface.indices.byteLength === 12 * before.triangleCount, "WebGPU surface snapshot");
const hit = await send("raycast", [0, onFloor.maxY + 2, 0, 0, -1, 0, 1000]);
check(hit?.meshId === id.toString() && Math.abs(hit.posY - onFloor.maxY) < 0.01, "pick default object");
await operation("smartProject", Math.PI / 3, 0.02);
const uv = await send("uvOverlay", id);
check(uv.flags.length > 0 && uv.pairs.length === 4 * uv.flags.length, "UV overlay");
const rig = (op, args = []) => send("rigCommand", {op, skeletonId: -1n, meshId: id, args});
check(await rig("add", [-1, 0, 0, 0, 0, 1, 0, 0]) === 0, "root bone");
check(await rig("add", [0, 0, 1, 0, 0, 2, 0, 0]) === 1, "child bone");
check((await rig("world")).length === 12 && await rig("bind"), "posed bones and skin");
check(await rig("pose", [0, 0, 0, Math.SQRT1_2, Math.SQRT1_2]), "pose and skin");
check(await rig("subdiv-bone", [0]) && (await rig("world")).length === 18, "subdivide bone");
for (const name of ["noise", "scatter", "helix"]) {
    const nodeId = BigInt(await send("primitive", {symbol: "nodes:" + name, parameters: []}));
    check((await send("summary", nodeId)).triangleCount > 0, name);
}
// Match WasmSceneActor.evaluateGeoGraph's typed arrays and nine floats per node.
function subdividedCube(targetId, levels) {
    const params = new Float32Array(18);
    params[0] = 2;
    params[9] = levels;
    return send("evalGeoGraph", {
        targetId, kinds: new Int32Array([0, 22]), in0s: new Int32Array([-1, 0]),
        in1s: new Int32Array([-1, -1]), params, outputIdx: 1,
    });
}
const output = BigInt(await subdividedCube(0n, 1));
check((await send("summary", output)).triangleCount === 48, "Geometry Nodes cube subdivision");
check(BigInt(await subdividedCube(output, 2)) === output, "Graph evaluation replaced the mesh ID");
check((await send("summary", output)).triangleCount === 192, "Graph parameter edit did not update topology");
check((await send("snapshot", output)).indices.byteLength === 192 * 12, "Stale graph render snapshot");
check((await send("shapeKeysList", [output])).length === 0, "Unexpected shape keys");
const levels = await send("multiresInfo", [output]);
await send("multiresOp", [output, "add"]);
check((await send("multiresInfo", [output]))[0] > levels[0], "Multires level not added");
print("New Scene worker: placement, snapshot, raycast, UV, rig, Geometry Nodes, shape keys and multires passed.");

// 3MF entries are stored without compression. Check that the worker uses the selected
// mesh's live stack even before the next viewport snapshot, and respects the color limit.
const mesh = BigInt(await send("primitive", {symbol: "cube", parameters: [2]}));
const paint = (command, ...args) => send("paintCommand", {mesh, command, args});
const threeMf = async (target, maxColors) => {
    const bytes = await send("export", {id: target, format: "ThreeMf", maxColors, scaleToMm: 10, maxSubdiv: 1});
    check(bytes[0] === 80 && bytes[1] === 75, "Missing 3MF ZIP");
    let xml = "";
    for (let i = 0; i < bytes.length; i += 8192) xml += String.fromCharCode(...bytes.subarray(i, i + 8192));
    check(xml.includes("Metadata/project_settings.config") && xml.includes("filament_colour"), "Missing AMS settings");
    return xml;
};
const bare = await threeMf(mesh, 4);
check(bare.includes('x="10') && !bare.includes('paint_color="'), "Unpainted 3MF scale or colors");
await paint("create", 32, await paint("prepare", .95, .02), 0);
const fillId = await paint("fill", 1, 0, 0, 1, 0, .4, 0);
const ordinaryMaps = (await paint("snapshotRgba")).maps;
check(ordinaryMaps.length === 4, "Ordinary material should emit 4 PBR maps without OpenPBR allocation");
const layer = await paint("paint");
await send("paintCommand", {mesh, command: "dabs2d",
    args: [layer, 0, 0, 0, 0, 1, 0, 1, 0, 0, .4, .5, .28, 1, 0, 0, 0, 1],
    maps: [Float32Array.of(.4, .4, .5, .4)]});
const painted = await threeMf(mesh, 4);
check(painted.includes('paint_color="8"') && painted.includes("<m:colorgroup"), "Paint missing in 3MF");
check(!(await threeMf(mesh, 1)).includes('paint_color="'), "3MF color limit ignored");
const utf8 = text => Uint8Array.from(text, ch => ch.charCodeAt(0));
for (const [name, value] of [["Coat", 0.8], ["Coat Roughness", 0.2], ["Sheen", 0.6], ["Subsurface", 0.4]]) {
    await send("paintCommand", {mesh, command: "channel", args: [], maps: [utf8(name)]});
    await send("paintCommand", {mesh, command: "fillCustom", args: [fillId, value, value, value, 1], maps: [utf8(name)]});
}
const openPbrMaps = (await paint("snapshotRgba")).maps;
check(openPbrMaps.length === 5, "OpenPBR material should emit 5 RGBA maps");
const openPbrBytes = new Uint8Array(openPbrMaps[4].buffer, 0, 4);
check(
    Math.abs(openPbrBytes[0] - 204) <= 1 && Math.abs(openPbrBytes[1] - 51) <= 1 &&
    Math.abs(openPbrBytes[2] - 153) <= 1 && Math.abs(openPbrBytes[3] - 102) <= 1,
    "OpenPBR RGBA packing mismatch: " + Array.from(openPbrBytes),
);
const mtlxFloat = (xml, name) => Number(xml.match(new RegExp(`name="${name}" type="float" value="([0-9.]+)"`))?.[1]);
const mtlxInitial = new TextDecoder().decode(
    await send("paintCommand", {mesh, command: "exportMtlx", args: [], maps: [utf8("BrowserCoat")]}),
);
const coat1 = mtlxFloat(mtlxInitial, "coat_weight");
const fuzz1 = mtlxFloat(mtlxInitial, "fuzz_weight");
const sss1 = mtlxFloat(mtlxInitial, "subsurface_weight");
check(
    mtlxInitial.includes('<materialx version="1.39">') &&
    mtlxInitial.includes('<open_pbr_surface name="SR_BrowserCoat"') &&
    coat1 > 0.6 && fuzz1 > 0.45 && sss1 > 0.3,
    "MaterialX export missing OpenPBR inputs: " + mtlxInitial,
);
await send("paintCommand", {mesh, command: "fillCustom", args: [fillId, 0.25, 0.25, 0.25, 1], maps: [utf8("Coat")]});
const mtlxUpdated = new TextDecoder().decode(
    await send("paintCommand", {mesh, command: "exportMtlx", args: [], maps: [utf8("BrowserCoat")]}),
);
const coat2 = mtlxFloat(mtlxUpdated, "coat_weight");
check(coat2 > 0.15 && coat2 < coat1 * 0.4, "MaterialX did not update after Fill edit: " + coat1 + " -> " + coat2);
await paint("release");
check(await threeMf(mesh, 4) === bare, "3MF reused a released paint stack");
print("Painted 3MF worker export, scaling, filament limit, OpenPBR lobe packing, MaterialX and unpainted fallback passed.");

const grid = size => send("primitive", {symbol: "grid", parameters: [2, 2, size, size]});
const sourceGrid = await grid(4);
const targetGrid = await grid(6);
check(await send("sculptSetAutoMask", [sourceGrid, "1"]) === 1, "Set auto-mask");
check(await send("sculptGetAutoMask", [sourceGrid]) === 1, "Read auto-mask");
check(await send("sculptSetAutoMask", [sourceGrid, "0"]) === 1, "Clear auto-mask");
check(await send("sculptClothFilter", [sourceGrid, "1", "0.25", "3"]) > 0, "Cloth filter");
check(await send("sculptColorFilter", [sourceGrid, "0", "0.2", "0.6", "0.9", "1", "1"]) > 0, "Color fill");
const targetCount = (await send("summary", BigInt(targetGrid))).vertexCount;
const matched = await send("meshTransferData", [sourceGrid, targetGrid, "63", "0"]);
check(targetCount > 0 && matched === targetCount, "Cross-topology transfer " + matched + "/" + targetCount);
print("Auto-masking, cloth and color filters, and cross-topology transfer passed.");
