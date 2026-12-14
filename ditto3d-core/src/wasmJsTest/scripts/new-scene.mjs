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
const mesh = await send("snapshot", id);
check(mesh.vertices.byteLength > 0 && mesh.indices.byteLength === 12 * before.triangleCount, "WebGPU surface snapshot");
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
print("New Scene worker: quad sphere, placement, snapshot, raycast, UV, bones and skin passed.");
