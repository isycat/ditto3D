export class WorkerScene {
    constructor() {
        this.requests = new Map();
        this.sequence = 0;
        this.worker = new Worker(new URL("./scene-worker.mjs", import.meta.url), {
            type: "module"
        });
        this.worker.onmessage = ({
            data
        }) => {
            const task = this.requests.get(data.request);
            if (!task) return;
            this.requests.delete(data.request);
            if (data.error) task.reject(Error(data.error));
            else task.resolve(data.mesh);
        };
        this.worker.onerror = e => this.close(Error(e.message));
        this.worker.onmessageerror = () => this.close(Error("Invalid worker response"));
    }
    raycast(ray) {
        return this.command("raycast", ray);
    }
    exportMesh(id, format) {
        return this.command("export", { id: BigInt(id), format });
    }
    command(op, bytes) {
        if (!this.worker) return Promise.reject(Error("Scene closed"));
        return new Promise((resolve, reject) => {
            const request = ++this.sequence;
            this.requests.set(request, {
                resolve,
                reject
            });
            try {
                this.worker.postMessage({
                    request,
                    op,
                    bytes
                }, ArrayBuffer.isView(bytes) ? [bytes.buffer] : []);
            } catch (e) {
                this.requests.delete(request);
                reject(e);
            }
        });
    }
    close(reason = Error("Scene closed")) {
        this.worker?.terminate();
        this.worker = null;
        for (const task of this.requests.values()) task.reject(reason);
        this.requests.clear();
    }
}
export default WorkerScene;
