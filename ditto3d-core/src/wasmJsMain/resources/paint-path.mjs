// Lays a stroke's dabs on the mesh along the path the pointer took: `tracePaintPath` in PaintPath.kt, for the browser's
// scene worker, where each ray would otherwise be a message. Keep them alike.
const MAX_SPLITS = 9;
const FINE_SPLITS = 3;
const STRAIGHT_RADII = 0.2;
const OFF_MESH_SPLITS = 3;
const CLOSE_RADII = 0.5;
const SAME_SURFACE_RATIO = 0.75;
const MAX_DABS_PER_SAMPLE = 192;
const MOST_DABS_PER_SAMPLE = 4096;
const MAX_RUN_DABS = 256;

const START_VALUES = 14;
const SAMPLE_VALUES = 11;

/** Reads what `pathValues` in Ditto3dPaintController.wasmJs.kt packs: where the stroke has got to, then each place passed. */
export function readPaintPath(values) {
    const start = {
        ray: [values[0], values[1], values[2], values[3], values[4], values[5]],
        hit: values[6] ? [values[7], values[8], values[9]] : null,
        sinceDab: values[10],
        lastDab: [values[11], values[12], values[13]],
    };
    const samples = [];
    for (let at = START_VALUES; at < values.length; at += SAMPLE_VALUES) {
        const radius = values[at + 6];
        const strength = values[at + 7];
        const alpha = values[at + 8];
        const eraser = values[at + 9];
        const spacing = values[at + 10];
        samples.push({
            ray: [values[at], values[at + 1], values[at + 2], values[at + 3], values[at + 4], values[at + 5]],
            pen: {radius, strength, alpha, eraser},
            radius,
            spacing,
        });
    }
    return {start, samples};
}

const distance = (a, b) => {
    const dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
    return Math.sqrt(dx * dx + dy * dy + dz * dz);
};
/** Squared distance from `p` to the segment between `a` and `b`. */
function awayFromLineSq(p, a, b) {
    const wx = b[0] - a[0], wy = b[1] - a[1], wz = b[2] - a[2];
    const along = wx * wx + wy * wy + wz * wz;
    const share = along > 0 ? (wx * (p[0] - a[0]) + wy * (p[1] - a[1]) + wz * (p[2] - a[2])) / along : 0;
    const t = share <= 0 ? 0 : (share >= 1 ? 1 : share);
    const dx = p[0] - (a[0] + wx * t), dy = p[1] - (a[1] + wy * t), dz = p[2] - (a[2] + wz * t);
    return dx * dx + dy * dy + dz * dz;
}

const samePen = (a, b) => a.radius === b.radius && a.strength === b.strength && a.alpha === b.alpha && a.eraser === b.eraser;

/** The ray halfway between two that the same camera sent: they share an origin in perspective and a direction without it. */
function midway(a, b) {
    const dx = a[3] + b[3], dy = a[4] + b[4], dz = a[5] + b[5];
    const length = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
    const inv = 1 / length;
    return [(a[0] + b[0]) * 0.5, (a[1] + b[1]) * 0.5, (a[2] + b[2]) * 0.5, dx * inv, dy * inv, dz * inv];
}

const LEAST_FACING = 1e-3;

/** The way along the surface at a node for a pointer that goes from the ray `a` to the ray `b`, or null where it is seen from its edge. */
function wayAlong({ray, hit}, a, b) {
    const ix = ray[3], iy = ray[4], iz = ray[5];
    const n = hit.normal;
    const facing = ix * n[0] + iy * n[1] + iz * n[2];
    if (Math.abs(facing) < LEAST_FACING) return null;
    const far = distance(ray, hit.pos);
    const sx = b[0] - a[0] + (b[3] - a[3]) * far;
    const sy = b[1] - a[1] + (b[4] - a[4]) * far;
    const sz = b[2] - a[2] + (b[5] - a[5]) * far;
    const scale = (sx * n[0] + sy * n[1] + sz * n[2]) / facing;
    const wx = sx - ix * scale, wy = sy - iy * scale, wz = sz - iz * scale;
    return (wx !== 0 || wy !== 0 || wz !== 0) ? [wx, wy, wz] : null;
}

/**
 * `cast` takes a ray and answers `{pos, normal, triIndex}`, or null where it misses. The `landings` of a run have the way the stroke goes
 * at each dab that lands on the mesh, by its place in `points`: the dab before it lies on another part, or there is none.
 */
export function tracePaintPath(start, samples, everyDab, cast) {
    const runs = [];
    let sinceDab = start.sinceDab;
    let lastDab = start.lastDab;

    const nodeAt = ray => {
        const hit = cast(ray);
        return {ray, hit, pos: hit?.pos ?? null};
    };

    function follow(a, b, radius, splits, wider, strands) {
        const gap = a.pos && b.pos ? distance(a.pos, b.pos) : Infinity;
        const offMesh = !a.pos && !b.pos;
        const done = splits === 0 || gap <= radius * CLOSE_RADII || (offMesh && splits <= MAX_SPLITS - OFF_MESH_SPLITS);
        if (!done) {
            const middle = nodeAt(midway(a.ray, b.ray));
            // A tiny brush would split on and on. Where the surface runs straight, that tells it nothing more.
            const straightLim = radius * STRAIGHT_RADII;
            const straight = splits <= FINE_SPLITS && a.pos && b.pos && middle.pos
                && awayFromLineSq(middle.pos, a.pos, b.pos) <= straightLim * straightLim;
            if (!straight) {
                follow(a, middle, radius, splits - 1, gap, strands);
                follow(middle, b, radius, splits - 1, gap, strands);
                return;
            }
        }
        // Halving the way halves the gap on one surface, however steep, but not from one part to another.
        const joined = gap <= radius * CLOSE_RADII || (gap < Infinity && gap <= wider * SAME_SURFACE_RATIO);
        if (!b.pos || !joined) strands.push([]);
        if (b.pos) strands[strands.length - 1].push(b);
    }

    function dabsAlong(strand, spacing, landing) {
        const dabs = [];
        if (landing) {
            dabs.push(strand[0]);
            sinceDab = 0;
        }
        for (let i = 1; i < strand.length; i++) {
            const from = strand[i - 1], to = strand[i];
            const fx = from[0], fy = from[1], fz = from[2];
            const dx = to[0] - fx, dy = to[1] - fy, dz = to[2] - fz;
            const length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            let along = spacing - sinceDab;
            while (along <= length) {
                const t = length > 0 ? Math.min(1, Math.max(0, along / length)) : 0;
                dabs.push([fx + dx * t, fy + dy * t, fz + dz * t]);
                along += spacing;
            }
            sinceDab = Math.max(0, length - (along - spacing));
        }
        return dabs;
    }

    function addRun(dabs, pen, triIndex, from, way) {
        if (!dabs.length) return;
        lastDab = dabs[dabs.length - 1];
        const previous = runs[runs.length - 1];
        if (!everyDab) {
            runs.length = 0;
            runs.push({points: [lastDab], pen, triIndex, from: null, landings: new Map()});
        } else if (previous && samePen(previous.pen, pen) && previous.points.length + dabs.length <= MAX_RUN_DABS) {
            if (way) previous.landings.set(previous.points.length, way);
            previous.points.push(...dabs);
            previous.triIndex = triIndex;
        } else {
            const landings = new Map();
            if (way) landings.set(0, way);
            runs.push({points: dabs, pen, triIndex, from, landings});
        }
    }

    let at = {ray: start.ray, hit: null, pos: start.hit};
    for (const sample of samples) {
        const next = nodeAt(sample.ray);
        const nodes = [at.pos ? [at] : []];
        follow(at, next, sample.radius, MAX_SPLITS, Infinity, nodes);
        const strands = nodes.map(strand => strand.map(node => node.pos));
        const before = at.ray;
        let length = 0;
        for (const strand of strands) for (let i = 1; i < strand.length; i++) length += distance(strand[i - 1], strand[i]);
        // A fast stroke gets fewer dabs, but never so few that they come apart.
        const sparse = Math.min(length / MAX_DABS_PER_SAMPLE, sample.radius * CLOSE_RADII);
        const spacing = Math.max(sample.spacing, sparse, length / MOST_DABS_PER_SAMPLE);
        strands.forEach((strand, i) => {
            // The first strand goes on from the stroke so far; any other lands on the mesh, with a dab where it does.
            const landing = i > 0;
            if (!strand.length) return;
            const way = landing ? wayAlong(nodes[i][0], before, sample.ray) : null;
            addRun(dabsAlong(strand, spacing, landing), sample.pen, next.hit?.triIndex ?? 0, landing ? null : lastDab, way);
        });
        at = next;
    }
    return {runs, hit: at.hit, sinceDab, lastDab};
}
