// Runs the reader of .sbsar files (substance/importer). It has the worker to itself, which is thrown away when a file breaks it.
const loaded = (async () => {
    const env = {progress: (done, all) => postMessage({done, all})};
    const response = await fetch(new URL("./ditto3d_substance.wasm", import.meta.url));
    return (await WebAssembly.instantiateStreaming(response, {env})).instance.exports;
})();

onmessage = async ({data: {question, file}}) => {
    const reader = await loaded;
    const given = [question, file].flatMap(bytes => {
        const at = reader.substance_room(bytes.length);
        new Uint8Array(reader.memory.buffer).set(bytes, at);
        return [at, bytes.length];
    });
    const length = reader.substance_answer(...given);
    const answer = new Uint8Array(reader.memory.buffer).slice(reader.substance_answer_at(), reader.substance_answer_at() + length);
    postMessage({answer, room: reader.memory.buffer.byteLength}, [answer.buffer]);
};
onunhandledrejection = event => { throw event.reason; };
