export async function openSurface() {
    const canvas = document.createElement("canvas");
    Object.assign(canvas.style, { position: "fixed", zIndex: "-1", pointerEvents: "none" });
    const worker = new Worker(new URL("./viewport-worker.mjs", import.meta.url), {type: "module"});
    try {
        const name = await new Promise((resolve, reject) => {
            worker.onerror = event => reject(Error(event.message));
            worker.onmessage = ({ data }) => data.error ? reject(Error(data.error)) : resolve(data.name);
            const surface = canvas.transferControlToOffscreen();
            worker.postMessage({ op: "open", canvas: surface, preferGpu: !!navigator.gpu }, [surface]);
        });
        return new Surface(canvas, worker, name);
    } catch (error) {
        worker.terminate();
        throw error;
    }
}

class Surface {
    constructor(canvas, worker, name) {
        this.canvas = canvas;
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
            this.hasFrame = true;
            this.drawMs = data.drawMs;
            this.frames++;
            const time = performance.now();
            if (time - this.start >= 1000) {
                this.fps = Math.round(1000 * this.frames / (time - this.start));
                this.frames = 0;
                this.start = time;
                this.report?.(this.fps, this.drawMs);
            }
            if (this.dirty) this.schedule();
        };
        this.xray = false;
        this.dots = false;
        this.symmetry = false;
        this.hasFrame = false;
        this.drawMs = 0;
        this.fps = 0;
        this.tick = 0;
        this.frames = 0;
        this.start = performance.now();
    }
    attach(report) {
        document.body.prepend(this.canvas);
        this.report = report;
        this.invalidate();
    }
    detach() {
        this.canvas.remove();
        this.report = null;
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
    resize(w, h) {
        if (w === this.width && h === this.height) return;
        this.width = Math.max(1, w);
        this.height = Math.max(1, h);
        this.invalidate();
    }
    add(mesh) {
        this.worker.postMessage({ op: "add", mesh }, [mesh.vertices, mesh.indices, mesh.points, mesh.seams]);
        this.active = mesh.id;
        this.invalidate();
    }
    texture(slot, width, height, rgba) {
        const bytes = new Uint8Array(rgba.buffer, rgba.byteOffset, rgba.byteLength);
        this.worker.postMessage({ op: "texture", id: this.active, slot, width, height, bytes }, [bytes.buffer]);
        this.invalidate();
    }
    invalidate() {
        this.dirty = true;
        this.schedule();
    }
    select(hit) {
        this.active = hit.id;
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
            matrix: this.matrix,
            direction: this.direction,
            opacity: 1,
            xray: this.xray
        };
        Object.assign(frame, { width: this.width, height: this.height, active: this.active, dots: this.dots, symmetry: this.symmetry });
        this.inFlight = true;
        this.worker.postMessage({ op: "frame", frame });
    }
    dispose() {
        cancelAnimationFrame(this.tick);
        this.detach();
        this.worker.terminate();
    }
}
export default { openSurface, rgbaView: byteLength => new DataView(new ArrayBuffer(byteLength)) };
