import {readSceneFile, writeSceneFile} from "../../wasmJsMain/resources/scene-files.mjs";
import {applyModifiersWithPaint, paintCommand, releasePaint, remeshWithPaint, withPaint} from "../../wasmJsMain/resources/scene-paint.mjs";

globalThis.TextDecoder ??= class { decode(bytes) { return String.fromCharCode(...bytes); } };
const {instance} = await WebAssembly.instantiate(readbuffer(arguments[0]));
const k = instance.exports;
const scene = k.dm_scene_create();
const mesh = k.dm_mesh_create_cube(scene, 2);
const utf8 = text => Uint8Array.from(text, ch => ch.charCodeAt(0));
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
    const before = call("historyPosition");
    call("beginEdit");
    call("properties", fillId, 0, .35, 0, 7);
    call("endEdit", 1);
    const after = call("historyPosition");
    let fill = call("snapshot").layers[0];
    if (fill.visible || Math.abs(fill.opacity - .35) > .001 || fill.channels !== 7) throw Error("Layer properties");
    call("seekHistory", before);
    if (!call("snapshot").layers[0].visible) throw Error("Layer undo");
    call("seekHistory", after);
    if (call("snapshot").layers[0].visible) throw Error("Layer redo");
    call("properties", fillId, 1, 1, 0, 63);
    const solid = new Int32Array(16).fill(0xffff0000);
    paintCommand(k, scene, {mesh, command:"fillMaps", args:[fillId,4,0,0x80ff7a00,0xff000000], maps:[solid,null,null]});
    const filled = call("snapshot").maps[0];
    if (!filled.some(pixel => (pixel & 0x00ffffff) === 0xff0000)) throw Error("Material evaluator pixels");
    paintCommand(k, scene, {mesh, command:"dabs2d",
        args:[paintId,0,0,0,0,0,1,0,1,0,0,.4,.5,.28,1,0,0,0,1], maps:[Float32Array.of(.4,.4,.5,.4)]});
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
    if (call("liveRgba", 1024).maps.length) throw Error("A small texture needs no live copy");
    call("resize", 256, columns);
    for (const visible of [0, 1]) {
        call("properties", fillId, visible, 1, 0, 7);
        const live = call("liveRgba", 64);
        if (live.width !== 64 || live.height !== 64 || live.maps.length !== 4 || live.layers.length !== 2) throw Error("Live copy");
        const full = call("snapshotRgba");
        const middle = ({maps, width}) => new Uint8Array(maps[0].buffer).subarray((width / 2 * width + width / 2) * 4).subarray(0, 3);
        const expected = middle(full);
        if (middle(live).some((value, i) => Math.abs(value - expected[i]) > 24)) throw Error("The live copy looks different");
    }
    const spots = [[0,0,1],[.1,.1,1],[.5,.5,1],[-.6,.2,1],[1,.3,.2],[0,1,0]];
    const look = () => ({maps: call("snapshot").maps, spots: spots.map(spot => call("sample", ...spot))});
    const same = (a, b) => a.maps.every((map, i) => map.every((pixel, j) => pixel === b.maps[i][j]));
    const flat = look();
    const steps = [k.dm_mesh_history_position(scene, mesh), call("historyPosition")];
    if (remeshWithPaint(k, scene, mesh, [String(mesh)], .1, 0)[0] !== 0) throw Error("Remesh");
    const remeshed = look();
    if (same(flat, remeshed)) throw Error("The remesh kept the old UVs");
    if (flat.spots.some((spot, i) => spot.some((value, j) => Math.abs(value - remeshed.spots[i][j]) > .05))) throw Error("The remesh moved the paint");
    const remeshSteps = [k.dm_mesh_history_position(scene, mesh), call("historyPosition")];
    const seek = ([shape, paint]) => { k.dm_mesh_seek_history(scene, mesh, shape); call("seekHistory", paint); return look(); };
    if (!same(flat, seek(steps))) throw Error("Undoing the remesh changed the paint");
    if (!same(remeshed, seek(remeshSteps))) throw Error("Repeating the remesh changed the paint");
    seek(steps);
    if (k.dm_modifier_set_slot(scene, mesh, 0xffffffff, 8, 1, .1, 0, 0, 0, 0, 0, 0, 0) !== 0) throw Error("Add the remesh modifier");
    if (applyModifiersWithPaint(k, scene, mesh, [String(mesh)], 0)[0] !== 0) throw Error("Apply the remesh modifier");
    if (!same(remeshed, look())) throw Error("Applying the modifier is not the same as a remesh");
    seek(steps);
    const other = k.dm_scene_duplicate_mesh(scene, mesh);
    paintCommand(k, scene, {mesh: other, command: "copy", args: [-1], maps: [utf8(String(mesh))]});
    const copied = paintCommand(k, scene, {mesh: other, command: "snapshot", args: []}).maps;
    if (!same(flat, {maps: copied})) throw Error("Copied layers look different");
    releasePaint(k, other);
    call("resize", 32);
    for (const command of ["exportTile","exportChannel","exportPacked","exportExr"]) {
        const bytes = call(command, command === "exportExr" ? 1 : 0, 0, 0);
        if (bytes.length < 8 || bytes[0] !== (command === "exportExr" ? 0x76 : 0x89)) throw Error(command);
    }
    const numbered = Int32Array.from({length: 32 * 32}, (_, i) => i);
    const withoutGaps = paintCommand(k, scene, {mesh, command: "withoutGaps", args: [], maps: [numbered]});
    const twice = paintCommand(k, scene, {mesh, command: "withoutGaps", args: [], maps: [withoutGaps]});
    if (withoutGaps.length !== numbered.length || withoutGaps.some((pixel, i) => pixel !== twice[i])) throw Error("Fill the space between the UV islands");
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
    releasePaint(k, mesh);
    paintCommand(k, scene, {mesh, command: "restore", args: [], maps: [archived]});
    const restored = call("snapshot");
    if (restored.width !== resized.width || restored.layers.length !== resized.layers.length ||
        restored.maps.some((map, i) => map.some((pixel, j) => pixel !== resized.maps[i][j])))
        throw Error("Paint archive changed the restored texture");
    const again = call("archive");
    if (again.length !== archived.length || !again.every((byte, i) => byte === archived[i]))
        throw Error("Reopened paint archive changed");
    // OpenPBR secondary-lobe channels pack into slot 4 (A=sss, R=coat, G=coat_r, B=fuzz) and Opacity into base alpha.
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
    const mtlxFloat = (xml, name) => Number(xml.match(new RegExp(`name="${name}" type="float" [^/]*ditto3d_average="([0-9.]+)"`))?.[1]);
    const mtlx1 = new TextDecoder().decode(paintCommand(k, scene, {mesh, command: "exportMaterialX", args: [0], maps: [utf8("LacquerVelvet"), utf8("")]}));
    const coat1 = mtlxFloat(mtlx1, "coat_weight");
    const fuzz1 = mtlxFloat(mtlx1, "fuzz_weight");
    const sss1 = mtlxFloat(mtlx1, "subsurface_weight");
    if (!mtlx1.includes('<materialx version="1.39"') || !mtlx1.includes('<open_pbr_surface name="SR_LacquerVelvet"') ||
        !(coat1 > 0.2 && fuzz1 > 0.15 && sss1 > 0.1)) {
        throw Error("Unexpected MaterialX export: " + mtlx1);
    }
    paintCommand(k, scene, {mesh, command: "fillCustom", args: [fillLayer, 0.25, 0.25, 0.25, 1], maps: [utf8("Coat")]});
    const mtlx2 = new TextDecoder().decode(paintCommand(k, scene, {mesh, command: "exportMaterialX", args: [0], maps: [utf8("LacquerVelvet"), utf8("")]}));
    const coat2 = mtlxFloat(mtlx2, "coat_weight");
    if (!(coat2 > 0.05 && coat2 < coat1 * 0.45)) {
        throw Error("MaterialX export did not reflect updated Fill coat value: " + coat1 + " -> " + coat2);
    }
    // The pictures of an imported model, for the whole layer and for each material.
    const model = k.dm_mesh_create_cube(scene, 2);
    const onModel = (command, args = [], maps = []) => paintCommand(k, scene, {mesh: model, command, args, maps});
    try {
        onModel("create", [64, 1, 0]);
        const layer = onModel("fill", [1, 1, 1, 1, 0, 0.5, 0.5]);
        const picture = argb => new Int32Array(8 * 4).fill(argb);
        const pictures = [0xffff0000 | 0, 0x80ff7a00 | 0, 0xff000000 | 0].map(picture);
        if (!onModel("importedMaps", [layer, -1, 8, 4], pictures)) throw Error("Imported maps were refused");
        const [red, green, blue] = new Uint8Array(onModel("snapshotRgba").maps[0].buffer, 0, 3);
        if (red !== 255 || green !== 0 || blue !== 0) throw Error("Imported color: " + [red, green, blue]);
        if (!onModel("importedMaps", [layer, 0, 8, 4], [...pictures, picture(0xff8080ff | 0)])) throw Error("Slot maps were refused");
        if (!onModel("joinImportedMaps")) throw Error("Slot maps were not joined");
    } finally {
        releasePaint(k, model);
    }
    // Two materials on the same UVs, each with layers of its own.
    const sides = [[1, 3, 4, 2], [5, 6, 8, 7], [1, 2, 6, 5], [3, 7, 8, 4], [1, 5, 7, 3], [2, 4, 8, 6]];
    const box = (x, material, first) => [
        ...Array.from({length: 8}, (_, i) => `v ${x + (i & 1)} ${i >> 1 & 1} ${(i >> 2) - 1}`), `usemtl ${material}`,
        ...sides.map((corners, side) => "f " + corners.map((corner, i) => `${first + corner}/${side * 4 + i + 1}`).join(" ")),
    ];
    const corners = sides.flatMap((_, side) => [[0, 0], [0, 1], [1, 1], [1, 0]].map(([u, v]) =>
        `vt ${(side % 3 + .1 + u * .8) / 3} ${(Math.floor(side / 3) + .1 + v * .8) / 2}`));
    const file = [...corners, ...box(-1.5, "Body", 0), ...box(.5, "Outline", 8)].join("\n") + "\n";
    const pair = BigInt(readSceneFile(k, scene, "obj", utf8(file)).meshes[0].id);
    const keys = [`${pair}:0:0`, `${pair}:1:0`];
    const onSlot = (slot, command, args = [], maps = []) => paintCommand(k, scene, {mesh: pair, set: keys[slot], command, args, maps});
    const colorAt = (slot, x) => Array.from(onSlot(slot, "sample", [x, .5, 0])).slice(0, 3).map(Math.round).join();
    try {
        if (k.dm_mesh_material_count(scene, pair) !== 2) throw Error("The model lost a material");
        [[1, 0, 0], [0, 1, 0]].forEach((color, slot) => {
            onSlot(slot, "create", [64, 1, 0, slot]);
            onSlot(slot, "fill", [...color, 1, 0, .5, .5]);
        });
        const towards = x => [x, .5, 5, 0, 0, -1, 100];
        if (onSlot(0, "raycast", towards(1)).length || onSlot(1, "raycast", towards(1)).length !== 9) throw Error("A ray met the other material");
        if (onSlot(0, "pickSlot", [...towards(-1), 0]) !== 0 || onSlot(0, "pickSlot", [...towards(1), 0]) !== 1 ||
            onSlot(0, "pickSlot", [...towards(9), 0]) !== -1) throw Error("The wrong material was picked");
        const looks = () => [colorAt(0, -1), colorAt(1, 1)].join(" ");
        if (looks() !== "1,0,0 0,1,0") throw Error("Materials on the same UVs share their layers: " + looks());
        const glb = (sets, options) => withPaint(k, sets, (...stacks) => writeSceneFile(k, scene, 0, pair, "Glb", stacks, options));
        if (!(glb([]).length < glb([keys[0]]).length && glb([keys[0]]).length < glb(keys).length)) throw Error("The file lacks a material's textures");
        const pictures = options => new Set(String.fromCharCode(...glb(keys, options)).match(/image\/\w+/g));
        for (const [options, types] of [[undefined, "image/webp"], [{textures: 0}, "image/png"], [{textures: 2}, "image/jpeg,image/png"]]) {
            const found = [...pictures(options)].sort().join();
            if (found !== types) throw Error("The textures of a GLB are " + found);
        }
        const document = String.fromCharCode(...paintCommand(k, scene, {mesh: pair, command: "exportMaterialX", args: [0], maps: ["Pair", "maps", ...keys].map(utf8)}));
        if (document.split("<open_pbr_surface").length !== 3) throw Error("The document lacks a material");
        if (remeshWithPaint(k, scene, pair, keys, .1, 0)[0] !== 0) throw Error("Remesh of two materials");
        if (looks() !== "1,0,0 0,1,0") throw Error("The remesh mixed the materials: " + looks());
        const red = onSlot(0, "archive");
        onSlot(0, "release");
        onSlot(0, "restore", [0], [red]);
        if (looks() !== "1,0,0 0,1,0" || onSlot(0, "raycast", towards(1)).length) throw Error("The archive lost its material");
    } finally {
        releasePaint(k, pair);
    }
    print("Paint layers, two materials on the same UVs, undo/redo, mapped material fill, 2D and 3D strokes, sampling, remeshing, PBR exports, packing, OpenPBR lobes, MaterialX and UV reprojection passed.");
} finally {
    releasePaint(k, mesh);
    k.dm_scene_destroy(scene);
}
