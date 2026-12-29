import { materialGraphs } from "./material-graph.mjs";
import { withAllocation } from "./scene-files.mjs";

const evaluator = import("./dittomat-worker.mjs");
let graphs;

async function loadGraphs() {
    const response = await fetch(new URL("dittomesh_wasm.wasm", import.meta.url));
    if (!response.ok) throw Error(response.statusText);
    const {instance} = await WebAssembly.instantiateStreaming(response);
    return materialGraphs(instance.exports, withAllocation);
}

self.onmessage = async ({data: {request, bytes}}) => {
    try {
        const {evaluateMaterial} = await evaluator;
        // Kotlin evaluates synchronously, so the kernel has to be there before it starts.
        graphs ??= loadGraphs();
        const kernel = await graphs;
        // Baked maps go straight to the kernel, because copying them through Kotlin is slow.
        self.materialGraphs = {evaluate: (...args) => kernel.evaluate(...args.slice(0, -1), bytes.baked ?? args.at(-1))};
        const channels = evaluateMaterial(bytes.material, bytes.channel, bytes.size);
        self.postMessage({request, mesh: channels}, channels.filter(Boolean).map(array => array.buffer));
    } catch (error) {
        self.postMessage({request, error: String(error)});
    }
};
