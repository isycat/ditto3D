// The worker owns every scene pointer. Only snapshots cross the worker boundary.
const ready = (async () => {
    const response = await fetch(new URL("dittomesh_wasm.wasm", import.meta.url));
    if (!response.ok) throw Error(response.statusText);
    const {
        instance
    } = await WebAssembly.instantiateStreaming(response);
    return instance.exports;
})();
let scene, active;

function withAllocation(kernel, size, action) {
    const ptr = kernel.dm_wasm_alloc(size);
    if (!ptr) throw Error("Kernel allocation failed");
    try {
        return action(ptr);
    } finally {
        kernel.dm_wasm_free(ptr, size);
    }
}

function snapshot(k, id) {
    return withAllocation(k, 80, ptr => {
        if (!k.dm_mesh_sync_surface_render_view(scene, id, ptr)) throw Error("Invalid mesh");
        const memory = k.memory.buffer;
        const view = new DataView(memory, ptr, 80);
        const copy = (offset, size) => new Uint8Array(memory, view.getUint32(offset, true), size).slice()
        .buffer;
        return {
            id,
            vertices: copy(0, view.getUint32(12, true) * 48),
            indices: copy(4, view.getUint32(16, true) * 12)
        };
    });
}

function execute(k, op, bytes) {
    scene ??= k.dm_scene_create();
    let mesh;
    switch (op) {
        case "raycast":
            return withAllocation(k, 56, ptr => {
                k.dm_scene_raycast(ptr, scene, ...bytes);
                const view = new DataView(k.memory.buffer, ptr, 56);
                if (!view.getUint32(28, true)) return null;
                return {
                    meshId: view.getBigUint64(0, true).toString(),
                    t: view.getFloat32(8, true),
                    triIndex: view.getUint32(20, true), faceIndex: view.getUint32(24, true),
                    posX: view.getFloat32(32, true), posY: view.getFloat32(36, true), posZ: view.getFloat32(40, true),
                    normX: view.getFloat32(44, true), normY: view.getFloat32(48, true), normZ: view.getFloat32(52, true)
                };
            });
        case "subdivide":
            withAllocation(k, 16, ptr => k.dm_edit_subdivide_catmull_clark(ptr, scene, active, 1));
            mesh = active;
            break;
        case "seams":
            k.dm_uv_auto_seams(scene, active, 45);
            mesh = active;
            break;
        case "export":
            return withAllocation(k, 4, length => {
                const { id, format } = bytes;
                let ptr;
                switch (format) {
                    case "Stl": ptr = k.dm_mesh_export_stl(scene, id, length); break;
                    case "Glb": ptr = k.dm_io_export_glb_scene(scene, id, 0, length); break;
                    case "Fbx": ptr = k.dm_io_export_fbx_binary(scene, id, 0, length); break;
                    case "Usda": ptr = k.dm_io_export_usda(scene, id, 0, length); break;
                    default: throw Error("Unknown mesh export format");
                }
                if (!ptr) throw Error("Scene export failed");
                const size = new DataView(k.memory.buffer).getUint32(length, true);
                try {
                    return new Uint8Array(k.memory.buffer, ptr, size).slice();
                } finally {
                    k.dm_bytes_free(ptr, size);
                }
            });
        case "cube":
            mesh = k.dm_mesh_create_cube(scene, 1);
            break;
        case "sphere":
            mesh = k.dm_mesh_create_uv_sphere(scene, 0.75, 32, 24);
            break;
        case "obj":
        case "stl":
            mesh = withAllocation(k, bytes.length, ptr => {
                new Uint8Array(k.memory.buffer, ptr, bytes.length).set(bytes);
                return k["dm_mesh_import_" + op](scene, ptr, bytes.length);
            });
            break;
        default:
            throw Error("Unknown scene command");
    }
    if (!mesh) throw Error("Kernel rejected mesh");
    active = mesh;
    return {
        ...snapshot(k, mesh),
        ...overlays(k, mesh)
    };
}

function overlays(k, id) {
    return withAllocation(k, 144, ptr => {
        const edit = ptr + 80;
        if (!k.dm_mesh_sync_render_view(scene, id, ptr) || !k.dm_mesh_sync_edit_overlay(scene, id, edit))
            throw Error("Invalid overlay");
        const mem = k.memory.buffer,
            view = new DataView(mem);
        const word = p => view.getUint32(p, true);
        const count = word(ptr + 36);
        const axes = [0, 4, 8].map(offset => new Float32Array(mem, word(ptr + offset), count));
        const corners = [
            [-1, -1],
            [1, -1],
            [-1, 1],
            [-1, 1],
            [1, -1],
            [1, 1]
        ];
        const points = new Float32Array(count * 60);
        for (let i = 0; i < count; i++) {
            const pos = axes.map(a => a[i]);
            corners.forEach(([u, v], j) => points.set([...pos, u, v, .92, .72, .37, 1, 6], i * 60 + j * 10));
        }
        const edges = word(edit + 8),
            flags = new Uint8Array(mem, word(edit + 4), edges);
        const pairs = new Uint32Array(mem, word(edit), 2 * edges),
            lines = [];
        for (let i = 0; i < edges; i++)
            if (flags[i] & 18) {
                for (const index of pairs.subarray(i * 2, i * 2 + 2)) lines.push(...axes.map(a => a[index]), 1,
                    .24, .14, 1);
            }
        return {
            points: points.buffer,
            seams: new Float32Array(lines).buffer
        };
    });
}
self.onmessage = async ({
    data: {
        request,
        op,
        bytes
    }
}) => {
    try {
        const mesh = execute(await ready, op, bytes);
        const buffers = mesh instanceof Uint8Array ? [mesh.buffer] :
            mesh?.vertices ? [mesh.vertices, mesh.indices, mesh.points, mesh.seams] : [];
        self.postMessage({
            request,
            mesh
        }, buffers);
    } catch (error) {
        self.postMessage({
            request,
            error: String(error)
        });
    }
};
