/** What a request fails with that its scene can no longer answer. Nobody is told about it. */
const closed = () => Object.assign(Error("Scene closed"), { name: "AbortError" });

export class RequestWorker {
    constructor(url) {
        this.requests = new Map();
        this.sequence = 0;
        this.worker = new Worker(url, {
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
    command(op, bytes, transfers = ArrayBuffer.isView(bytes) ? [bytes.buffer] : []) {
        if (!this.worker) return Promise.reject(closed());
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
                }, transfers);
            } catch (e) {
                this.requests.delete(request);
                reject(e);
            }
        });
    }
    close(reason = closed()) {
        this.worker?.terminate();
        this.worker = null;
        for (const task of this.requests.values()) task.reject(reason);
        this.requests.clear();
    }
}
