import { RequestWorker } from "./request-worker.mjs";

export default class MaterialWorker extends RequestWorker {
    constructor() { super(new URL("./material-worker.mjs", import.meta.url)); }
    evaluate(material, channel, size, baked) {
        return this.command("evaluate", {material, channel, size, baked}, baked?.map(map => map.rgba.buffer) ?? []);
    }
}
