const evaluator = import("./dittomat-worker.mjs");

self.onmessage = async ({data: {request, bytes}}) => {
    try {
        const {evaluateMaterial} = await evaluator;
        const channels = evaluateMaterial(bytes.material, bytes.channel, bytes.size);
        self.postMessage({request, mesh: channels}, channels.filter(Boolean).map(array => array.buffer));
    } catch (error) {
        self.postMessage({request, error: String(error)});
    }
};
