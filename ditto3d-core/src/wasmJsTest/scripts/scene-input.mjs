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
// From the front, with the whole cube between the near and the far end.
const front = [1,0,0,0, 0,1,0,0, 0,0,-0.25,0, 0,0,0.5,1];
const above = (domain, x, y) => call("elementsUnder", domain, x,y,0.05,1,24, ...front);
check((await above(0, 1, 1)).length === 2 && (await above(1, 0.98, 0)).length === 2, "all corners and edges under a place");
check((await above(2, 0.1, 0.2)).length === 2, "all faces under a place");
const meshes = await send("raycastAll", [0,0,5, 0,0,-1, 100, 64].map(String));
check(meshes.length === 2 && meshes[0] === id.toString() && Number(meshes[1]) === 4, "all meshes on a ray");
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
const before = await operation("historyPosition");
const brush = [0,0,1, 0,0,1, 0,0,3,0.4,0,0,0,1,1,1, 0,0,0, 0.5,0.1,0];
await call("sculpt", ...brush);
brush[0] = 0.25;
brush[19] = -1;
await call("sculpt", ...brush);
await call("endStroke");
check((await ray())[5] > 1, "sculpt stroke");
await operation("seekHistory", before);
check((await ray())[5] === 1, "undo sculpt");

// Edges are aligned with the stroke on both sides of the mirror.
async function rakedBall(rake) {
    const ball = BigInt(await send("primitive", {symbol: "uv_sphere", parameters: [1, 32, 16]}));
    await send("meshOperation", {op: "setMode", id: ball, parameters: [2]});
    const args = [0, 1, 0.6,0,0.8, 0,0,0, 0, 0.5,0,0.8, 0.6,0,0.8, 0.5,0,0.8, 0.01];
    args.push(0,0,0.4,0.01,0,0,1,1,1,1, 0,0,0, 0.25,1,1, 0,0.1,0.1, rake,0.4, 0,0,0,0,0);
    const {vertices} = await send("input", {op: "sculptDragStep", id: ball, args});
    const at = new Float32Array(vertices);
    const side = sign => {
        const places = new Set();
        for (let i = 0; i < at.length; i += 12) {
            const [x, y, z] = [at[i] * sign, at[i + 1], at[i + 2]].map(v => Math.round(v * 1000) + 0);
            if (x > 100) places.add(`${x} ${y} ${z}`);
        }
        return [...places].sort().join();
    };
    return [side(1), side(-1)];
}
const [plain, raked] = [await rakedBall(0), await rakedBall(1)];
check(plain[0] === plain[1], "mirrored stroke");
check(raked[0] !== plain[0] && raked[1] !== plain[1], "rake on both sides of the mirror");

// Edges keep their numbers when others go, so they are not places in the drawn list.
const open = BigInt(await send("primitive", {symbol: "cube", parameters: [2]}));
const onOpen = (op, ...args) => send("input", {op, id: open, args});
await send("meshOperation", {op: "setMode", id: open, parameters: [1]});
for (const face of [0, 2]) await onOpen("setSelected", 2, face, 1);
await onOpen("deleteSelectedFaces", 2);
let last = -1;
let left = 0;
for (let e = 0; e < 12; e++) {
    if ((await onOpen("edge", e)).length !== 6) continue;
    left++;
    last = e;
}
check(left === 11 && last === 11, "edges beside a gap");
check(!(await onOpen("isSelected", 1, last))[0], "edge not selected yet");
await onOpen("setSelected", 1, last, 1);
check((await onOpen("isSelected", 1, last))[0] === 1, "edge after a gap");

print("Mesh picking, feature measurement, selection, drag cancellation, sculpting, mirrored rake and undo passed.");
