const NODE_INTS = 6;
const NODE_WORDS = 18;
const MESH_MAP_WORDS = 4;

/** Evaluates material graphs with the kernel, whose runner keeps the results of finished nodes. */
export function materialGraphs(kernel, withAllocation) {
    const runner = kernel.dm_mat_graph_eval_create();

    // Allocations may move the kernel's memory, so views are only taken after the last one.
    function allocated(sizes, action, pointers = []) {
        if (pointers.length === sizes.length) return action(pointers);
        const size = sizes[pointers.length];
        if (!size) return allocated(sizes, action, [...pointers, 0]);
        return withAllocation(kernel, size, pointer => allocated(sizes, action, [...pointers, pointer]));
    }

    return {
        /**
         * `ints` holds the kind and inputs of each node, `floats` its parameters followed by the function programs.
         * `maps` lists mesh maps as {kind, width, height, rgba}. Returns null if the evaluation failed.
         */
        evaluate(size, count, ints, floats, outputs, maps) {
            const parameters = count * (NODE_WORDS - NODE_INTS);
            const programs = floats.subarray(parameters);
            const image = size * size * 4;
            const sizes = [
                count * NODE_WORDS * 4, outputs.byteLength, programs.byteLength, maps.length * MESH_MAP_WORDS * 4,
                image, image, image, image, ...maps.map(map => map.rgba.byteLength),
            ];
            return allocated(sizes, ([nodesAt, outputsAt, programsAt, mapsAt, base, aorm, emissive, normal, ...pixels]) => {
                const words = new Int32Array(kernel.memory.buffer);
                const numbers = new Float32Array(kernel.memory.buffer);
                for (let node = 0; node < count; node++) {
                    const at = nodesAt / 4 + node * NODE_WORDS;
                    words.set(ints.subarray(node * NODE_INTS, (node + 1) * NODE_INTS), at);
                    const from = node * (NODE_WORDS - NODE_INTS);
                    numbers.set(floats.subarray(from, from + NODE_WORDS - NODE_INTS), at + NODE_INTS);
                }
                words.set(outputs, outputsAt / 4);
                if (programsAt) numbers.set(programs, programsAt / 4);
                maps.forEach((map, index) => {
                    numbers.set(map.rgba, pixels[index] / 4);
                    words.set([map.kind, map.width, map.height, pixels[index]], mapsAt / 4 + index * MESH_MAP_WORDS);
                });
                const flags = kernel.dm_mat_graph_eval(
                    runner, size, nodesAt, count, outputsAt, programsAt, programs.length, mapsAt, maps.length, 0,
                    base, aorm, emissive, normal,
                );
                if (flags < 0) return null;
                const copy = at => new Int32Array(kernel.memory.buffer, at, size * size).slice();
                return [copy(base), copy(aorm), flags & 1 ? copy(emissive) : null, flags & 2 ? copy(normal) : null];
            });
        },
    };
}
