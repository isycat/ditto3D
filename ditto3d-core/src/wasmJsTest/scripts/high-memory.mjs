// Runs the other scripts with every kernel address past 2 GB, where wasm hands them to JavaScript as negative numbers.
const HALF_GB = 512 * 1024 * 1024;
const instantiate = WebAssembly.instantiate;
WebAssembly.instantiate = async (...args) => {
    const result = await instantiate(...args);
    const kernel = result.instance.exports;
    for (let i = 0; i < 4; i++) kernel.dm_wasm_alloc(HALF_GB);
    if (kernel.dm_wasm_alloc(1 << 20) >= 0) throw Error("The kernel's memory is still below 2 GB");
    return result;
};
await import(`./${arguments[1]}`);
