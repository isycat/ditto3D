import { RequestWorker } from "./request-worker.mjs";

export default class ThreeMfWorker extends RequestWorker {
    constructor() { super(new URL("./three-mf-worker.mjs", import.meta.url)); }
    parse(name, bytes) { return this.command("parse", {name, bytes}, [bytes.buffer]); }
}
