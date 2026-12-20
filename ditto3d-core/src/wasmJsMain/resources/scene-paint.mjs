import {withAllocation} from "./scene-files.mjs";

const stacks = new Map();

// Borrow only during the synchronous export. Unpainted meshes use the kernel's vertex colors.
export function paintStackPointer(mesh) {
    return stacks.get(mesh)?.ptr ?? 0;
}

export function releasePaintStack(kernel, mesh) {
    const stack = stacks.get(mesh);
    if (!stack) return;
    freeScratch(kernel, stack);
    kernel.dm_mat_stack_destroy(stack.ptr);
    stacks.delete(mesh);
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
            return new TextDecoder().decode(new Uint8Array(kernel.memory.buffer, out, length));
        }) : "";
        let depth = 0, parentId = 0, anchorName = "";
        if (hasHierarchy) {
            const hCall = (out, cap) => kernel.dm_mat_stack_layer_hierarchy(stack, index, ptr + 24, ptr + 28, out, cap);
            const an = hCall(0, 0);
            if (an) {
                anchorName = withAllocation(kernel, an + 1, out => {
                    const length = hCall(out, an + 1);
                    return new TextDecoder().decode(new Uint8Array(kernel.memory.buffer, out, length));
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
            depth, parentId, anchorName,
        };
    }));
}

function swapRedBlue(pixels) {
    // The browser's little-endian ARGB words have BGRA bytes. Swap red and blue in the worker.
    return pixels.map(color => (color & 0xff00ff00) | ((color & 0xff) << 16) | ((color >>> 16) & 0xff));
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
function freeScratch(kernel, stack) {
    if (stack.scratch) kernel.dm_wasm_free(stack.scratch, stack.capacity);
    stack.scratch = 0;
}

function streamTextures(kernel, stack) {
    const {width, height, ptr} = stack;
    const pixels = width * height;
    const stride = pixels * 4;
    const slots = stack.hasCustomChannels ? 5 : 4;
    const capacity = slots * stride + maxRects * 16 + 4;
    if (stack.capacity !== capacity) freeScratch(kernel, stack);
    if (!stack.scratch) {
        stack.scratch = kernel.dm_wasm_alloc(capacity);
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
    if (count && slots === 5) {
        stack.lobes = !!kernel.dm_mat_stack_pack_openpbr_lobes_argb_flipped(
            ptr, base + 4 * stride, base, pixels, out, count);
    }
    const memory = kernel.memory.buffer;
    const mask = new Uint32Array(memory, channels, 1)[0];
    const bounds = new Uint32Array(memory, out, count * 4);
    const rects = [];
    let length = 0;
    for (let i = 0; i < bounds.length; i += 4) {
        const rect = {x: bounds[i], y: bounds[i + 1], width: bounds[i + 2], height: bounds[i + 3]};
        rects.push(rect);
        length += rect.width * rect.height;
    }
    const maps = Array.from({length: stack.lobes ? 5 : 4}, (_, slot) => {
        if (!count || (slot !== 4 && !(mask & (1 << slot)))) return null;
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
    return {maps, rects, width, height, columns: stack.columns, rows: stack.rows, layers: layerInfo(kernel, ptr)};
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

export function paintCommand(kernel, scene, {mesh, command, args, maps}) {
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
        if (stacks.has(mesh)) throw Error("Paint stack already exists");
        const bytes = maps[0];
        return withAllocation(kernel, bytes.length, data => {
            new Uint8Array(kernel.memory.buffer, data, bytes.length).set(bytes);
            const ptr = kernel.dm_mat_stack_deserialize(scene, mesh, data, bytes.length);
            if (!ptr) throw Error("Invalid paint archive");
            const header = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
            stacks.set(mesh, {
                ptr, width: header.getUint32(8, true), height: header.getUint32(12, true),
                columns: header.getUint32(16, true), rows: header.getUint32(20, true),
                hasCustomChannels: true,
            });
            return true;
        });
    }
    if (command === "create") {
        const [size, columns, seamBlend] = args;
        if (stacks.has(mesh)) throw Error("Paint stack already exists");
        const ptr = kernel.dm_mat_stack_create_udim(size, size, columns, 1);
        if (!ptr) throw Error("Could not allocate the paint stack");
        stacks.set(mesh, {ptr, columns, rows: 1, width: size * columns, height: size, hasCustomChannels: false});
        kernel.dm_mat_stack_set_seam_blend(ptr, seamBlend);
        return true;
    }
    const stack = stacks.get(mesh);
    if (!stack) throw Error("Missing paint stack");
    const ptr = stack.ptr;
    switch (command) {
        case "archive":
            return withAllocation(kernel, 4, size => {
                const data = kernel.dm_mat_stack_serialize(ptr, size);
                if (!data) throw Error("Paint serialization failed");
                const length = new DataView(kernel.memory.buffer).getUint32(size, true);
                try {
                    return new Uint8Array(kernel.memory.buffer, data, length).slice();
                } finally {
                    kernel.dm_bytes_free(data, length);
                }
            });
        case "override": {
            const [layerId, channelId, enabled, blend = 0, opacity = 1] = args;
            return kernel.dm_mat_stack_set_channel_override(ptr, layerId, channelId, enabled, blend, opacity);
        }
        case "colorFormat": return kernel.dm_mat_stack_set_color_format(ptr, ...args);
        case "addGroup": {
            const [bytes] = maps;
            const passThrough = args[0] ?? 1;
            return withAllocation(kernel, Math.max(1, bytes.length), name => {
                if (bytes.length) new Uint8Array(kernel.memory.buffer, name, bytes.length).set(bytes);
                return kernel.dm_mat_stack_add_group_layer(ptr, name, bytes.length, passThrough);
            });
        }
        case "moveToGroup": return kernel.dm_mat_stack_group_move_layer(ptr, ...args);
        case "anchorRef": {
            const [bytes] = maps;
            const [layerId, channelCode, lo, hi, invert, blend, opacity] = args;
            return withAllocation(kernel, Math.max(1, bytes.length), name => {
                if (bytes.length) new Uint8Array(kernel.memory.buffer, name, bytes.length).set(bytes);
                return kernel.dm_mat_stack_add_mask_anchor_ref(ptr, layerId, name, bytes.length, channelCode, lo, hi, invert, blend, opacity);
            });
        }
        case "importMtlx": {
            const [bytes] = maps;
            return withAllocation(kernel, Math.max(1, bytes.length), xml => {
                if (bytes.length) new Uint8Array(kernel.memory.buffer, xml, bytes.length).set(bytes);
                return kernel.dm_mat_stack_import_mtlx(ptr, xml, bytes.length);
            });
        }
        case "grid": return {columns: stack.columns, rows: stack.rows};
        case "exportChannel": case "exportExr": case "exportPacked": case "exportTile": case "exportMtlx":
            return exportMap(kernel, ptr, command, args, maps);
        case "target": {
            const [selected, mask] = args;
            const layers = layerInfo(kernel, ptr);
            const valid = layer => mask || layer.kind === 1;
            return layers.find(layer => layer.id === selected && valid(layer))?.id
                ?? layers.findLast(valid)?.id ?? kernel.dm_mat_stack_add_paint_layer(ptr);
        }
        case "begin": return kernel.dm_mat_stack_begin_paint_stroke(ptr, ...args);
        case "end": return kernel.dm_mat_stack_end_paint_stroke(ptr);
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
                    ...points.subarray(prev, prev + 3), ...points.subarray(i, i + 3), ...brush);
            }
            return hits;
        }
        case "clone": {
            const [layer, sx, sy, sz, radius, strength, falloff, symMask] = args;
            const [points] = maps;
            const ox = points.length >= 3 ? sx - points[0] : 0;
            const oy = points.length >= 3 ? sy - points[1] : 0;
            const oz = points.length >= 3 ? sz - points[2] : 0;
            let hits = 0;
            for (let i = 0; i < points.length; i += 3) {
                const dx = points[i], dy = points[i + 1], dz = points[i + 2];
                hits += kernel.dm_mat_stack_paint_3d_clone(
                    ptr, scene, mesh, layer, dx + ox, dy + oy, dz + oz, dx, dy, dz, radius, strength, falloff, symMask);
            }
            return hits;
        }
        case "stencil": {
            const [layer, rx, ry, rz, ux, uy, uz, scale, angle, pattern, chMask, r, g, b, mt, rg, ht, radius, strength, falloff, symMask] = args;
            const [points] = maps;
            let hits = 0;
            for (let i = 0; i < points.length; i += 3) {
                hits += kernel.dm_mat_stack_paint_3d_stencil(
                    ptr, scene, mesh, layer, points[i], points[i + 1], points[i + 2],
                    rx, ry, rz, ux, uy, uz, scale, angle, pattern, 0, 0, 0,
                    chMask, r, g, b, mt, rg, ht, radius, strength, falloff, symMask);
            }
            return hits;
        }
        case "ribbon": case "maskRibbon": {
            const [layer, ...brush] = args;
            const [points, ...material] = maps;
            return withAllocation(kernel, points.byteLength, xyz => {
                new Float32Array(kernel.memory.buffer, xyz, points.length).set(points);
                const target = [ptr, scene, mesh, layer, xyz, points.length / 3];
                if (command === "maskRibbon") return kernel.dm_mat_stack_paint_mask_3d_ribbon(...target, ...brush);
                const [size, ...defaults] = brush.splice(-4);
                const draw = (...textures) => kernel.dm_mat_stack_paint_3d_material_ribbon(
                    ...target, ...brush, size, size, ...textures);
                return size ? withMaterialMaps(kernel, size, defaults, material, draw) : draw(0, 0, 0);
            });
        }
        case "columns":
            return withAllocation(kernel, 8, out => {
                kernel.dm_mesh_detect_udim_grid(scene, mesh, out, out + 4);
                return new DataView(kernel.memory.buffer).getUint32(out, true);
            });
        case "resize":
            return withAllocation(kernel, 8, out => {
                kernel.dm_mesh_detect_udim_grid(scene, mesh, out, out + 4);
                const view = new DataView(kernel.memory.buffer);
                return paintCommand(kernel, scene, {mesh, command:"reproject", args:[args[0], view.getUint32(out, true), view.getUint32(out + 4, true)]});
            });
        case "displace":
            kernel.dm_mat_stack_evaluate_dirty(ptr);
            return kernel.dm_mat_stack_displace_mesh(ptr, scene, mesh, ...args);
        case "alpha": {
            const [width, height, angle] = args;
            const source = maps?.[0];
            if (!source) return kernel.dm_mat_stack_set_brush_alpha(ptr, 0, 0, 0, angle);
            return withAllocation(kernel, source.byteLength, values => {
                new Float32Array(kernel.memory.buffer, values, source.length).set(source);
                return kernel.dm_mat_stack_set_brush_alpha(ptr, width, height, values, angle);
            });
        }
        case "reproject": {
            const [size, columns, rows] = args;
            const count = kernel.dm_mat_stack_reproject_strokes(ptr, scene, mesh, size, size, columns, rows);
            freeScratch(kernel, stack);
            Object.assign(stack, {baked: false, columns, rows, width: size * columns, height: size * rows});
            return count;
        }
        case "seamBlend": return kernel.dm_mat_stack_set_seam_blend(ptr, ...args);
        case "projection": return kernel.dm_mat_stack_set_layer_uv_transform(ptr, ...args);
        case "fillValues": return kernel.dm_mat_stack_set_fill_values(ptr, ...args);
        case "clearMaps": return kernel.dm_mat_stack_set_fill_pbr_maps(ptr, args[0], 0, 0, 0, 0, 0);
        case "ensureBaked":
            if (!stack.baked || args[0]) stack.baked = !!kernel.dm_mat_stack_bake_mesh_maps(ptr, scene, mesh, 16, 4);
            return stack.baked;
        case "bakeFromHighPoly": {
            const [force, highId, cage, aoRays, dilation, mapMask, flipGreen] = args;
            if (!stack.baked || force) {
                if (typeof kernel.dm_mat_stack_bake_from_highpoly === "function") {
                    stack.baked = kernel.dm_mat_stack_bake_from_highpoly(
                        ptr,
                        scene,
                        mesh,
                        BigInt(Math.max(0, Math.trunc(highId || 0))),
                        cage,
                        aoRays,
                        dilation,
                        mapMask,
                        flipGreen,
                    ) > 0;
                } else {
                    stack.baked = !!kernel.dm_mat_stack_bake_mesh_maps(ptr, scene, mesh, aoRays || 16, dilation || 4);
                }
            }
            return stack.baked;
        }
        case "activeFaceGroup": return kernel.dm_mat_stack_set_active_face_group(ptr, ...args);
        case "faceGroupMask":
            kernel.dm_mat_stack_bake_mesh_maps(ptr, scene, mesh, 16, 4);
            return kernel.dm_mat_stack_add_mask_face_group(ptr, ...args);
        case "dabs2d": {
            const [selected, mask, red, green, blue, ...properties] = args;
            const layers = layerInfo(kernel, ptr);
            const target = layers.find(layer => layer.id === selected && (mask || layer.kind === 1))
                ?? layers.findLast(layer => layer.kind === 1);
            const layer = target?.id ?? kernel.dm_mat_stack_add_paint_layer(ptr);
            kernel.dm_mat_stack_set_brush_emissive(ptr, red, green, blue);
            const [points] = maps;
            for (let i = 0; i < points.length; i += 2)
                kernel.dm_mat_stack_paint_2d_udim(ptr, layer, points[i], points[i + 1], ...properties);
            return layer;
        }
        case "curvature": return kernel.dm_mat_stack_add_mask_curvature(ptr, ...args, 0, .25, 4, 1, 0, 1);
        case "occlusion": return kernel.dm_mat_stack_add_mask_ao(ptr, ...args, 1, .2, 4, 2, 0, 1);
        case "noise": return kernel.dm_mat_stack_add_mask_noise(ptr, ...args);
        case "normal": return kernel.dm_mat_stack_add_mask_world_normal(ptr, ...args);
        case "position": return kernel.dm_mat_stack_add_mask_position(ptr, ...args);
        case "filter": return args[1] < 0 ? kernel.dm_mat_stack_clear_layer_filters(ptr, args[0]) : kernel.dm_mat_stack_add_layer_filter(ptr, ...args);
        case "fillCustom": {
            const [bytes] = maps;
            const [layer, r, g, b, a] = args;
            return withAllocation(kernel, bytes.length + 1, name => {
                const utf8 = new Uint8Array(kernel.memory.buffer, name, bytes.length + 1);
                utf8.set(bytes);
                utf8[bytes.length] = 0;
                stack.hasCustomChannels = true;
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
                    return kernel.dm_mat_stack_register_custom_channel(ptr, name, ...(args.length ? args : [0, 0, 0, 1, 0, 0, 0]));
                }
                const change = command === "anchor" ? kernel.dm_mat_stack_set_anchor : kernel.dm_mat_stack_rename_layer;
                return change(ptr, args[0], name, bytes.length);
            });
        }
        case "release": releasePaintStack(kernel, mesh); return true;
        case "fill": return kernel.dm_mat_stack_add_fill_layer(ptr, ...args);
        case "paint": return kernel.dm_mat_stack_add_paint_layer(ptr);
        case "saveUndo": return kernel.dm_mat_stack_push_undo_snapshot(ptr);
        case "undo":
        case "redo": {
            const ok = command === "undo" ? kernel.dm_mat_stack_undo(ptr) : kernel.dm_mat_stack_redo(ptr);
            if (ok && typeof kernel.dm_mat_stack_channel_ptr === "function") {
                withAllocation(kernel, 16, out => {
                    kernel.dm_mat_stack_channel_ptr(ptr, 0, out, out + 4);
                    const v = new DataView(kernel.memory.buffer);
                    const w = v.getUint32(out, true);
                    const h = v.getUint32(out + 4, true);
                    if (w > 0 && h > 0 && (w !== stack.width || h !== stack.height)) {
                        kernel.dm_mesh_detect_udim_grid(scene, mesh, out + 8, out + 12);
                        const cols = v.getUint32(out + 8, true);
                        const rows = v.getUint32(out + 12, true);
                        freeScratch(kernel, stack);
                        stack.width = w;
                        stack.height = h;
                        stack.columns = cols > 0 && w % cols === 0 ? cols : Math.max(1, Math.trunc(w / Math.max(1, h)));
                        stack.rows = rows > 0 && h % rows === 0 ? rows : 1;
                        stack.baked = false;
                        stack.full = true;
                    }
                });
            }
            return ok;
        }
        case "properties": return kernel.dm_mat_stack_set_layer_props(ptr, ...args);
        case "remove": return kernel.dm_mat_stack_remove_layer(ptr, ...args);
        case "move": return kernel.dm_mat_stack_move_layer(ptr, ...args);
        case "duplicate": return kernel.dm_mat_stack_duplicate_layer(ptr, ...args);
        case "fillMask": return kernel.dm_mat_stack_add_mask_fill(ptr, ...args);
        case "invertMask": return kernel.dm_mat_stack_invert_mask(ptr, ...args);
        case "clearMask": return kernel.dm_mat_stack_clear_mask(ptr, ...args);
        case "fillMaps": {
            const [layer, size, ...defaults] = args;
            return withMaterialMaps(kernel, size, defaults, maps,
                (...ptrs) => !!kernel.dm_mat_stack_set_fill_pbr_maps(ptr, layer, size, size, ...ptrs));
        }
        case "bakeColors":
            kernel.dm_mat_stack_sync_uv_gutter(ptr, scene, mesh);
            return !!kernel.dm_mat_stack_bake_vertex_colors(ptr, scene, mesh, args[0]);
        case "layers": return layerInfo(kernel, ptr);
        case "streamRgba": return streamTextures(kernel, stack);
        case "snapshot": case "snapshotRgba":
            stack.full = true;
            return {layers: layerInfo(kernel, ptr), maps: readTextures(kernel, stack, command === "snapshotRgba"), width: stack.width, height: stack.height, columns: stack.columns, rows: stack.rows};
        default: throw Error("Unknown paint operation");
    }
}

function exportMap(kernel, ptr, command, [code, u, v], maps) {
    kernel.dm_mat_stack_evaluate_dirty(ptr);
    if (command === "exportMtlx") {
        const nameBytes = maps?.[0];
        const nameLen = nameBytes ? nameBytes.length : 0;
        return withAllocation(kernel, nameLen + 5, buf => {
            const lenPtr = buf;
            const namePtr = nameLen ? buf + 4 : 0;
            if (nameLen) {
                const utf8 = new Uint8Array(kernel.memory.buffer, namePtr, nameLen + 1);
                utf8.set(nameBytes);
                utf8[nameLen] = 0;
            }
            const bytes = kernel.dm_mat_stack_export_mtlx(ptr, namePtr, lenPtr);
            if (!bytes) return new Uint8Array();
            const size = new DataView(kernel.memory.buffer).getUint32(lenPtr, true);
            try {
                return new Uint8Array(kernel.memory.buffer, bytes, size).slice();
            } finally {
                kernel.dm_bytes_free(bytes, size);
            }
        });
    }
    if (command === "exportTile") {
        const copy = (out, cap) => kernel.dm_mat_stack_export_udim_tile_png(ptr, code, u, v, out, cap);
        const size = copy(0, 0);
        if (!size) return new Uint8Array();
        return withAllocation(kernel, size, out => {
            const written = copy(out, size);
            return new Uint8Array(kernel.memory.buffer, out, written).slice();
        });
    }
    return withAllocation(kernel, 4, len => {
        const bytes = command === "exportExr" ? kernel.dm_mat_stack_export_exr(ptr, code, len)
            : command === "exportPacked" ? kernel.dm_mat_stack_export_packed_png(ptr, code, len)
            : kernel.dm_mat_stack_export_png(ptr, code, 0, Number(code === 0), len);
        if (!bytes) return new Uint8Array();
        const size = new DataView(kernel.memory.buffer).getUint32(len, true);
        try {
            return new Uint8Array(kernel.memory.buffer, bytes, size).slice();
        } finally {
            kernel.dm_bytes_free(bytes, size);
        }
    });
}
