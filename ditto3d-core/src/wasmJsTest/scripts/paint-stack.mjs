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
    // OpenPBR secondary-lobe channels pack into slot 4 (A=sss, R=coat, G=coat_r, B=fuzz) and Opacity into base alpha.
    const utf8 = text => Uint8Array.from(text, ch => ch.charCodeAt(0));
    const fillLayer = call("snapshot").layers[0].id;
    for (const [name, value] of [["Coat", 0.8], ["Coat Roughness", 0.2], ["Sheen", 0.6], ["Subsurface", 0.4], ["Opacity", 0.5]]) {
        paintCommand(k, scene, {mesh, command: "channel", args: [], maps: [utf8(name)]});
        paintCommand(k, scene, {mesh, command: "fillCustom", args: [fillLayer, value, value, value, 1], maps: [utf8(name)]});
    }
    const openPbrArgb = call("snapshot").maps;
    if (openPbrArgb.length !== 5) throw Error("Expected 5 maps when OpenPBR channels are active");
    const lobePx = openPbrArgb[4][0];
    const [sss, coat, coatR, fuzz] = [(lobePx >>> 24) & 255, (lobePx >>> 16) & 255, (lobePx >>> 8) & 255, lobePx & 255];
    if (Math.abs(sss - 102) > 1 || Math.abs(coat - 204) > 1 || Math.abs(coatR - 51) > 1 || Math.abs(fuzz - 153) > 1)
        throw Error("Unexpected ARGB OpenPBR lobes: " + [coat, coatR, fuzz, sss]);
    const baseAlpha = (openPbrArgb[0][0] >>> 24) & 255;
    if (Math.abs(baseAlpha - 127) > 1) throw Error("Unexpected Opacity alpha in base color: " + baseAlpha);
    const openPbrRgba = call("snapshotRgba").maps;
    if (openPbrRgba.length !== 5) throw Error("Expected 5 RGBA maps when OpenPBR channels are active");
    const rgbaBytes = new Uint8Array(openPbrRgba[4].buffer, 0, 4);
    if (rgbaBytes[0] !== coat || rgbaBytes[1] !== coatR || rgbaBytes[2] !== fuzz || rgbaBytes[3] !== sss)
        throw Error("Unexpected RGBA OpenPBR byte order: " + Array.from(rgbaBytes));
    const baseRgbaBytes = new Uint8Array(openPbrRgba[0].buffer, 0, 4);
    if (baseRgbaBytes[3] !== baseAlpha) throw Error("Unexpected RGBA base alpha: " + baseRgbaBytes[3]);
    // Verify MaterialX v1.39 export reflects composited OpenPBR Fill values and updates after Fill edit.
    const mtlxFloat = (xml, name) => Number(xml.match(new RegExp(`name="${name}" type="float" value="([0-9.]+)"`))?.[1]);
    const mtlx1 = new TextDecoder().decode(paintCommand(k, scene, {mesh, command: "exportMtlx", args: [], maps: [utf8("LacquerVelvet")]}));
    const coat1 = mtlxFloat(mtlx1, "coat_weight");
    const fuzz1 = mtlxFloat(mtlx1, "fuzz_weight");
    const sss1 = mtlxFloat(mtlx1, "subsurface_weight");
    if (!mtlx1.includes('<materialx version="1.39">') || !mtlx1.includes('<open_pbr_surface name="SR_LacquerVelvet"') ||
        !(coat1 > 0.2 && fuzz1 > 0.15 && sss1 > 0.1)) {
        throw Error("Unexpected MaterialX export: " + mtlx1);
    }
    paintCommand(k, scene, {mesh, command: "fillCustom", args: [fillLayer, 0.25, 0.25, 0.25, 1], maps: [utf8("Coat")]});
    const mtlx2 = new TextDecoder().decode(paintCommand(k, scene, {mesh, command: "exportMtlx", args: [], maps: [utf8("LacquerVelvet")]}));
    const coat2 = mtlxFloat(mtlx2, "coat_weight");
    if (!(coat2 > 0.05 && coat2 < coat1 * 0.45)) {
        throw Error("MaterialX export did not reflect updated Fill coat value: " + coat1 + " -> " + coat2);
    }
    print("Paint layers, undo/redo, mapped material fill, 2D and 3D strokes, sampling, PBR exports, packing, OpenPBR lobes, MaterialX and UV reprojection passed.");
} finally {
    releasePaintStack(k, mesh);
    k.dm_scene_destroy(scene);
}
