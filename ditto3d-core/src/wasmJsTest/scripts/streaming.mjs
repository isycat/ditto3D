import {applyPaintUpdate} from "../../wasmJsMain/resources/paint-snapshot.mjs";

const wasm = readbuffer(arguments[0]);
globalThis.self = globalThis;
globalThis.TextDecoder ??= class { decode(bytes) { return String.fromCharCode(...bytes); } };
globalThis.URL ??= class { constructor(path) { this.pathname = path; } };
globalThis.fetch = async () => ({ok: true});
WebAssembly.instantiateStreaming = async () => WebAssembly.instantiate(wasm);
await import("../../wasmJsMain/resources/scene-worker.mjs");

let request = 0, transferred = 0, uploaded = 0;
function send(op, bytes) {
    return new Promise((resolve, reject) => {
        self.postMessage = (reply, buffers = []) => {
            transferred = buffers.reduce((sum, b) => sum + b.byteLength, 0);
            if (reply.error) reject(Error(reply.error));
            else resolve(reply.mesh);
        };
        self.onmessage({data: {request: ++request, op, bytes}});
    });
}
function check(test, why) { if (!test) throw Error(why); }
function same(a, b) { return a.length === b.length && a.every((v, i) => v === b[i]); }

// What the renderer keeps on the GPU, as plain arrays.
function writeVertices(vertices, patches) {
    for (const {offset, bytes} of patches) {
        uploaded += bytes.byteLength;
        vertices.set(bytes, offset);
    }
}
function writeRects(texture, bytes, rects) {
    const stride = Math.sqrt(texture.length / 4) * 4;
    let start = 0;
    for (const {x, y, width, height} of rects) {
        for (let row = 0; row < height; row++, start += width * 4) {
            texture.set(bytes.subarray(start, start + width * 4), (y + row) * stride + x * 4);
        }
    }
    check(start === bytes.byteLength, "texture layout");
    uploaded += start;
}
for (const size of [512, 1024]) {
    await checkPaint(size);
}

// The page takes the small copy of a slider's live preview as textures that the renderer can upload.
async function checkLivePreview(mesh) {
    globalThis.Worker = class {
        postMessage(data) {
            self.postMessage = reply => this.onmessage({data: reply});
            self.onmessage({data});
        }
    };
    const {WorkerScene} = await import("../../wasmJsMain/resources/scene-actor.mjs");
    const {width, height, maps} = await new WorkerScene().paintCommand(String(mesh), "liveRgba", [64]);
    check(maps.length && maps.every(map => map.upload().bytes.length === width * height * 4), "live preview textures");
}

async function checkPaint(size) {
    const mesh = BigInt(await send("primitive", {symbol: "cube", parameters: [2]}));
    const paint = (command,...args) => send("paintCommand", {mesh, command, args});
    await paint("create", size, await paint("prepare", .95, .02), 0);
    const fill = await paint("fill", .4,.45,.5,1,.2,.4,0);
    const layer = await paint("paint");
    let maps = applyPaintUpdate(null, await paint("streamRgba"));
    const gpu = maps.map(m => m.upload().bytes);
    const fullBytes = transferred;
    check(fullBytes === size*size*16, "initial upload");
    const original = maps[0];
    for (const x of [.2, .4]) {
        await send("paintCommand", {mesh, command:"dabs2d",
            args:[layer,0,0,0,0,0,1,0,1,0,0,.4,.5,.015,1,0,0,0,1], maps:[Float32Array.of(x,.2,.8,.8)]});
        const update = await paint("streamRgba");
        const next = applyPaintUpdate(maps, update);
        uploaded = 0;
        next.forEach((m, slot) => {
            if (m === maps[slot]) return;
            const {rects, bytes} = m.upload(maps[slot].version);
            writeRects(gpu[slot], bytes, rects);
        });
        print("Paint bytes worker/GPU/full", transferred, uploaded, fullBytes);
        check(uploaded > 0 && uploaded === transferred && uploaded < fullBytes/4, "paint transfer budget");
        maps = next;
    }
    await paint("streamRgba");
    check(transferred === 0, "clean paint upload");
    const fresh = await paint("snapshotRgba");
    fresh.maps.forEach((pixels, slot) => {
        const expected = new Uint8Array(pixels.buffer);
        check(same(expected, gpu[slot]), "GPU paint mismatch " + slot);
        check(same(expected, maps[slot].upload().bytes), "missed frame recovery " + slot);
    });
    check(!same(original.upload().bytes, gpu[0]), "paint unchanged");
    await paint("streamRgba");
    await paint("brush", 0,0,0, 0,0,0,1, .5, 0,0,0,1,1, 0);
    await paint("begin", layer);
    for (const x of [0, .1]) {
        const hits = await send("paintCommand", {mesh, command:"ribbon",
            args:[layer,31,0,0,1,1,.1,.3,.5,.05,1,0,0,0,0,0,1,1,0,1,0,0,0,0],
            maps:[Float32Array.of(x,0,1,x+.05,0,1)]});
        const step = await paint("streamRgba");
        const area = step.rects.reduce((sum, r) => sum + r.width * r.height, 0);
        print("3D paint bytes", transferred, "dirty pixels", area);
        // Three active maps, including the normal tiles and the kernel's UV gutter padding.
        const limit = size === 512 ? fullBytes / 2 : fullBytes / 4;
        check(hits && area && transferred === area * 12 && transferred < limit, "3D drag budget");
        maps = applyPaintUpdate(maps, step);
    }
    await paint("end");
    const reference = await paint("snapshot");
    reference.maps.forEach((pixels, slot) => {
        check(pixels.every((v, i) => maps[slot].argbAt(i) === v), "UV preview mismatch " + slot);
    });
    await paint("reproject", 128, 1, 1);
    const resized = await paint("streamRgba");
    check(resized.width === 128 && resized.maps.every(m => m.length === 128*128), "resize baseline");
    const coat = Uint8Array.of(67, 111, 97, 116);
    await send("paintCommand", {mesh, command:"channel", args:[], maps:[coat]});
    await send("paintCommand", {mesh, command:"fillCustom", args:[fill,.8,.8,.8,1], maps:[coat]});
    const lobes = await paint("streamRgba");
    check(lobes.maps.length === 5 && (lobes.maps[4][0] & 255) === 204, "OpenPBR baseline");
    await checkLivePreview(mesh);
    await paint("release");
}

const id = BigInt(await send("primitive", {symbol: "grid", parameters: [2,2,192,192]}));
const surface = version => send("surfaceSnapshot", {id,version});
await send("meshOperation", {op:"setMode", id, parameters:[2]});
const first = await surface(0);
const vertices = new Uint8Array(first.vertices);
const clean = await surface(first.version);
check(clean.patches.length === 0 && transferred === 0, "clean mesh upload");
const brush = [0,0,0, 0,1,0, 0,0,.08,.4,0,0,0,1,1,1, 0,0,0,.5,.1,0];
await send("input", {op:"sculpt", id, args:brush});
const changed = await surface(clean.version);
check(changed.patches && !changed.indices, "sculpt replaced geometry");
uploaded = 0;
writeVertices(vertices, changed.patches);
print("Sculpt bytes worker/GPU/full VBO", transferred, uploaded, vertices.length);
check(uploaded > 0 && uploaded === transferred && uploaded < vertices.length/4, "mesh transfer budget");
const restored = await surface(clean.version);
check(same(vertices, new Uint8Array(restored.vertices)), "sculpt differs from full snapshot");
await send("input", {op:"endStroke", id, args:[]});
await send("meshOperation", {op:"subdivide", id, parameters:[1]});
check((await surface(restored.version)).indices.byteLength > first.indices.byteLength, "topology change");
print("Streaming budgets and full snapshot parity passed.");
