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
const call = (op, ...args) => send("input", { op, id, args });
const matrix = [1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1];
const ray = () => call("raycastMesh", 0,0,5, 0,0,-1, 100);
await operation("setMode", 1);
check((await ray())[5] === 1, "mesh ray");
const v = (await call("pick", 1,1,0.01,0,...matrix))[0];
check(v >= 0 && (await call("vertex", v))[0] === 1, "vertex snap");
check((await call("edge", 0)).length === 6, "edge snap");
check((await call("face", (await ray())[2]))[0] === 4, "quad measure");
for (let d = 0; d < 3; d++) {
    await call("clearSelection", d);
    await call("setSelected", d, 2, 1);
    check((await call("firstSelected", d))[0] === 2 && (await call("isSelected", d, 2))[0] === 1, "toggle " + d);
    const edit = await send("editSnapshot", {id, op: ["Vertex", "Edge", "Face"][d]});
    const {vertices, edges, faces, center} = edit.selection;
    check([vertices, edges, faces][d] === 1 && center && Number.isFinite(center.x), "selection and centroid " + d);
    if (d === 0) check(new Float32Array(edit.points).includes(9), "selected vertex marker");
    if (d === 1) check(edit.seams.byteLength >= 56, "selected edge");
    if (d === 2) check(edit.seams.byteLength >= 224, "quad boundary");
    await call("selectInvert", d);
    check((await call("isSelected", d, 2))[0] === 0, "invert " + d);
}
await call("box", 0,-1.1,-1.1,1.1,1.1,0,1,...matrix);
check((await call("isSelected", 0,v))[0], "box");
await call("circle", 0,1,1,0.1,1,2,1,...matrix);
check(!(await call("isSelected", 0,v))[0], "circle");
await call("lasso", 0,1,1,...matrix,0,0,2,0,2,2,0,2);
check((await call("isSelected", 0,v))[0], "lasso");
await call("beginDrag", 1);
matrix[14] = 1;
await call("drag", ...matrix);
check((await ray())[5] === 2, "drag");
const frame = await send("surfaceSnapshot", id.toString());
check(frame.vertices.byteLength > 0 && !frame.points.byteLength && !frame.seams.byteLength, "incremental surface");
await call("endDrag", 0);
check((await ray())[5] === 1, "cancel drag");
const brush = [0,0,1, 0,0,1, 0,0,3,0.4,0,0,0,1,1,1, 0,0,0, 0.5,0.1,0];
await call("sculpt", ...brush);
brush[0] = 0.25;
brush[19] = -1;
await call("sculpt", ...brush);
await call("endStroke");
check((await ray())[5] > 1, "sculpt stroke");
await operation("undo");
check((await ray())[5] === 1, "undo sculpt");

print("Mesh picking, feature measurement, selection, drag cancellation, sculpting and undo passed.");
