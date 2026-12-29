export async function openSurface(red, green, blue) {
    if (!navigator.gpu) return null;
    const canvas = document.createElement("canvas");
    Object.assign(canvas.style, { position: "fixed", zIndex: "-1", pointerEvents: "none" });
    const worker = new Worker(new URL("./viewport-worker.mjs", import.meta.url), {type: "module"});
    try {
        const name = await new Promise((resolve, reject) => {
            worker.onerror = event => reject(Error(event.message));
            worker.onmessage = ({ data }) => data.error ? reject(Error(data.error)) : resolve(data.unavailable ? null : data.name);
            worker.postMessage({ op: "open" });
        });
        if (name === null) {
            worker.terminate();
            return null;
        }
        return new Surface(canvas, worker, name, [red, green, blue, 1]);
    } catch (error) {
        worker.terminate();
        throw error;
    }
}

class Surface {
    constructor(canvas, worker, name, background) {
        this.background = background;
        this.canvas = canvas;
        this.screen = canvas.getContext("bitmaprenderer");
        this.worker = worker;
        this.name = name;
        this.width = canvas.width;
        this.height = canvas.height;
        worker.onmessage = ({ data }) => {
            this.inFlight = false;
            if (data.error) {
                this.hasFrame = false;
                console.error(data.error);
                return;
            }
            const first = !this.hasFrame;
            this.hasFrame = true;
            this.waiting?.close();
            this.waiting = data.picture;
            this.drawMs = data.drawMs;
            if (this.meshCount !== data.meshCount) {
                this.meshCount = data.meshCount;
                this.canvas.dataset.meshCount = String(data.meshCount);
            }
            this.frames++;
            const time = performance.now();
            if (time - this.start >= 1000) {
                this.fps = Math.round(1000 * this.frames / (time - this.start));
                this.frames = 0;
                this.start = time;
            }
            if (first || this.frames === 0) this.report?.(this.fps, this.drawMs);
            this.arrived?.();
            if (this.dirty) this.schedule();
        };
        this.glow = null;
        this.outline = [1, 1, 1];
        this.outlined = [];
        this.singleMesh = false;
        this.showPaint = true;
        this.showGrid = true;
        this.solo = 0;
        this.shading = 0;
        this.displacementScale = 0;
        this.dots = false;
        this.hasFrame = false;
        this.drawMs = 0;
        this.fps = 0;
        this.tick = 0;
        this.frames = 0;
        this.start = performance.now();
    }
    setBackground(red, green, blue, glow) {
        this.background = [red, green, blue, 1];
        this.glow = glow;
    }
    /** Calls [starting] when a picture is about to be drawn, and [arrived] when it is there to [show]. */
    attach(report, starting, arrived) {
        document.body.prepend(this.canvas);
        this.report = report;
        this.starting = starting;
        this.arrived = arrived;
        this.invalidate();
    }
    detach() {
        this.canvas.remove();
        this.report = this.starting = this.arrived = null;
    }
    /** Puts the newest picture on the page, together with all else that changes there in this frame of the browser. */
    show() {
        if (!this.waiting) return;
        this.screen.transferFromImageBitmap(this.waiting);
        this.waiting = null;
    }
    place(left, top, width, height) {
        Object.assign(this.canvas.style, {
            left: left + "px", top: top + "px", width: width + "px", height: height + "px"
        });
    }
    camera(matrix, x, y, z) {
        this.matrix = matrix;
        this.direction = [x, y, z];
        this.invalidate();
    }
    grid(values, orthographic) {
        this.gridUniforms = values instanceof Float32Array ? values : new Float32Array(values);
        this.orthographic = orthographic;
        new Int32Array(this.gridUniforms.buffer, this.gridUniforms.byteOffset, this.gridUniforms.length)[18] = Number(orthographic);
    }
    gridSpots(circles) {
        const spots = circles instanceof Float32Array ? circles : new Float32Array(circles);
        this.worker.postMessage({ op: "gridSpots", spots }, [spots.buffer]);
        this.invalidate();
    }
    resize(w, h) {
        if (w === this.width && h === this.height) return;
        this.width = Math.max(1, w);
        this.height = Math.max(1, h);
        this.invalidate();
    }
    versions = new Map();
    materialVersions = new Map();
    meshVersion(id) {
        return this.versions.get(BigInt(id)) ?? 0;
    }
    add(mesh) {
        const buffers = mesh.patches ? mesh.patches.map(p => p.bytes.buffer) : [mesh.vertices, mesh.indices];
        const transfer = [...buffers, mesh.points, mesh.seams];
        if (mesh.runs?.buffer) transfer.push(mesh.runs.buffer);
        this.worker.postMessage({ op: "add", mesh }, transfer);
        this.versions.set(mesh.id, mesh.version);
        this.active = mesh.id;
        this.invalidate();
    }
    /** Tells which of the materials that [texture] fills each material slot of the active mesh has. Others are let go of. */
    materials(uses) {
        const slots = Int32Array.from(uses);
        this.materialVersions.get(this.active)?.splice(Math.max(...slots) + 1);
        this.worker.postMessage({ op: "materials", id: this.active, uses: slots }, [slots.buffer]);
        this.invalidate();
    }
    texture(material, slot, width, height, rgba) {
        const all = this.materialVersions.get(this.active) ?? [];
        const versions = all[material] ??= [];
        if (rgba?.version && versions[slot] === rgba.version) return;
        const update = rgba?.upload ? rgba.upload(versions[slot]) :
            {bytes: rgba && new Uint8Array(rgba.buffer, rgba.byteOffset, rgba.byteLength)};
        this.worker.postMessage({ op: "texture", id: this.active, material, slot, width, height, ...update },
            update.bytes ? [update.bytes.buffer] : []);
        versions[slot] = rgba?.version;
        this.materialVersions.set(this.active, all);
        this.invalidate();
    }
    cursor(vertices) {
        this.cursorVertices = vertices instanceof Float32Array ? vertices : new Float32Array(vertices);
        this.invalidate();
    }
    overlays(symmetry, foreground) {
        const planes = symmetry instanceof Float32Array ? symmetry : new Float32Array(symmetry);
        const lines = foreground instanceof Float32Array ? foreground : new Float32Array(foreground);
        this.worker.postMessage({ op: "overlays", planes, lines }, [planes.buffer, lines.buffer]);
        this.invalidate();
    }
    litFaces(vertices) {
        const faces = vertices ?? new Float32Array();
        this.worker.postMessage({ op: "litFaces", faces }, [faces.buffer]);
        this.invalidate();
    }
    invalidate() {
        this.dirty = true;
        this.schedule();
    }
    select(id) {
        this.active = id === null ? null : BigInt(id);
        this.invalidate();
    }
    setOutlined(ids, red, green, blue) {
        this.outlined = ids.map(BigInt);
        this.outline = [red, green, blue];
        this.invalidate();
    }
    remove(id) {
        this.versions.delete(BigInt(id));
        this.materialVersions.delete(BigInt(id));
        this.worker.postMessage({ op: "remove", id: BigInt(id) });
        this.invalidate();
    }
    visible(id, visible) {
        this.worker.postMessage({ op: "visible", id: BigInt(id), visible });
        this.invalidate();
    }
    /** Tells which material slots of a mesh don't show their faces from behind. */
    hiddenBacks(id, slots) {
        this.worker.postMessage({ op: "hiddenBacks", id: BigInt(id), slots: Int32Array.from(slots) });
        this.invalidate();
    }
    schedule() {
        if (!this.tick) this.tick = requestAnimationFrame(() => {
            this.tick = 0;
            if (this.dirty && this.matrix && this.report && !this.inFlight) {
                this.dirty = false;
                this.draw();
            }
        });
    }
    draw() {
        const frame = {
            background: this.background,
            glow: this.glow,
            outline: this.outline,
            outlined: this.outlined,
            matrix: this.matrix,
            grid: this.gridUniforms,
            showGrid: this.showGrid,
            orthographic: this.orthographic,
            solo: this.solo,
            singleMesh: this.singleMesh,
            showPaint: this.showPaint,
            shading: this.shading,
            displacementScale: this.displacementScale
        };
        Object.assign(frame, { width: this.width, height: this.height, active: this.active, dots: this.dots });
        this.inFlight = true;
        this.starting?.();
        const cursor = this.cursorVertices;
        this.cursorVertices = undefined;
        this.worker.postMessage({ op: "frame", frame, cursor }, cursor ? [cursor.buffer] : []);
    }
    dispose() {
        cancelAnimationFrame(this.tick);
        this.detach();
        this.worker.terminate();
    }
}
export default {
    openSurface,
    rgbaView: byteLength => new DataView(new ArrayBuffer(byteLength)),
    rgbaInts: pixelCount => new Int32Array(pixelCount),
};
