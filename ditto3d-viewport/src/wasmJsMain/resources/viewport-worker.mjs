const loading = import("./ditto3d-viewport-worker.mjs");
const bytes = array => new Uint8Array(array.buffer ?? array, array.byteOffset ?? 0, array.byteLength);
const join = (first, second) => {
    if (first.length === 0) return second;
    if (second.length === 0) return first;
    const both = new Float32Array(first.length + second.length);
    both.set(first);
    both.set(second, first.length);
    return both;
};

let renderer, foreground = new Float32Array(), cursor = new Float32Array(), firstFrame = true, rectScratch = new Int32Array(64);

// The page shows the pictures itself, so that what it draws over a picture changes in the same moment.
const canvas = new OffscreenCanvas(1, 1);

async function initialize() {
    const name = await renderer.openViewport(canvas);
    postMessage(name === null || name === undefined ? { unavailable: true } : { name: "WebGPU" });
}

function upload(mesh) {
    if (mesh.patches) for (const patch of mesh.patches) renderer.moveVertices(mesh.id, patch.offset, patch.bytes);
    else renderer.setMesh(mesh.id, bytes(mesh.vertices), bytes(mesh.indices), mesh.runs ?? new Int32Array(), mesh.runs?.length ?? 0);
    renderer.setMeshOverlays(mesh.id, bytes(mesh.points), bytes(mesh.seams));
}

function texture({ id, material, slot, width, height, bytes: rgba, rects }) {
    if (!rgba) renderer.removeTexture(id, material, slot);
    else if (rects) {
        const len = rects.length * 4;
        if (rectScratch.length < len) rectScratch = new Int32Array(len);
        const packed = rectScratch.subarray(0, len);
        for (let i = 0; i < rects.length; i++) {
            const r = rects[i];
            const b = i * 4;
            packed[b] = r.x;
            packed[b + 1] = r.y;
            packed[b + 2] = r.width;
            packed[b + 3] = r.height;
        }
        renderer.updateTexture(id, material, slot, packed, rgba);
    }
    else renderer.setTexture(id, material, slot, width, height, rgba);
}

async function draw(frame, moved) {
    const start = performance.now();
    if (moved) {
        cursor = moved;
        renderer.setTopLines(bytes(join(foreground, cursor)));
    }
    renderer.drawViewport(frame, frame.matrix, frame.grid, frame.active ?? 0n);
    if (firstFrame) {
        await renderer.finishDrawing();
        firstFrame = false;
    }
    const picture = canvas.transferToImageBitmap();
    postMessage({ drawMs: performance.now() - start, meshCount: renderer.meshCount(), picture }, [picture]);
}

self.onmessage = async ({ data }) => {
    try {
        renderer ??= await loading;
        switch (data.op) {
            case "open": await initialize(); break;
            case "add": upload(data.mesh); break;
            case "overlays":
                foreground = data.lines;
                renderer.setSymmetryPlanes(bytes(data.planes));
                renderer.setTopLines(bytes(join(foreground, cursor)));
                break;
            case "litFaces": renderer.setLitFaces(bytes(data.faces)); break;
            case "gridSpots": renderer.setGridSpots(data.spots, data.spots.length); break;
            case "visible": renderer.setMeshVisible(data.id, data.visible); break;
            case "remove": renderer.removeMesh(data.id); break;
            case "texture": texture(data); break;
            case "materials": renderer.setMaterials(data.id, data.uses, data.uses.length); break;
            case "hiddenBacks": renderer.setHiddenBacks(data.id, data.slots, data.slots.length); break;
            case "frame": await draw(data.frame, data.cursor); break;
            case "close": renderer.closeViewport(); close(); break;
        }
    } catch (error) {
        postMessage({ error: String(error) });
    }
};
