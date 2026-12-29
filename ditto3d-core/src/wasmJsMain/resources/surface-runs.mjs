/**
 * Copies the triangles of a surface out of the kernel, sorted by material, with one run for each: [material, first index,
 * number of indices, ...]. [view] is its `DmSurfaceRenderView`.
 */
export function surfaceTriangles(memory, view) {
    const triangles = view.getUint32(16, true);
    const indices = new Uint32Array(memory, view.getUint32(4, true), triangles * 3);
    const slotsAt = view.getUint32(8, true);
    if (!slotsAt) {
        return {
            indices: indices.slice().buffer,
            runs: triangles ? Int32Array.of(0, 0, triangles * 3) : new Int32Array(0),
        };
    }
    const slots = new Uint32Array(memory, slotsAt, triangles);
    const counts = [];
    for (let t = 0; t < triangles; t++) {
        const slot = slots[t];
        counts[slot] = (counts[slot] ?? 0) + 1;
    }
    const runs = [], next = [];
    let first = 0;
    counts.forEach((count, slot) => {
        runs.push(slot, first * 3, count * 3);
        next[slot] = first;
        first += count;
    });
    if (runs.length <= 3) return {indices: indices.slice().buffer, runs: Int32Array.from(runs)};
    const sorted = new Uint32Array(indices.length);
    for (let t = 0; t < triangles; t++) {
        const to = next[slots[t]]++ * 3;
        const src = t * 3;
        sorted[to] = indices[src];
        sorted[to + 1] = indices[src + 1];
        sorted[to + 2] = indices[src + 2];
    }
    return {indices: sorted.buffer, runs: Int32Array.from(runs)};
}
