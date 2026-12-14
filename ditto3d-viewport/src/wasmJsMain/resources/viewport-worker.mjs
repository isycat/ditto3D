import { createGpu } from "./viewport-gpu.mjs";
import { createGl } from "./viewport-gl.mjs";
import { plane } from "./viewport-layout.mjs";

let backend, canvas, symmetryPlane, hasEmissive = false;
const meshes = new Map();

async function initialize(message) {
    canvas = message.canvas;
    if (message.preferGpu && navigator.gpu) {
        try {
            backend = await createGpu(canvas);
        } catch (error) {
            console.warn(error);
        }
    }
    backend ??= await createGl(canvas);
    symmetryPlane = backend.geometry("sym_plane", plane);
    postMessage({ name: backend.name });
}

function upload(mesh) {
    const next = {
        surface: backend.geometry("mesh", mesh.vertices, mesh.indices),
        points: backend.geometry("point", mesh.points),
        seams: backend.geometry("line", mesh.seams)
    };
    const previous = meshes.get(mesh.id);
    if (previous) {
        for (const key of ["surface", "seams", "points"]) backend.replace(previous[key], next[key]);
    }
    meshes.set(mesh.id, next);
}

function draw(frame) {
    const start = performance.now();
    if (canvas.width !== frame.width) canvas.width = frame.width;
    if (canvas.height !== frame.height) canvas.height = frame.height;
    backend.begin(frame);
    for (const mesh of meshes.values()) backend.draw(mesh.surface, frame, true);
    for (const mesh of meshes.values()) backend.draw(mesh.surface, frame, false);
    const active = meshes.get(frame.active);
    if (frame.dots && active) {
        backend.draw(active.seams, frame, false);
        backend.draw(active.points, frame, false);
    }
    if (frame.symmetry) backend.draw(symmetryPlane, frame, false);
    backend.end(frame, hasEmissive && !frame.xray ? meshes.values() : null);
    postMessage({ drawMs: performance.now() - start });
}

self.onmessage = async ({ data }) => {
    try {
        switch (data.op) {
            case "open": await initialize(data); break;
            case "add": upload(data.mesh); break;
            case "texture": {
                const mesh = meshes.get(data.id);
                if (mesh) {
                    backend.texture(mesh.surface, data.slot, data.width, data.height, data.bytes);
                    if (data.slot === 2) hasEmissive = true;
                }
                break;
            }
            case "frame": draw(data.frame); break;
            case "close": backend.dispose(); close(); break;
        }
    } catch (error) {
        postMessage({ error: String(error) });
    }
};
