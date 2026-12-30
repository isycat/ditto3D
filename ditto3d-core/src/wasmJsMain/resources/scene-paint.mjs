import {readPaintPath, tracePaintPath} from "./paint-path.mjs";
import {exported, withAllocation} from "./scene-files.mjs";

/** The paint stacks by the key of their paint set: the id of the mesh, with a material slot and a look after it if it has them. */
const stacks = new Map();
const MASK_EFFECT_BYTES = 128;
const LAYER_FILTER_BYTES = 40;
const utf8Decoder = new TextDecoder();
const rayScratchByKernel = new WeakMap();

function rayScratch(kernel) {
    let entry = rayScratchByKernel.get(kernel);
    if (!entry) {
        const ptr = kernel.dm_wasm_alloc(48) >>> 0;
        if (!ptr) throw Error("Raycast scratch allocation failed");
        entry = {ptr, buf: null, u32: null, i32: null, f32: null};
        rayScratchByKernel.set(kernel, entry);
    }
    const buf = kernel.memory.buffer;
    if (entry.buf !== buf) {
        entry.buf = buf;
        entry.u32 = new Uint32Array(buf, entry.ptr, 12);
        entry.i32 = new Int32Array(buf, entry.ptr, 12);
        entry.f32 = new Float32Array(buf, entry.ptr, 12);
    }
    return entry;
}

/** In place of a material slot, for layers of the whole mesh. */
const WHOLE_MESH = -1;

/** Makes a new stack belong to the faces of one material slot, or to the whole mesh. */
function addStack(kernel, set, mesh, slot, stack) {
    if (!kernel.dm_mat_stack_set_material_slot(stack.ptr, slot)) {
        kernel.dm_mat_stack_destroy(stack.ptr);
        throw Error("Could not give the paint stack a material");
    }
    stacks.set(set, {...stack, mesh, hasCachedStamp: false, targetCache: null});
}

/** Calls [action] with the stacks as the kernel takes several of them: their addresses in a row, and their number. */
function withStacks(kernel, painted, action) {
    if (!painted.length) return action(0, 0);
    return withAllocation(kernel, painted.length * 4, pointers => {
        new Uint32Array(kernel.memory.buffer, pointers, painted.length).set(painted.map(stack => stack.ptr));
        return action(pointers, painted.length);
    });
}

const stacksOf = sets => sets.map(set => stacks.get(set)).filter(Boolean);

/** Lends the finished layers of these sets to an export. Without any, it uses the kernel's vertex colors. */
export function withPaint(kernel, sets, action) {
    const painted = stacksOf(sets);
    for (const {ptr} of painted) kernel.dm_mat_stack_evaluate_dirty(ptr);
    return withStacks(kernel, painted, action);
}

/** Moves the surface of a mesh by the height of the layers of these sets. */
export function displaceByPaint(kernel, scene, mesh, sets, strength, midlevel) {
    return withPaint(kernel, sets, (pointers, count) =>
        kernel.dm_mesh_displace_by_stacks(scene, mesh, pointers, count, strength, midlevel));
}

const REMESH_REPORT_BYTES = 96;
const REMESH_FITTING_VOXEL = 32;

/** Rebuilds a mesh as even quads, and moves the paint of [sets] to the new UVs. Returns how it ended and a voxel size that would fit. */
export function remeshWithPaint(kernel, scene, mesh, sets, voxel, smoothing) {
    return remesh(kernel, sets, (pointers, count, report) =>
        kernel.dm_mesh_dynamesh_with_stacks(scene, mesh, voxel, 0, 1, smoothing, 0, pointers, count, report));
}

/** Applies the modifier at an index, or all of them for 0xffffffff. A Voxel Remesh among them moves the layers to the new UVs. */
export function applyModifiersWithPaint(kernel, scene, mesh, sets, index) {
    return remesh(kernel, sets, (pointers, count, report) =>
        kernel.dm_modifier_apply_with_stacks(scene, mesh, index, pointers, count, report));
}

function remesh(kernel, sets, run) {
    const moved = stacksOf(sets);
    return withAllocation(kernel, REMESH_REPORT_BYTES, report => {
        const done = withStacks(kernel, moved, (pointers, count) => run(pointers, count, report));
        if (done) for (const stack of moved) Object.assign(stack, {hasCachedStamp: false, full: true});
        const view = new DataView(kernel.memory.buffer);
        return [view.getUint32(report, true), view.getFloat32(report + REMESH_FITTING_VOXEL, true)];
    });
}

/** What the paint of all sets may hold together before those that were used longest ago free what can be computed again. */
const MEMORY_LIMIT = 1024 * 1024 * 1024;
let lastUsed = null;

function limitMemory(kernel) {
    if (stacks.size < 2) return;
    const sizes = new Map(Array.from(stacks, ([set, stack]) => [set, Number(kernel.dm_mat_stack_memory(stack.ptr)) + (stack.scratch ? stack.capacity : 0)]));
    let total = Array.from(sizes.values()).reduce((sum, size) => sum + size, 0);
    // A Map keeps its order, and every use of a set moves it to the end.
    for (const [set, stack] of stacks) {
        if (total <= MEMORY_LIMIT || set === lastUsed) return;
        freeScratch(kernel, stack);
        kernel.dm_mat_stack_rest(stack.ptr);
        total += Number(kernel.dm_mat_stack_memory(stack.ptr)) - sizes.get(set);
    }
}

function useStack(kernel, set, stack) {
    if (lastUsed === set) return;
    lastUsed = set;
    stacks.delete(set);
    stacks.set(set, stack);
    limitMemory(kernel);
}

/** Frees all layers of a mesh. */
export function releasePaint(kernel, mesh) {
    for (const [set, stack] of Array.from(stacks)) if (stack.mesh === mesh) releaseStack(kernel, set);
}

function releaseStack(kernel, set) {
    const stack = stacks.get(set);
    if (!stack) return;
    freeScratch(kernel, stack);
    kernel.dm_mat_stack_destroy(stack.ptr);
    stacks.delete(set);
    if (lastUsed === set) lastUsed = null;
}

function layerInfo(kernel, stack) {
    const count = kernel.dm_mat_stack_layer_count(stack);
    const hasHierarchy = typeof kernel.dm_mat_stack_layer_hierarchy === "function";
    return withAllocation(kernel, 32, ptr => Array.from({length: count}, (_, index) => {
        const info = (name, cap) => kernel.dm_mat_stack_layer_info(
            stack, index, ptr, ptr + 4, ptr + 8, ptr + 12, ptr + 16, ptr + 20, name, cap);
        const n = info(0, 0);
        const name = n ? withAllocation(kernel, n + 1, out => {
            const length = info(out, n + 1);
            return utf8Decoder.decode(new Uint8Array(kernel.memory.buffer, out, length));
        }) : "";
        let depth = 0, parentId = 0, anchorName = "";
        if (hasHierarchy) {
            const hCall = (out, cap) => kernel.dm_mat_stack_layer_hierarchy(stack, index, ptr + 24, ptr + 28, out, cap);
            const an = hCall(0, 0);
            if (an) {
                anchorName = withAllocation(kernel, an + 1, out => {
                    const length = hCall(out, an + 1);
                    return utf8Decoder.decode(new Uint8Array(kernel.memory.buffer, out, length));
                });
            }
            const hv = new DataView(kernel.memory.buffer, ptr);
            depth = hv.getUint32(24, true);
            parentId = hv.getUint32(28, true);
        }
        const view = new DataView(kernel.memory.buffer, ptr);
        const id = view.getUint32(0, true);
        return {
            id, name, kind: view.getUint32(4, true), visible: !!view.getUint32(8, true), opacity: view.getFloat32(12, true),
            blend: view.getUint32(16, true), channels: view.getUint32(20, true), mask: !!kernel.dm_mat_stack_has_mask(stack, id),
            depth, parentId, anchorName, maskEffects: readStructs(kernel, MASK_EFFECT_BYTES, (out, cap) => kernel.dm_mat_stack_mask_effects(stack, id, out, cap)),
            filters: readStructs(kernel, LAYER_FILTER_BYTES, (out, cap) => kernel.dm_mat_stack_layer_filters(stack, id, out, cap)),
        };
    }));
}

/** An array of structs that [read] writes, such as a layer's mask effects. It returns how many there are, whatever room it is given. */
function readStructs(kernel, size, read) {
    const count = read(0, 0);
    if (count <= 0) return new Uint8Array();
    return withAllocation(kernel, count * size, out => {
        read(out, count);
        return new Uint8Array(kernel.memory.buffer, out, count * size).slice();
    });
}

/** Calls [action] with the bytes of an array of structs, or with 0 for an empty one. */
function withStructs(kernel, bytes, action) {
    if (!bytes.length) return action(0);
    return withAllocation(kernel, bytes.length, input => {
        new Uint8Array(kernel.memory.buffer, input, bytes.length).set(bytes);
        return action(input);
    });
}

/** Calls [action] with [slots] pictures of [length] bytes each. Those that [maps] lacks are 0. */
function withPictures(kernel, length, slots, maps, action) {
    return withAllocation(kernel, length * maps.length, base => {
        const ptrs = Array.from({length: slots}, (_, i) => i < maps.length ? base + i * length : 0);
        maps.forEach((map, i) => new Int32Array(kernel.memory.buffer, ptrs[i], length / 4).set(map));
        return action(...ptrs);
    });
}

/** Baked maps for a material graph, with their first row at the top. Several UV tiles have none that fit one material. */
function bakedMaps(kernel, stack, size, ...kinds) {
    if (stack.columns * stack.rows > 1) return [];
    return withAllocation(kernel, size * size * 16, out => kinds.flatMap(kind => {
        if (!kernel.dm_mat_stack_baked_map(stack.ptr, kind, size, size, out)) return [];
        const rgba = new Float32Array(size * size * 4);
        const src = new Float32Array(kernel.memory.buffer, out, size * size * 4);
        const row = size * 4;
        for (let y = 0; y < size; y++) {
            const srcStart = (size - 1 - y) * row;
            rgba.set(src.subarray(srcStart, srcStart + row), y * row);
        }
        return [{kind, width: size, height: size, rgba}];
    }));
}

/** Textures of a small copy that follows the edits while a slider moves. There are none when the full ones are small enough. */
function readLivePreview(kernel, stack, edge) {
    return withAllocation(kernel, 8, size => {
        const ptr = kernel.dm_mat_stack_live_preview(stack.ptr, edge, size);
        if (!ptr) return {layers: [], maps: [], width: 0, height: 0, columns: 1, rows: 1};
        const [width, height] = new Uint32Array(kernel.memory.buffer, size, 2);
        const maps = readTextures(kernel, {ptr, width, height}, true);
        return {layers: layerInfo(kernel, stack.ptr), maps, width, height, columns: stack.columns, rows: stack.rows};
    });
}

function swapRedBlue(pixels) {
    // The browser's little-endian ARGB words have BGRA bytes. Swap red and blue in the worker.
    const out = new Int32Array(pixels.length);
    for (let i = 0; i < pixels.length; i++) {
        const color = pixels[i];
        out[i] = (color & 0xff00ff00) | ((color & 0xff) << 16) | ((color >>> 16) & 0xff);
    }
    return out;
}

function readTextures(kernel, stack, rgba) {
    const count = stack.width * stack.height;
    const stride = 4 * count;
    const checkOpenPbr = !!stack.hasCustomChannels && typeof kernel.dm_mat_stack_pack_openpbr_lobes_argb_flipped === "function";
    const slots = checkOpenPbr ? 5 : 4;
    return withAllocation(kernel, stride * slots + 16, base => {
        const maps = [base, base + stride, base + 2 * stride, base + 3 * stride];
        const rectPtr = base + slots * stride;
        kernel.dm_mat_stack_evaluate_dirty(stack.ptr);
        const packed = kernel.dm_mat_stack_pack_dirty_pbr(stack.ptr, ...maps, count, 1, rectPtr);
        if (!packed) throw Error("Could not read the paint stack");
        if (checkOpenPbr) {
            const openPbrPtr = base + 4 * stride;
            if (kernel.dm_mat_stack_pack_openpbr_lobes_argb_flipped(stack.ptr, openPbrPtr, maps[0], count, rectPtr, 1)) {
                maps.push(openPbrPtr);
            }
        }
        return maps.map(ptr => {
            const pixels = new Int32Array(kernel.memory.buffer, ptr, count);
            return rgba ? swapRedBlue(pixels) : pixels.slice();
        });
    });
}

// dm_wasm_alloc zeroes memory. Reuse the strided output planes across dabs so
// even a one-tile edit never clears or copies a whole atlas.
const maxRects = 256;
const STAMP_DEFAULTS = [-4671297, -2130740736, -16777216];
const DM_USE_CACHED_BRUSH_STAMP = 0xFFFFFFFF;
const DM_KEEP_BRUSH_ALPHA = 0xFFFFFFFF;

function freeScratch(kernel, stack) {
    if (stack.scratch) kernel.dm_wasm_free(stack.scratch, stack.capacity);
    stack.scratch = 0;
    if (stack.xyzScratch) kernel.dm_wasm_free(stack.xyzScratch, stack.xyzCapacity);
    stack.xyzScratch = 0;
    stack.xyzCapacity = 0;
}

function ensureXyzScratch(kernel, stack, bytes) {
    if (stack.xyzScratch && stack.xyzCapacity >= bytes) return stack.xyzScratch;
    if (stack.xyzScratch) kernel.dm_wasm_free(stack.xyzScratch, stack.xyzCapacity);
    const cap = Math.max(bytes, 1024);
    const ptr = kernel.dm_wasm_alloc(cap) >>> 0;
    if (!ptr) throw Error("Paint ribbon allocation failed");
    stack.xyzScratch = ptr;
    stack.xyzCapacity = cap;
    return ptr;
}

function coalesceRects(rects) {
    if (rects.length <= 1) return rects;
    rects.sort((a, b) => (a.y - b.y) || (a.x - b.x));
    const horiz = [];
    for (const r of rects) {
        const prev = horiz[horiz.length - 1];
        if (prev && prev.y === r.y && prev.height === r.height && r.x <= prev.x + prev.width) {
            prev.width = Math.max(prev.x + prev.width, r.x + r.width) - prev.x;
        } else {
            horiz.push({x: r.x, y: r.y, width: r.width, height: r.height});
        }
    }
    if (horiz.length <= 1) return horiz;
    horiz.sort((a, b) => (a.x - b.x) || (a.width - b.width) || (a.y - b.y));
    const merged = [];
    for (const r of horiz) {
        const prev = merged[merged.length - 1];
        if (prev && prev.x === r.x && prev.width === r.width && r.y <= prev.y + prev.height) {
            prev.height = Math.max(prev.y + prev.height, r.y + r.height) - prev.y;
        } else {
            merged.push(r);
        }
    }
    return merged;
}

function resolveTargetLayerId(kernel, stack, selected, mask) {
    const cached = stack.targetCache;
    if (cached && cached.selected === selected && cached.mask === mask) return cached.layerId;
    const ptr = stack.ptr;
    const count = kernel.dm_mat_stack_layer_count(ptr);
    let layerId;
    if (!count) {
        layerId = kernel.dm_mat_stack_add_paint_layer(ptr);
    } else {
        layerId = withAllocation(kernel, 24, buf => {
            let lastValid = -1;
            for (let index = 0; index < count; index++) {
                kernel.dm_mat_stack_layer_info(ptr, index, buf, buf + 4, buf + 8, buf + 12, buf + 16, buf + 20, 0, 0);
                const view = new DataView(kernel.memory.buffer, buf, 8);
                const id = view.getUint32(0, true);
                const kind = view.getUint32(4, true);
                if (mask || kind === 1) {
                    if (id === selected) return id;
                    lastValid = id;
                }
            }
            return lastValid >= 0 ? lastValid : kernel.dm_mat_stack_add_paint_layer(ptr);
        });
    }
    stack.targetCache = {selected, mask, layerId};
    return layerId;
}

function streamTextures(kernel, stack, skipLayers = false) {
    const {width, height, ptr} = stack;
    const pixels = width * height;
    const stride = pixels * 4;
    const slots = stack.hasCustomChannels ? 5 : 4;
    const capacity = slots * stride + maxRects * 16 + 4;
    if (stack.capacity !== capacity) freeScratch(kernel, stack);
    if (!stack.scratch) {
        stack.scratch = kernel.dm_wasm_alloc(capacity) >>> 0;
        if (!stack.scratch) throw Error("Paint packing allocation failed");
        stack.capacity = capacity;
        stack.full = true;
    }
    const base = stack.scratch;
    const out = base + slots * stride;
    const channels = out + maxRects * 16;
    const count = kernel.dm_mat_stack_pack_dirty_pbr_tiles_argb_flipped(
        ptr, base, base + stride, base + 2 * stride, base + 3 * stride,
        pixels, stack.full ? 1 : 0, out, maxRects, channels);
    if (!count && stack.full) throw Error("Initial paint packing failed");
    if (count && slots === 5 && !stack.openPbrInactive) {
        stack.lobes = !!kernel.dm_mat_stack_pack_openpbr_lobes_argb_flipped(
            ptr, base + 4 * stride, base, pixels, out, count);
        if (!stack.lobes) stack.openPbrInactive = true;
    }
    const memory = kernel.memory.buffer;
    const mask = new Uint32Array(memory, channels, 1)[0];
    const bounds = new Uint32Array(memory, out, count * 4);
    const rawRects = [];
    for (let i = 0; i < bounds.length; i += 4) {
        rawRects.push({x: bounds[i], y: bounds[i + 1], width: bounds[i + 2], height: bounds[i + 3]});
    }
    const rects = coalesceRects(rawRects);
    let length = 0;
    for (const rect of rects) length += rect.width * rect.height;
    const maps = Array.from({length: stack.lobes ? 5 : 4}, (_, slot) => {
        if (!rects.length || (slot !== 4 && !(mask & (1 << slot)))) return null;
        const source = new Int32Array(memory, base + slot * stride, pixels);
        const data = new Int32Array(length);
        let cursor = 0;
        for (const rect of rects) {
            for (let y = rect.y; y < rect.y + rect.height; y++) {
                let index = y * width + rect.x;
                const end = index + rect.width;
                while (index < end) {
                    const c = source[index++];
                    data[cursor++] = (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
                }
            }
        }
        return data;
    });
    stack.full = false;
    const result = {maps, rects, width, height, columns: stack.columns, rows: stack.rows};
    if (!skipLayers) result.layers = layerInfo(kernel, ptr);
    return result;
}

const dabHash = ([x, y, z]) => Math.trunc(x * 997 + y * 577 + z * 313) | 0;

const FOR = {turn: 0, size: 1, flow: 2, x: 3, y: 4, z: 5};

const RANDOM_F32 = new Float32Array(3);
const RANDOM_I32 = new Int32Array(RANDOM_F32.buffer);

/** From 0 to 1, another one for each use and every place that a float can tell from this. PaintRibbon.kt has the same. */
function random(point, use) {
    RANDOM_F32[0] = point[0];
    RANDOM_F32[1] = point[1];
    RANDOM_F32[2] = point[2];
    let bits = Math.imul(RANDOM_I32[0], 1274126177) ^ Math.imul(RANDOM_I32[1], 1911520717)
        ^ Math.imul(RANDOM_I32[2], 668265263) ^ Math.imul(use, 1103515245);
    bits = Math.imul(bits ^ (bits >>> 16), 1274126177);
    return (((bits ^ (bits >>> 16)) >>> 1) & 0x7fff) / 32767;
}

const randomEitherWay = (point, use) => random(point, use) * 2 - 1;

function scattered(points, radius, scatter) {
    if (scatter <= 1e-4) return points;
    const scale = radius * scatter;
    const out = new Array(points.length);
    for (let i = 0; i < points.length; i++) {
        const point = points[i];
        out[i] = [
            point[0] + randomEitherWay(point, FOR.x) * scale,
            point[1] + randomEitherWay(point, FOR.y) * scale,
            point[2] + randomEitherWay(point, FOR.z) * scale,
        ];
    }
    return out;
}

function jitter(point, radius, strength, size, flow) {
    if (size <= 1e-4 && flow <= 1e-4) return {radius, strength};
    const flowScale = Math.min(1, Math.max(0.15, 1 - flow * random(point, FOR.flow)));
    return {
        radius: radius * Math.min(1.5, Math.max(0.15, 1 - size * random(point, FOR.size))),
        strength: Math.min(1, Math.max(0.01, strength * flowScale)),
    };
}

/** Calls [action] with a function that turns [tip] to an angle. */
function withTip(kernel, ptr, {width, height, values}, action) {
    return withAllocation(kernel, values.byteLength, pixels => {
        new Float32Array(kernel.memory.buffer, pixels, values.length).set(values);
        return action(angle => kernel.dm_mat_stack_set_brush_alpha(ptr, width, height, pixels, angle));
    });
}

/** The angle that points the top of the tip along [ahead] for a dab at [place]. */
const pathAngle = (kernel, [ptr, scene, mesh], place, ahead, radius) =>
    kernel.dm_mat_stack_brush_path_angle(ptr, scene, mesh, ...place, ...ahead, radius);

/** Where a stroke goes at one of its dabs, or undefined for a dab on its own. */
function directionAt(points, index, from, landings) {
    if (landings.has(index)) return landings.get(index);
    const here = points[index], before = points[index - 1] ?? from, after = points[index + 1];
    if (before) {
        const dx = here[0] - before[0], dy = here[1] - before[1], dz = here[2] - before[2];
        if (dx !== 0 || dy !== 0 || dz !== 0) return [dx, dy, dz];
    }
    if (after) {
        const dx = after[0] - here[0], dy = after[1] - here[1], dz = after[2] - here[2];
        if (dx !== 0 || dy !== 0 || dz !== 0) return [dx, dy, dz];
    }
    return undefined;
}

/** Calls [lay] with dabs and their varied radius and strength, one by one where each turns the tip its own way. */
function layDabs(kernel, target, stack, stroke, [angle = 0, angleJitter = 0, followsPath = 0], lay) {
    const {points, from, landings, radius, strength, scatter, sizeJitter, flowJitter} = stroke;
    const places = scattered(points, radius, scatter);
    const layVaried = laid => lay(laid, jitter(laid[0], radius, strength, sizeJitter, flowJitter));
    if (!stack.tip || !(followsPath || angleJitter > 1e-4)) return layVaried(places);
    const turn = nextAngle => kernel.dm_mat_stack_set_brush_alpha(stack.ptr, DM_KEEP_BRUSH_ALPHA, 0, 0, nextAngle);
    places.forEach((place, index) => {
        const ahead = followsPath ? directionAt(points, index, from, landings) : undefined;
        const path = ahead ? pathAngle(kernel, target, place, ahead, radius) : 0;
        turn(path + angle + randomEitherWay(place, FOR.turn) * angleJitter);
        layVaried([place]);
    });
    turn(angle);
}

const TOOL = {brush: 0, mask: 1, smudge: 2, clone: 3, stencil: 4, polygon: 5, pick: 6};

function cacheBrushStamp(kernel, stack, size, maps) {
    const cached = typeof kernel.dm_mat_stack_set_brush_material_maps === "function";
    if (maps.length >= 3 && size > 0) {
        if (cached) {
            withMaterialMaps(kernel, size, STAMP_DEFAULTS, maps,
                (...ptrs) => kernel.dm_mat_stack_set_brush_material_maps(stack.ptr, size, size, ...ptrs));
            stack.hasCachedStamp = true;
            stack.stamp = null;
        } else {
            stack.stamp = {size, maps: maps.slice(0, 3)};
        }
    } else if (size === 0 && stack.hasCachedStamp) {
        if (cached) kernel.dm_mat_stack_set_brush_material_maps(stack.ptr, 0, 0, 0, 0, 0);
        stack.hasCachedStamp = false;
        stack.stamp = null;
    }
}

function traceDragStep(kernel, scene, mesh, stack, tool, tMax, path) {
    const {start, samples} = readPaintPath(path);
    const scratch = rayScratch(kernel);
    return tracePaintPath(start, samples, tool < TOOL.polygon, ray => raycastInto(kernel, scene, mesh, stack, ray, tMax, scratch));
}

/** What a ray meets of the faces that a stack is for, or of the whole mesh without one. */
function raycastInto(kernel, scene, mesh, stack, ray, tMax, scratch) {
    const limit = tMax === undefined ? ray[6] : tMax;
    const out = scratch.ptr;
    if (stack) kernel.dm_mat_stack_raycast(out, stack.ptr, scene, mesh, ray[0], ray[1], ray[2], ray[3], ray[4], ray[5], limit);
    else kernel.dm_mesh_raycast(out, scene, mesh, ray[0], ray[1], ray[2], ray[3], ray[4], ray[5], limit);
    if (scratch.buf !== kernel.memory.buffer) rayScratch(kernel);
    if (!scratch.u32[5]) return null;
    const f32 = scratch.f32;
    return {
        t: f32[0], triIndex: scratch.i32[3], faceIndex: scratch.u32[4],
        pos: [f32[6], f32[7], f32[8]], normal: [f32[9], f32[10], f32[11]],
    };
}

function raycast(kernel, scene, mesh, stack, ray, tMax) {
    return raycastInto(kernel, scene, mesh, stack, ray, tMax, rayScratch(kernel));
}

// Paints the path in maps[0] with each place's own pen. The other maps are a brush material that changed.
function paintDragStep(kernel, scene, mesh, stack, args, [path, ...material]) {
    const ptr = stack.ptr;
    const [tool, selected, isParticle, tMax, ...settings] = args;
    const emissive = settings.splice(0, 3), frontFace = settings.splice(0, 4);
    const [hardness] = settings.splice(0, 1);
    const frame = settings.splice(0, 5);
    const [alignment] = settings.splice(0, 1);
    const [chMask, r, g, b, mt, rg, ht, falloff, symMask, ...extras] = settings;
    if (tool === TOOL.brush && !isParticle) cacheBrushStamp(kernel, stack, extras[4] | 0, material);
    const {runs, hit, sinceDab, lastDab} = traceDragStep(kernel, scene, mesh, stack, tool, tMax, path);
    const result = {hit: hit?.pos ?? [], normal: hit?.normal ?? [], sinceDab, lastDab, painted: runs.length > 0, layerId: selected};
    if (!runs.length || tool === TOOL.pick) return result;
    const layerId = resolveTargetLayerId(kernel, stack, selected | 0, tool === TOOL.mask ? 1 : 0);
    kernel.dm_mat_stack_set_brush_emissive(ptr, ...emissive);
    kernel.dm_mat_stack_set_brush_front_face(ptr, ...frontFace);
    kernel.dm_mat_stack_set_brush_hardness(ptr, hardness);
    kernel.dm_mat_stack_set_brush_symmetry_frame(ptr, ...frame);
    kernel.dm_mat_stack_set_brush_alignment(ptr, alignment);
    const target = [ptr, scene, mesh, layerId];
    const maxRunPoints = runs.reduce((best, run) => Math.max(best, run.points.length), 0);
    const sharedXyz = maxRunPoints > 0 && (tool === TOOL.brush || tool === TOOL.mask) && !isParticle
        ? ensureXyzScratch(kernel, stack, maxRunPoints * 12)
        : 0;
    const runWithPoints = action => action(sharedXyz);
    runWithPoints(sharedXyz => {
        const ribbon = (points, draw) => {
            const dest = new Float32Array(kernel.memory.buffer, sharedXyz, points.length * 3);
            for (let i = 0; i < points.length; i++) {
                const p = points[i];
                const b = i * 3;
                dest[b] = p[0];
                dest[b + 1] = p[1];
                dest[b + 2] = p[2];
            }
            return draw(sharedXyz, points.length);
        };
        for (const {points, pen, triIndex, from, landings} of runs) {
            const {radius, strength, alpha, eraser} = pen;
            if (tool === TOOL.brush && isParticle) {
                for (const point of points) {
                    kernel.dm_mat_stack_paint_particle_brush(
                        ...target, ...point, extras[5], 12, 14, 0, -0.35, 0, r, g, b, 1, mt, rg, ht, radius, strength, dabHash(point));
                }
            } else if (tool === TOOL.brush) {
                const [scatter, sizeJitter, flowJitter, tiling, mapSize, , ...turns] = extras;
                const stamp = stack.hasCachedStamp ? null : stack.stamp;
                layDabs(kernel, target, stack, {points, from, landings, radius, strength, scatter, sizeJitter, flowJitter}, turns, (laid, brush) => {
                    if (chMask || eraser) ribbon(laid, (xyz, count) => {
                        const draw = (width, height, ...textures) => kernel.dm_mat_stack_paint_3d_material_ribbon(
                            ...target, xyz, count, chMask, r, g, b, alpha, mt, rg, ht,
                            brush.radius, brush.strength, falloff, symMask, ...frame, eraser, tiling, width, height, ...textures);
                        if (mapSize > 0 && stack.hasCachedStamp) return draw(DM_USE_CACHED_BRUSH_STAMP, 0, 0, 0, 0);
                        return mapSize > 0 && stamp
                            ? withMaterialMaps(kernel, stamp.size, STAMP_DEFAULTS, stamp.maps, (...textures) => draw(stamp.size, stamp.size, ...textures))
                            : draw(0, 0, 0, 0, 0);
                    });
                    if (stack.customBrush?.length) paintCustomChannels(kernel, target, stack, laid, {...brush, falloff, symMask, eraser});
                });
            } else if (tool === TOOL.mask) {
                const [isWhite, scatter = 0, sizeJitter = 0, flowJitter = 0, ...turns] = extras;
                layDabs(kernel, target, stack, {points, from, landings, radius, strength, scatter, sizeJitter, flowJitter}, turns, (laid, brush) =>
                    ribbon(laid, (xyz, count) => kernel.dm_mat_stack_paint_mask_3d_ribbon(
                        ...target, xyz, count, isWhite && !eraser ? 1 : 0, brush.radius, brush.strength, falloff, symMask)));
            } else if (tool === TOOL.smudge) {
                let previous = from ?? points[0];
                for (const point of points) {
                    kernel.dm_mat_stack_paint_3d_smudge(...target, ...previous, ...point, radius, strength, falloff);
                    previous = point;
                }
            } else if (tool === TOOL.clone) {
                const ox = extras[0], oy = extras[1], oz = extras[2];
                for (const point of points) {
                    const x = point[0], y = point[1], z = point[2];
                    kernel.dm_mat_stack_paint_3d_clone(...target, x + ox, y + oy, z + oz, x, y, z, radius, strength, falloff, symMask);
                }
            } else if (tool === TOOL.stencil) {
                withStencil(kernel, stack, (...image) => {
                    for (const point of points) {
                        kernel.dm_mat_stack_paint_3d_stencil(
                            ...target, ...point, ...extras, ...image, chMask, r, g, b, mt, rg, ht, radius, strength, falloff, symMask);
                    }
                });
            } else if (tool === TOOL.polygon) {
                kernel.dm_mat_stack_polygon_fill_3d(...target, triIndex, extras[0], 0, chMask, r, g, b, alpha, mt, rg, ht, 1);
            }
        }
    });
    return {...streamTextures(kernel, stack, true), ...result, layerId};
}

/** Paints the custom channels of the brush after its ribbon. */
function paintCustomChannels(kernel, [ptr, scene, mesh, layer], stack, points, {radius, strength, falloff, symMask, eraser}) {
    for (const {name, value, fallback} of stack.customBrush ?? []) {
        const v = eraser ? fallback : value;
        withText(kernel, name, text => {
            for (const point of points)
                kernel.dm_mat_stack_paint_custom_3d_dab(ptr, scene, mesh, layer, text, ...point, v, v, v, 1, radius, strength, falloff, symMask);
        });
    }
}

/** Calls [action] with UTF-8 bytes as a C string. */
function withText(kernel, bytes, action) {
    return withAllocation(kernel, bytes.length + 1, text => {
        const utf8 = new Uint8Array(kernel.memory.buffer, text, bytes.length + 1);
        utf8.set(bytes);
        utf8[bytes.length] = 0;
        return action(text);
    });
}

/** Calls [action] with the size and pixels of the picture that the stencil projects, which are 0 without one. */
function withStencil(kernel, {stencil}, action) {
    if (!stencil) return action(0, 0, 0);
    return withAllocation(kernel, stencil.rgba.length, pixels => {
        new Uint8Array(kernel.memory.buffer, pixels, stencil.rgba.length).set(stencil.rgba);
        return action(stencil.width, stencil.height, pixels);
    });
}

function withMaterialMaps(kernel, size, defaults, maps, action) {
    const length = size * size;
    return withAllocation(kernel, length * 12, base => {
        const ptrs = defaults.map((fallback, slot) => {
            const ptr = base + slot * length * 4;
            const destination = new Int32Array(kernel.memory.buffer, ptr, length);
            const input = maps[slot];
            if (input) {
                for (let y = 0; y < size; y++) destination.set(input.subarray(y * size, (y + 1) * size), (size - y - 1) * size);
            } else {
                destination.fill(fallback);
            }
            return ptr;
        });
        return action(...ptrs);
    });
}

/** Runs a command on the layers of a paint set, which without a key are those of the whole mesh. */
export function paintCommand(kernel, scene, {mesh, set = String(mesh), command, args, maps}) {
    if (command === "hasUvs") return kernel.dm_mesh_has_uvs(scene, mesh);
    if (command === "raycast") {
        const hit = raycast(kernel, scene, mesh, stacks.get(set), args);
        return hit ? [hit.t, hit.triIndex, hit.faceIndex, ...hit.pos, ...hit.normal] : [];
    }
    if (command === "pickSlot") return kernel.dm_mesh_pick_material_slot(scene, mesh, ...args);
    if (command === "prepare") {
        return withAllocation(kernel, 16, view => {
            if (!kernel.dm_mesh_sync_uv_overlay(scene, mesh, view)) throw Error("Invalid paint target");
            if (!new DataView(kernel.memory.buffer).getUint32(view + 8, true))
                kernel.dm_uv_smart_project(scene, mesh, ...args);
            kernel.dm_mesh_detect_udim_grid(scene, mesh, view, view + 4);
            return new DataView(kernel.memory.buffer).getUint32(view, true);
        });
    }
    if (command === "restore") {
        const [slot = WHOLE_MESH] = args;
        if (stacks.has(set)) throw Error("Paint stack already exists");
        const bytes = maps[0];
        return withAllocation(kernel, bytes.length, data => {
            new Uint8Array(kernel.memory.buffer, data, bytes.length).set(bytes);
            const ptr = kernel.dm_mat_stack_deserialize(scene, mesh, data, bytes.length);
            if (!ptr) throw Error("Invalid paint archive");
            const header = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
            addStack(kernel, set, mesh, slot, {
                ptr, width: header.getUint32(8, true), height: header.getUint32(12, true),
                columns: header.getUint32(16, true), rows: header.getUint32(20, true), hasCustomChannels: true,
            });
            // The seams of the whole mesh are known so far, and other materials can share its edges.
            kernel.dm_mat_stack_sync_uv_gutter(ptr, scene, mesh);
            return true;
        });
    }
    if (command === "create") {
        const [size, columns, seamBlend, slot = WHOLE_MESH] = args;
        if (stacks.has(set)) throw Error("Paint stack already exists");
        const ptr = kernel.dm_mat_stack_create_udim(size, size, columns, 1);
        if (!ptr) throw Error("Could not allocate the paint stack");
        addStack(kernel, set, mesh, slot, {ptr, columns, rows: 1, width: size * columns, height: size, hasCustomChannels: false});
        kernel.dm_mat_stack_set_seam_blend(ptr, seamBlend);
        return true;
    }
    if (command === "copy") {
        const [slot = WHOLE_MESH] = args;
        const source = stacks.get(utf8Decoder.decode(maps[0]));
        if (!source) throw Error("Missing paint stack");
        const ptr = kernel.dm_mat_stack_clone(source.ptr);
        if (!ptr) throw Error("Could not copy the paint stack");
        releaseStack(kernel, set);
        const {width, height, columns, rows, hasCustomChannels} = source;
        addStack(kernel, set, mesh, slot, {ptr, width, height, columns, rows, hasCustomChannels, full: true});
        kernel.dm_mat_stack_sync_uv_gutter(ptr, scene, mesh);
        return true;
    }
    if (command === "exportMaterialX") {
        const [name, folder, ...keys] = maps;
        const sets = keys.length ? keys.map(key => utf8Decoder.decode(key)) : [set];
        return materialXFile(kernel, scene, mesh, sets, args[0], name, folder);
    }
    const stack = stacks.get(set);
    if (!stack) throw Error("Missing paint stack");
    // Saving reads every object in turn.
    if (command !== "archive") useStack(kernel, set, stack);
    const ptr = stack.ptr;
    switch (command) {
        case "archive":
            return exported(kernel, length => kernel.dm_mat_stack_serialize(ptr, length));
        case "override": {
            const [layerId, channelId, enabled, blend = 0, opacity = 1] = args;
            return kernel.dm_mat_stack_set_channel_override(ptr, layerId, channelId, enabled, blend, opacity);
        }
        case "colorFormat": return kernel.dm_mat_stack_set_color_format(ptr, ...args);
        case "addGroup": {
            stack.targetCache = null;
            const [bytes] = maps;
            const passThrough = args[0] ?? 1;
            return withAllocation(kernel, Math.max(1, bytes.length), name => {
                if (bytes.length) new Uint8Array(kernel.memory.buffer, name, bytes.length).set(bytes);
                return kernel.dm_mat_stack_add_group_layer(ptr, name, bytes.length, passThrough);
            });
        }
        case "moveToGroup": stack.targetCache = null; return kernel.dm_mat_stack_group_move_layer(ptr, ...args);
        case "anchorRef": {
            const [bytes] = maps;
            const [layerId, channelCode, lo, hi, invert, blend, opacity] = args;
            return withAllocation(kernel, Math.max(1, bytes.length), name => {
                if (bytes.length) new Uint8Array(kernel.memory.buffer, name, bytes.length).set(bytes);
                return kernel.dm_mat_stack_add_mask_anchor_ref(ptr, layerId, name, bytes.length, channelCode, lo, hi, invert, blend, opacity);
            });
        }
        case "importMtlx": {
            stack.targetCache = null;
            stack.openPbrInactive = false;
            const [bytes] = maps;
            return withAllocation(kernel, Math.max(1, bytes.length), xml => {
                if (bytes.length) new Uint8Array(kernel.memory.buffer, xml, bytes.length).set(bytes);
                return kernel.dm_mat_stack_import_mtlx(ptr, xml, bytes.length);
            });
        }
        case "grid":
            return {columns: stack.columns, rows: stack.rows, heightRange: kernel.dm_mat_stack_baked_height_range(ptr),
                glowStrength: kernel.dm_mat_stack_glow_strength(ptr)};
        case "normalFormat":
            kernel.dm_mat_stack_set_normal_flip_green(ptr, args[0]);
            return true;
        case "exportChannel": case "exportExr": case "exportPacked": case "exportTile":
            return exportMap(kernel, ptr, command, args);
        case "withoutGaps":
            return withoutGaps(kernel, ptr, maps[0]);
        case "target":
            return resolveTargetLayerId(kernel, stack, args[0] | 0, args[1] | 0);
        case "beginTarget": {
            const layerId = resolveTargetLayerId(kernel, stack, args[0] | 0, args[1] | 0);
            kernel.dm_mat_stack_live_preview(ptr, 0, 0);
            kernel.dm_mat_stack_begin_paint_stroke(ptr, layerId);
            return layerId;
        }
        case "paintDragStep":
            return paintDragStep(kernel, scene, mesh, stack, args, maps);
        case "liveRgba": return readLivePreview(kernel, stack, args[0]);
        case "begin": return kernel.dm_mat_stack_begin_paint_stroke(ptr, ...args);
        case "end": {
            const recorded = kernel.dm_mat_stack_end_paint_stroke(ptr);
            limitMemory(kernel);
            return recorded;
        }
        case "cancel": return kernel.dm_mat_stack_cancel_paint_stroke(ptr);
        case "count": return kernel.dm_mat_stack_stroke_count(ptr);
        case "brush":
            kernel.dm_mat_stack_set_brush_emissive(ptr, ...args.slice(0, 3));
            kernel.dm_mat_stack_set_brush_front_face(ptr, ...args.slice(3, 7));
            kernel.dm_mat_stack_set_brush_hardness(ptr, args[7]);
            kernel.dm_mat_stack_set_brush_symmetry_frame(ptr, ...args.slice(8, 13));
            return kernel.dm_mat_stack_set_brush_alignment(ptr, args[13]);
        case "sample":
            return withAllocation(kernel, 24, out => {
                kernel.dm_mat_stack_evaluate_dirty(ptr);
                if (!kernel.dm_mat_stack_sample_pbr_at_world(ptr, scene, mesh, ...args, out)) return [];
                return new Float32Array(kernel.memory.buffer, out, 6).slice();
            });
        case "polygon": return kernel.dm_mat_stack_polygon_fill_3d(ptr, scene, mesh, ...args);
        case "particle": return kernel.dm_mat_stack_paint_particle_brush(ptr, scene, mesh, ...args);
        case "smudge": {
            const [layer, ...brush] = args;
            const [points] = maps;
            let hits = 0;
            for (let i = 0; i < points.length; i += 3) {
                const prev = Math.max(0, i - 3);
                hits += kernel.dm_mat_stack_paint_3d_smudge(ptr, scene, mesh, layer,
                    points[prev], points[prev + 1], points[prev + 2], points[i], points[i + 1], points[i + 2], ...brush);
            }
            return hits;
        }
        case "clone": {
            const [layer, ox, oy, oz, ...brush] = args;
            const [points] = maps;
            let hits = 0;
            for (let i = 0; i < points.length; i += 3) {
                const x = points[i], y = points[i + 1], z = points[i + 2];
                hits += kernel.dm_mat_stack_paint_3d_clone(ptr, scene, mesh, layer, x + ox, y + oy, z + oz, x, y, z, ...brush);
            }
            return hits;
        }
        case "stencil": {
            const [layer, rx, ry, rz, ux, uy, uz, scale, angle, pattern, chMask, r, g, b, mt, rg, ht, radius, strength, falloff, symMask] = args;
            const [points] = maps;
            return withStencil(kernel, stack, (...image) => {
                let hits = 0;
                for (let i = 0; i < points.length; i += 3) {
                    hits += kernel.dm_mat_stack_paint_3d_stencil(
                        ptr, scene, mesh, layer, points[i], points[i + 1], points[i + 2],
                        rx, ry, rz, ux, uy, uz, scale, angle, pattern, ...image,
                        chMask, r, g, b, mt, rg, ht, radius, strength, falloff, symMask);
                }
                return hits;
            });
        }
        case "ribbon": case "maskRibbon": {
            const [layer, ...brush] = args;
            const [points, ...material] = maps;
            return withAllocation(kernel, points.byteLength, xyz => {
                new Float32Array(kernel.memory.buffer, xyz, points.length).set(points);
                const target = [ptr, scene, mesh, layer, xyz, points.length / 3];
                if (command === "maskRibbon") return kernel.dm_mat_stack_paint_mask_3d_ribbon(...target, ...brush);
                const [size, ...defaults] = brush.splice(-4);
                const [chMask, , , , , , , , radius, strength, falloff, symMask] = brush;
                const eraser = brush.at(-2);
                const draw = (...textures) => kernel.dm_mat_stack_paint_3d_material_ribbon(
                    ...target, ...brush, size, size, ...textures);
                let hits = 0;
                if (chMask || eraser) hits = size ? withMaterialMaps(kernel, size, defaults, material, draw) : draw(0, 0, 0);
                if (stack.customBrush?.length) {
                    const places = Array.from({length: points.length / 3}, (_, i) => points.slice(i * 3, i * 3 + 3));
                    paintCustomChannels(kernel, target, stack, places, {radius, strength, falloff, symMask, eraser});
                }
                return hits;
            });
        }
        case "columns":
            return withAllocation(kernel, 8, out => {
                kernel.dm_mesh_detect_udim_grid(scene, mesh, out, out + 4);
                return new DataView(kernel.memory.buffer).getUint32(out, true);
            });
        case "tiles": return stack.columns * stack.rows;
        case "resize": return paintCommand(kernel, scene, {mesh, set, command: "reproject", args: [args[0], stack.columns, stack.rows]});
        case "stencilImage":
            stack.stencil = maps?.[0] ? {width: args[0], height: args[1], rgba: maps[0]} : null;
            return true;
        case "customBrush":
            stack.customBrush = maps.map((name, index) => {
                const [value, fallback, ...format] = args.slice(index * 5, index * 5 + 5);
                return {name, value, fallback, format};
            });
            for (const {name, fallback, format} of stack.customBrush) {
                stack.hasCustomChannels = true;
                stack.openPbrInactive = false;
                withText(kernel, name, text =>
                    kernel.dm_mat_stack_register_custom_channel(ptr, text, fallback, fallback, fallback, 1, ...format));
            }
            return true;
        case "alpha": {
            const [width, height, angle] = args;
            const values = maps?.[0];
            stack.tip = values ? {width, height, values} : null;
            if (!values) return kernel.dm_mat_stack_set_brush_alpha(ptr, 0, 0, 0, angle);
            return withTip(kernel, ptr, stack.tip, turn => turn(angle));
        }
        case "turnTip": {
            if (!stack.tip) return false;
            const [angle, ...along] = args;
            const path = along.length ? kernel.dm_mat_stack_brush_path_angle(ptr, scene, mesh, ...along) : 0;
            return kernel.dm_mat_stack_set_brush_alpha(ptr, DM_KEEP_BRUSH_ALPHA, 0, 0, path + angle);
        }
        case "reproject": {
            const [size, columns, rows] = args;
            const count = kernel.dm_mat_stack_reproject_strokes(ptr, scene, mesh, size, size, columns, rows);
            freeScratch(kernel, stack);
            Object.assign(stack, {columns, rows, width: size * columns, height: size * rows, targetCache: null, openPbrInactive: false});
            return count;
        }
        case "seamBlend": return kernel.dm_mat_stack_set_seam_blend(ptr, ...args);
        case "projection": return kernel.dm_mat_stack_set_layer_uv_transform(ptr, ...args);
        case "fillValues": return kernel.dm_mat_stack_set_fill_values(ptr, ...args);
        case "fillDetail": case "maskDetail": {
            const detail = command === "fillDetail" ? kernel.dm_mat_stack_fill_map_detail : kernel.dm_mat_stack_mask_map_detail;
            const packed = BigInt.asUintN(64, detail(ptr, ...args));
            return [Number(packed & 0xFFFFFFFFn), Number(packed >> 32n)];
        }
        case "clearMaps": return kernel.dm_mat_stack_set_fill_pbr_maps(ptr, args[0], 0, 0, 0, 0, 0);
        case "bakedMaps": return bakedMaps(kernel, stack, ...args);
        case "ensureBaked":
            // Maps that are there stay, since they may come from a high-poly mesh.
            return kernel.dm_mat_stack_bake_missing_mesh_maps(ptr, scene, mesh, 16, 4) >= 0;
        case "bakeFromHighPoly": {
            const [force, highId, cage, aoRays, dilation, mapMask, matchMode = 0, aoOcclusion = 0, cageMeshId = 0, highCount = 0, occCount = 0, ...idArgs] = args;
            if (!force) return paintCommand(kernel, scene, {mesh, set, command: "ensureBaked"});
            const toIds = list => list.map(v => BigInt(Math.max(0, Math.trunc(v || 0)))).filter(id => id > 0n);
            const highList = toIds(idArgs.slice(0, highCount));
            const occList = toIds(idArgs.slice(highCount, highCount + occCount));
            const cageId = BigInt(Math.max(0, Math.trunc(cageMeshId || 0)));
            const useMatched = highList.length > 0 || occList.length > 0 || (matchMode | 0) !== 0 || (aoOcclusion | 0) !== 0 || cageId > 0n;
            if (!useMatched || !kernel.dm_mat_stack_bake_matched) {
                const high = BigInt(Math.max(0, Math.trunc(highId || 0)));
                return kernel.dm_mat_stack_bake_from_highpoly(ptr, scene, mesh, high, cage, aoRays, dilation, mapMask, 0) > 0;
            }
            const withIds = (ids, fn) => {
                if (!ids.length) return fn(0, 0);
                return withAllocation(kernel, ids.length * 8, p => {
                    new BigUint64Array(kernel.memory.buffer, p, ids.length).set(ids);
                    return fn(p, ids.length);
                });
            };
            return withIds(highList, (highPtr, highLen) =>
                withIds(occList, (occPtr, occLen) =>
                    (cageId > 0n && kernel.dm_mat_stack_bake_matched_with_cage)
                        ? kernel.dm_mat_stack_bake_matched_with_cage(
                            ptr, scene, mesh, highPtr, highLen, occPtr, occLen, cageId,
                            cage, aoRays, dilation, mapMask, 0, matchMode | 0, aoOcclusion | 0,
                        ) > 0
                        : kernel.dm_mat_stack_bake_matched(
                            ptr, scene, mesh, highPtr, highLen, occPtr, occLen,
                            cage, aoRays, dilation, mapMask, 0, matchMode | 0, aoOcclusion | 0,
                        ) > 0));
        }
        case "activeFaceGroup": return kernel.dm_mat_stack_set_active_face_group(ptr, ...args);
        case "faceGroupMask":
            kernel.dm_mat_stack_bake_face_groups(ptr, scene, mesh);
            return kernel.dm_mat_stack_add_mask_face_group(ptr, ...args);
        case "dabs2d":
        case "dabs2dAndStream": {
            const [selected, mask, red, green, blue, hardness, ...properties] = args;
            const layer = resolveTargetLayerId(kernel, stack, selected | 0, mask | 0);
            kernel.dm_mat_stack_set_brush_emissive(ptr, red, green, blue);
            kernel.dm_mat_stack_set_brush_hardness(ptr, hardness);
            const [points] = maps;
            for (let i = 0; i < points.length; i += 2)
                kernel.dm_mat_stack_paint_2d_udim(ptr, layer, points[i], points[i + 1], ...properties);
            return command === "dabs2dAndStream" ? streamTextures(kernel, stack, true) : layer;
        }
        case "setMaskEffects": {
            const [layer, count] = args;
            return withStructs(kernel, maps[0], input => kernel.dm_mat_stack_set_mask_effects(ptr, layer, input, count));
        }
        case "setFilters": {
            const [layer, count] = args;
            return withStructs(kernel, maps[0], input => kernel.dm_mat_stack_set_layer_filters(ptr, layer, input, count));
        }
        case "maskMaps": {
            const [layer, effect, size, ...defaults] = args;
            return withMaterialMaps(kernel, size, defaults, maps,
                (...ptrs) => !!kernel.dm_mat_stack_set_mask_maps(ptr, layer, effect, size, size, ...ptrs));
        }
        case "maskPicture": {
            const [layer, effect, width, height] = args;
            return withPictures(kernel, width * height * 4, 3, maps.slice(0, 3),
                (...ptrs) => !!kernel.dm_mat_stack_set_mask_maps(ptr, layer, effect, width, height, ...ptrs));
        }
        case "heightStrength": return kernel.dm_mat_stack_height_strength(ptr);
        case "setHeightStrength": return kernel.dm_mat_stack_set_height_strength(ptr, args[0]);
        case "fillCustom": {
            const [bytes] = maps;
            const [layer, r, g, b, a] = args;
            return withAllocation(kernel, bytes.length + 1, name => {
                const utf8 = new Uint8Array(kernel.memory.buffer, name, bytes.length + 1);
                utf8.set(bytes);
                utf8[bytes.length] = 0;
                stack.hasCustomChannels = true;
                stack.openPbrInactive = false;
                return kernel.dm_mat_stack_set_fill_custom_channel(ptr, layer, name, r, g, b, a);
            });
        }
        case "channel": case "anchor": case "name": {
            const [bytes] = maps;
            return withAllocation(kernel, bytes.length + 1, name => {
                const utf8 = new Uint8Array(kernel.memory.buffer, name, bytes.length + 1);
                utf8.set(bytes);
                utf8[bytes.length] = 0;
                if (command === "channel") {
                    stack.hasCustomChannels = true;
                    stack.openPbrInactive = false;
                    return kernel.dm_mat_stack_register_custom_channel(ptr, name, ...(args.length ? args : [0, 0, 0, 1, 0, 0, 0]));
                }
                const change = command === "anchor" ? kernel.dm_mat_stack_set_anchor : kernel.dm_mat_stack_rename_layer;
                return change(ptr, args[0], name, bytes.length);
            });
        }
        case "release": releaseStack(kernel, set); return true;
        // The page has let go of the textures too, so the next ones are sent whole.
        case "dropTextures": freeScratch(kernel, stack); return true;
        case "fill": stack.targetCache = null; return kernel.dm_mat_stack_add_fill_layer(ptr, ...args);
        case "paint": stack.targetCache = null; return kernel.dm_mat_stack_add_paint_layer(ptr);
        case "beginEdit": return kernel.dm_mat_stack_begin_edit(ptr);
        case "endEdit": return kernel.dm_mat_stack_end_edit(ptr, args[0]);
        case "historyPosition": return Number(kernel.dm_mat_stack_history_position(ptr));
        case "seekHistory": {
            stack.targetCache = null;
            stack.openPbrInactive = false;
            const ok = kernel.dm_mat_stack_seek_history(ptr, BigInt(args[0]));
            if (ok) {
                const [width, height, columns, rows] = withAllocation(kernel, 16, out => {
                    kernel.dm_mat_stack_channel_ptr(ptr, 0, out, out + 4);
                    kernel.dm_mat_stack_udim_grid(ptr, out + 8, out + 12);
                    return [...new Uint32Array(kernel.memory.buffer, out, 4)];
                });
                if (width !== stack.width || height !== stack.height) {
                    freeScratch(kernel, stack);
                    stack.full = true;
                }
                Object.assign(stack, {width, height, columns, rows});
            }
            // Going back to other UVs moves the padding around their islands.
            kernel.dm_mat_stack_sync_uv_gutter(ptr, scene, mesh);
            return ok;
        }
        case "properties": return kernel.dm_mat_stack_set_layer_props(ptr, ...args);
        case "remove": stack.targetCache = null; return kernel.dm_mat_stack_remove_layer(ptr, ...args);
        case "place": stack.targetCache = null; return kernel.dm_mat_stack_place_layer(ptr, ...args);
        case "move": stack.targetCache = null; return kernel.dm_mat_stack_move_layer(ptr, ...args);
        case "duplicate": stack.targetCache = null; return kernel.dm_mat_stack_duplicate_layer(ptr, ...args);
        case "fillMask": return kernel.dm_mat_stack_add_mask_fill(ptr, ...args);
        case "invertMask": return kernel.dm_mat_stack_invert_mask(ptr, ...args);
        case "clearMask": return kernel.dm_mat_stack_clear_mask(ptr, ...args);
        case "fillMaps": {
            const [layer, size, ...defaults] = args;
            return withMaterialMaps(kernel, size, defaults, maps,
                (...ptrs) => !!kernel.dm_mat_stack_set_fill_pbr_maps(ptr, layer, size, size, ...ptrs));
        }
        case "importedMaps": {
            const [layer, slot, width, height] = args;
            return withPictures(kernel, width * height * 4, 4, maps, (...ptrs) => slot < 0
                ? !!kernel.dm_mat_stack_set_fill_pbr_maps(ptr, layer, width, height, ...ptrs.slice(0, 3))
                : !!kernel.dm_mat_stack_set_slot_maps(ptr, layer, slot, width, height, ...ptrs));
        }
        case "pixels": {
            stack.openPbrInactive = false;
            const [layer, channel, width, height, components, depth, srgb, coverageDepth] = args;
            const [texels, coverage, name] = maps;
            const withCopy = (bytes, action) => bytes ? withAllocation(kernel, bytes.length, copy => {
                new Uint8Array(kernel.memory.buffer, copy, bytes.length).set(bytes);
                return action(copy);
            }) : action(0);
            const withName = action => name ? withText(kernel, name, action) : action(0);
            return withName(text => withCopy(texels, picture => withCopy(coverage, covered => kernel.dm_mat_stack_set_layer_pixels(
                ptr, layer, channel, text, width, height, components, depth, picture, srgb, coverageDepth, covered))));
        }
        case "layerSteps": return ownedBytes(kernel, length => kernel.dm_mat_stack_layer_steps(ptr, ...args, length));
        case "stepPicture": {
            const [texels] = maps;
            return withAllocation(kernel, texels.length, copy => {
                new Uint8Array(kernel.memory.buffer, copy, texels.length).set(texels);
                return kernel.dm_mat_stack_stage_step_picture(ptr, ...args, copy);
            });
        }
        case "setLayerSteps": {
            stack.openPbrInactive = false;
            const [bytes] = maps;
            return withAllocation(kernel, bytes.length, copy => {
                new Uint8Array(kernel.memory.buffer, copy, bytes.length).set(bytes);
                return kernel.dm_mat_stack_set_layer_steps(ptr, scene, mesh, ...args, copy, bytes.length);
            });
        }
        case "joinImportedMaps": return kernel.dm_mat_stack_join_slot_maps(ptr, scene, mesh);
        case "bakeColors":
            kernel.dm_mat_stack_sync_uv_gutter(ptr, scene, mesh);
            return !!kernel.dm_mat_stack_bake_vertex_colors(ptr, scene, mesh, args[0]);
        case "syncUvGutter": {
            kernel.dm_mat_stack_sync_uv_gutter(ptr, scene, mesh);
            kernel.dm_mat_stack_evaluate_dirty(ptr);
            const stream = streamTextures(kernel, stack, true);
            if (!stream.rects.length) return 0;
            stack.full = true;
            return 1;
        }
        case "layers": return layerInfo(kernel, ptr);
        case "streamRgba": return streamTextures(kernel, stack);
        case "snapshot": case "snapshotRgba":
            stack.full = true;
            return {layers: layerInfo(kernel, ptr), maps: readTextures(kernel, stack, command === "snapshotRgba"), width: stack.width, height: stack.height, columns: stack.columns, rows: stack.rows};
        default: throw Error("Unknown paint operation");
    }
}

/** Copies the bytes that `read` makes, and empty ones if it makes none. `read` gets a place for their length. */
function ownedBytes(kernel, read) {
    return withAllocation(kernel, 4, length => {
        const bytes = read(length) >>> 0;
        if (!bytes) return new Uint8Array();
        const size = new DataView(kernel.memory.buffer).getUint32(length, true);
        try {
            return new Uint8Array(kernel.memory.buffer, bytes, size).slice();
        } finally {
            kernel.dm_bytes_free(bytes, size);
        }
    });
}

/** A MaterialX document or one of its textures, as the length of its path, the path and the file. Empty after the last one. */
function materialXFile(kernel, scene, mesh, sets, index, name, folder) {
    return withPaint(kernel, sets, (stacks, count) => count === 0 ? new Uint8Array() : withText(kernel, name, nameText =>
        withText(kernel, folder, folderText => ownedBytes(kernel, out =>
            kernel.dm_io_export_material_file(scene, mesh, stacks, count, nameText, folderText, index, out)))));
}

// A picture of the whole texture, with the space between the UV islands filled for a file.
function withoutGaps(kernel, ptr, picture) {
    return withAllocation(kernel, picture.byteLength, pixels => {
        new Int32Array(kernel.memory.buffer, pixels, picture.length).set(picture);
        if (!kernel.dm_mat_stack_fill_gaps_argb_flipped(ptr, pixels, picture.length)) throw Error("The picture is not as large as the texture");
        return new Int32Array(kernel.memory.buffer, pixels, picture.length).slice();
    });
}

function exportMap(kernel, ptr, command, [code, u, v]) {
    kernel.dm_mat_stack_evaluate_dirty(ptr);
    if (command === "exportTile") {
        const copy = (out, cap) => kernel.dm_mat_stack_export_udim_tile_png(ptr, code, u, v, out, cap);
        const size = copy(0, 0);
        if (!size) return new Uint8Array();
        return withAllocation(kernel, size, out => {
            const written = copy(out, size);
            return new Uint8Array(kernel.memory.buffer, out, written).slice();
        });
    }
    return ownedBytes(kernel, len => command === "exportExr" ? kernel.dm_mat_stack_export_exr(ptr, code, len)
        : command === "exportPacked" ? kernel.dm_mat_stack_export_packed_png(ptr, code, len)
        : kernel.dm_mat_stack_export_png(ptr, code, 0, Number(code === 0 || code === 5), len));
}
