import { createGpu } from "./viewport-gpu.mjs";

let backend, canvas, symmetryPlane, hasEmissive = false;
let firstFrame = true;
let cursorBatch, extraLines;
const meshes = new Map();
const hidden = new Set();

async function initialize(message) {
    canvas = message.canvas;
    backend = await createGpu(canvas);
    if (!backend) {
        postMessage({ unavailable: true });
        return;
    }
    postMessage({ name: backend.name });
}

function upload(mesh) {
    const previous = meshes.get(mesh.id);
    function geometry(key, shape, data, indices) {
        const old = previous?.[key];
        if (old && !data.byteLength && !old.count) return old;
        const batch = backend.geometry(shape, data, indices);
        if (old) backend.replace(old, batch);
        return batch;
    }
    const surface = mesh.patches ? previous.surface : geometry("surface", "mesh", mesh.vertices, mesh.indices);
    if (mesh.patches) backend.updateVertices(surface, mesh.patches);
    meshes.set(mesh.id, {
        surface,
        points: geometry("points", "point", mesh.points),
        seams: geometry("seams", "line", mesh.seams)
    });
}

async function draw(frame, cursor) {
    const start = performance.now();
    if (canvas.width !== frame.width) canvas.width = frame.width;
    if (canvas.height !== frame.height) canvas.height = frame.height;
    backend.begin(frame);
    const active = meshes.get(frame.active);
    function* visible() {
        if (frame.singleMesh) {
            if (active) yield active;
        } else {
            for (const [id, mesh] of meshes) if (!hidden.has(id)) yield mesh;
        }
    }
    for (const mesh of visible()) backend.draw(mesh.surface, frame, true);
    for (const mesh of visible()) backend.draw(mesh.surface, frame, false);
    if (frame.grid) backend.grid(frame.grid);
    if (frame.dots && active && !hidden.has(frame.active)) {
        backend.draw(active.seams, frame, false);
        backend.draw(active.points, frame, false);
    }
    if (symmetryPlane) backend.draw(symmetryPlane, frame, false);
    if (extraLines) backend.foreground(extraLines);
    cursorBatch = backend.foreground(cursorBatch, cursor);
    backend.end(frame, hasEmissive && frame.shading !== 3 ? visible() : null);
    if (firstFrame) {
        await backend.submitted();
        firstFrame = false;
    }
    postMessage({ drawMs: performance.now() - start, meshCount: meshes.size });
}

self.onmessage = async ({ data }) => {
    try {
        switch (data.op) {
            case "open": await initialize(data); break;
            case "add": upload(data.mesh); break;
            case "overlays":
                if (symmetryPlane) backend.release(symmetryPlane);
                if (extraLines) backend.release(extraLines);
                symmetryPlane = data.planes.length ? backend.geometry("sym_plane", data.planes) : null;
                extraLines = data.lines.length ? backend.geometry("line", data.lines) : null;
                break;
            case "visible":
                if (data.visible) hidden.delete(data.id); else hidden.add(data.id);
                break;
            case "remove": {
                const mesh = meshes.get(data.id);
                if (mesh) Object.values(mesh).forEach(batch => backend.release(batch));
                meshes.delete(data.id);
                hidden.delete(data.id);
                break;
            }
            case "texture": {
                const mesh = meshes.get(data.id);
                if (mesh) {
                    backend.texture(mesh.surface, data.slot, data.width, data.height, data.bytes, data.rects);
                    if (data.slot === 2 && data.bytes) hasEmissive = true;
                }
                break;
            }
            case "frame": await draw(data.frame, data.cursor); break;
            case "close": backend.dispose(); close(); break;
        }
    } catch (error) {
        postMessage({ error: String(error) });
    }
};
