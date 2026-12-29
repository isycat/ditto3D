/** A worker that a graph has made larger than this isn't kept, because its memory never shrinks. */
const KEPT_ROOM = 256 * 1024 * 1024;
let idle = null;

/** Asks a worker about a file. The answer is null when that broke the worker, or when the question was stopped. */
export default class SubstanceQuestion {
    constructor(question, file, onStep) {
        this.worker = idle ?? new Worker(new URL("./substance-worker.mjs", import.meta.url), {type: "module"});
        idle = null;
        this.answer = new Promise(resolve => { this.resolve = resolve; });
        this.worker.onmessage = ({data}) => {
            if (!data.answer) return onStep(data.done, data.all);
            const worker = this.worker;
            this.worker = null;
            if (idle || data.room > KEPT_ROOM) worker.terminate();
            else idle = worker;
            this.resolve(data.answer);
        };
        this.worker.onerror = this.worker.onmessageerror = () => this.stop();
        this.worker.postMessage({question, file}, [question.buffer, file.buffer]);
    }
    stop() {
        this.worker?.terminate();
        this.worker = null;
        this.resolve(null);
    }
}
