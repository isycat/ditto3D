import {paintCommand, releasePaintStack} from "../../wasmJsMain/resources/scene-paint.mjs";

globalThis.TextDecoder ??= class { decode(bytes) { return String.fromCharCode(...bytes); } };
const {instance} = await WebAssembly.instantiate(readbuffer(arguments[0]));
const k = instance.exports;
const scene = k.dm_scene_create();
const mesh = k.dm_mesh_create_cube(scene, 2);
const call = (command, ...args) => paintCommand(k, scene, {mesh, command, args});
try {
    const columns = call("prepare", 0.95, 0.02);
    if (columns !== 1) throw Error("Cube tile count");
    call("create", 32, columns, 2);
    const fillId = call("fill", .4, .45, .5, 1, .2, .4, 0);
    const paintId = call("paint");
    call("bakeColors", paintId);
    const {layers, maps} = call("snapshot");
    if (layers.length !== 2 || layers[0].id !== fillId || layers[1].id !== paintId || layers[1].kind !== 1)
        throw Error("Native layers did not round-trip");
    if (maps.length !== 4 || maps.some(map => map.length !== 32 * 32) || !maps[0].some(pixel => pixel !== 0))
        throw Error("Missing packed paint maps");
    call("saveUndo");
    call("properties", fillId, 0, .35, 0, 7);
    let fill = call("snapshot").layers[0];
    if (fill.visible || Math.abs(fill.opacity - .35) > .001 || fill.channels !== 7) throw Error("Layer properties");
    call("undo");
    if (!call("snapshot").layers[0].visible) throw Error("Layer undo");
    call("redo");
    if (call("snapshot").layers[0].visible) throw Error("Layer redo");
    call("properties", fillId, 1, 1, 0, 63);
    const solid = new Int32Array(16).fill(0xffff0000);
    paintCommand(k, scene, {mesh, command:"fillMaps", args:[fillId,4,0,0x80ff7a00,0xff000000], maps:[solid,null,null]});
    const filled = call("snapshot").maps[0];
    if (!filled.some(pixel => (pixel & 0x00ffffff) === 0xff0000)) throw Error("Material evaluator pixels");
    paintCommand(k, scene, {mesh, command:"dabs2d",
        args:[paintId,0,0,0,0,1,0,1,0,0,.4,.5,.28,1,0,0,0,1], maps:[Float32Array.of(.4,.4,.5,.4)]});
    const painted = call("snapshot");
    if (!painted.maps[0].some((pixel, i) => pixel !== filled[i])) throw Error("2D paint did not change a pixel");
    if (call("target", fillId, 0) !== paintId || call("target", fillId, 1) !== fillId) throw Error("Paint target");
    call("brush", 0,0,0, 0,0,0,1, 0.5, 0,0,0,1,1, 0);
    if (!call("begin", paintId)) throw Error("Begin stroke");
    const hits = paintCommand(k, scene, {mesh, command:"ribbon",
        args:[paintId, 31,0,0,1,1,.1,.3,.5,.75,1,0,0,0,0,0,1,1,0,1,0,0,0,0],
        maps:[Float32Array.of(0,0,1,.2,0,1)]});
    if (!hits || !call("end") || !call("count")) throw Error("3D paint stroke");
    const stroked = call("snapshot");
    if (!stroked.maps[0].some((pixel, i) => pixel !== painted.maps[0][i])) throw Error("3D stroke missed");
    const rgba = call("snapshotRgba").maps;
    stroked.maps.forEach((map, slot) => {
        const bytes = new Uint8Array(rgba[slot].buffer);
        map.forEach((color, i) => {
            const roundtrip = bytes[i*4+3] << 24 | bytes[i*4] << 16 | bytes[i*4+1] << 8 | bytes[i*4+2];
            if (roundtrip !== color) throw Error("GPU paint channel order");
        });
    });
    const pick = call("sample",0,0,1);
    if (pick.length !== 6 || !pick.every(Number.isFinite)) throw Error("Sample paint");
    for (const command of ["exportTile","exportChannel","exportPacked","exportExr"]) {
        const bytes = call(command, command === "exportExr" ? 1 : 0, 0, 0);
        if (bytes.length < 8 || bytes[0] !== (command === "exportExr" ? 0x76 : 0x89)) throw Error(command);
    }
    if (!call("begin", paintId)) throw Error("Begin material stroke");
    const mappedHits = paintCommand(k, scene, {mesh, command:"ribbon",
        args:[paintId, 31,0,0,1,1,.1,.3,.5,.75,1,0,0,0,0,0,1,1,0,1,4,0,0x80ff7a00,0xff000000],
        maps:[Float32Array.of(0,0,1,.2,0,1),solid,null,null]});
    if (!mappedHits || !call("end")) throw Error("Material stamp");
    if (!call("snapshot").maps[0].some((pixel, i) => pixel !== stroked.maps[0][i])) throw Error("No mapped brush pixels");
    call("reproject",16,1,1);
    const resized = call("snapshot");
    if (resized.width !== 16 || resized.maps[0].length !== 256 || resized.layers[1].id !== paintId) throw Error("Reprojection lost the stack");
    const archived = call("archive");
    releasePaintStack(k, mesh);
    paintCommand(k, scene, {mesh, command: "restore", args: [], maps: [archived]});
    const restored = call("snapshot");
    if (restored.width !== resized.width || restored.layers.length !== resized.layers.length ||
        restored.maps.some((map, i) => map.some((pixel, j) => pixel !== resized.maps[i][j])))
        throw Error("Paint archive changed the restored texture");
    const again = call("archive");
    if (again.length !== archived.length || !again.every((byte, i) => byte === archived[i]))
        throw Error("Reopened paint archive changed");
    print("Paint layers, undo/redo, mapped material fill, 2D and 3D strokes, sampling, PBR exports, packing and UV reprojection passed.");
} finally {
    releasePaintStack(k, mesh);
    k.dm_scene_destroy(scene);
}
