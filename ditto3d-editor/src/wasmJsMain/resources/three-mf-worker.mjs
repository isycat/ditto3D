import { strFromU8, unzipSync } from "./fflate/browser.mjs";
const parser = import("./dittomat-worker.mjs");

self.onmessage = async ({ data: { request, bytes: { name, bytes } } }) => {
    try {
        const { parseThreeMfArchive, readsThreeMfEntry } = await parser;
        const entries = unzipSync(bytes, {filter: entry => readsThreeMfEntry(entry.name)});
        const mesh = parseThreeMfArchive(name, Object.keys(entries), entry => strFromU8(entries[entry]));
        const transfers = mesh.flatMap(({positions, indices, colors}) =>
            colors ? [positions.buffer, indices.buffer, colors.buffer] : [positions.buffer, indices.buffer]);
        self.postMessage({request, mesh}, transfers);
    } catch (error) {
        self.postMessage({request, error: String(error)});
    }
};
