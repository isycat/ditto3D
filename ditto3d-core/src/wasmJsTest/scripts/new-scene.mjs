// Exercise the real browser worker message handler and native Wasm ABI in V8.
const wasmBytes = readbuffer(arguments[0]);
globalThis.self = globalThis;
globalThis.TextDecoder ??= class { decode(bytes) { return String.fromCharCode(...bytes); } };
globalThis.TextEncoder ??= class { encode(text) { return Uint8Array.from(unescape(encodeURIComponent(text)), ch => ch.charCodeAt(0)); } };
globalThis.URL ??= class { constructor(path) { this.pathname = path; } };
globalThis.fetch = async () => ({ok: true});
WebAssembly.instantiateStreaming = async () => WebAssembly.instantiate(wasmBytes);
await import("../../wasmJsMain/resources/scene-worker.mjs");

let request = 0;
function send(op, bytes) {
    return new Promise((resolve, reject) => {
        self.postMessage = reply => reply.error ? reject(Error(reply.error)) : resolve(reply.mesh);
        self.onmessage({data: {request: ++request, op, bytes}});
    });
}
function check(test, why) { if (!test) throw Error(why); }

const id = BigInt(await send("primitive", {symbol: "cube", parameters: [2]}));
const operation = (op, ...parameters) => send("meshOperation", {op, id, parameters});
await operation("subdivide", 4);
const before = await send("summary", id);
check(before.triangleCount === 3072 && before.minY < 0 && before.maxY > 0, "quad sphere bounds/topology " + JSON.stringify(before));
await operation("setMode", 1);
await operation("selectAll", 0);
await operation("translate", 0, -before.minY, 0);
await operation("clear", 0);
await operation("setMode", 0);
const onFloor = await send("summary", id);
check(Math.abs(onFloor.minY) < 1e-5, "New Scene ground placement");
const surface = await send("snapshot", id);
check(surface.vertices.byteLength > 0 && surface.indices.byteLength === 12 * before.triangleCount, "WebGPU surface snapshot");
const hit = await send("raycast", [0, onFloor.maxY + 2, 0, 0, -1, 0, 1000]);
check(hit?.meshId === id.toString() && Math.abs(hit.posY - onFloor.maxY) < 0.01, "pick default object");
await operation("smartProject", Math.PI / 3, 0.02);
const uv = await send("uvOverlay", id);
check(uv.flags.length > 0 && uv.pairs.length === 4 * uv.flags.length, "UV overlay");
const rig = (op, args = []) => send("rigCommand", {op, skeletonId: -1n, meshId: id, args});
check(await rig("add", [-1, 0, 0, 0, 0, 1, 0, 0]) === 0, "root bone");
check(await rig("add", [0, 0, 1, 0, 0, 2, 0, 0]) === 1, "child bone");
check((await rig("world")).length === 14 && await rig("bind"), "posed bones and skin");
check(await rig("pose", [0, 0, 0, Math.SQRT1_2, Math.SQRT1_2]), "pose and skin");
check(await rig("subdiv-bone", [0]) && (await rig("world")).length === 21, "subdivide bone");
const posed = await rig("world");
check(await rig("rest-mesh") && await rig("apply-pose") && await rig("skin"), "apply pose");
const applied = await rig("world");
check(posed.slice(0, 18).every((value, i) => Math.abs(value - applied[i]) < 1e-4), "an applied pose keeps the bones in place");
check(await rig("retire-bone", [2]) && (await rig("world")).length === 21, "a deleted bone keeps its number");
const rigged = await send("export", {id, format: "Glb", skeletonId: "-1"});
const imported = await send("readSceneFile", {extension: "glb", contents: new Uint8Array(rigged)});
check(imported.meshes.length === 1 && imported.skeletons[0].bones.length === 3, "a mesh and its skeleton in a file");
await send("rigCommand", {op: "adopt", skeletonId: -3n, meshId: 0n, args: [imported.skeletons[0].handle]});
check((await rig("world")).length === 21 && await rig("bind"), "an import leaves the skeletons of the scene alone");
const boneless = await send("export", {id, format: "Glb", skeletonId: null});
check(!(await send("readSceneFile", {extension: "glb", contents: new Uint8Array(boneless)})).skeletons.length, "no skeleton asked for");
await send("meshOperation", {op: "setMode", id, parameters: [0]});
const utf8Name = text => Uint8Array.from(text, ch => ch.charCodeAt(0));
await rig("name", [1, ...utf8Name("Elbow")]);
const world = await rig("world");
const project = await send("exportProject", [[id.toString(), "Arm"], [id.toString()], ["-1", "-3"]]);
const again = await send("readProject", project);
check(again.meshes.length === 1 && again.meshes[0].name === "Arm" && again.meshes[0].id !== id.toString(), "saved mesh");
check(again.skeletons.length === 2 && again.skeletons[0].bones[1].name === "Elbow", "saved skeletons, the imported one too");
check(again.skeletons[0].bones.length === 3 && again.skeletons[0].bones[2].name === "", "a deleted bone stays deleted");
await send("rigCommand", {op: "adopt", skeletonId: -2n, meshId: 0n, args: [again.skeletons[0].handle]});
const restoredWorld = await send("rigCommand", {op: "world", skeletonId: -2n, meshId: 0n, args: []});
check(restoredWorld.length === world.length && restoredWorld.every((value, i) => Math.abs(value - world[i]) < 1e-5), "saved pose");
const [activeLayer, ...layerRows] = await send("sculptLayers", [again.meshes[0].id]);
check(Number.isInteger(Number(activeLayer)) && layerRows.length % 3 === 0, "sculpt layer list");
for (const name of ["noise", "scatter", "helix"]) {
    const nodeId = BigInt(await send("primitive", {symbol: "nodes:" + name, parameters: []}));
    check((await send("summary", nodeId)).triangleCount > 0, name);
}
// Match WasmSceneActor.evaluateGeoGraph's typed arrays and nine floats per node.
function subdividedCube(targetId, levels) {
    const params = new Float32Array(18);
    params[0] = 2;
    params[9] = levels;
    return send("evalGeoGraph", {
        targetId, kinds: new Int32Array([0, 22]), in0s: new Int32Array([-1, 0]),
        in1s: new Int32Array([-1, -1]), params, outputIdx: 1,
    });
}
const output = BigInt(await subdividedCube(0n, 1));
check((await send("summary", output)).triangleCount === 48, "Geometry Nodes cube subdivision");
check(BigInt(await subdividedCube(output, 2)) === output, "Graph evaluation replaced the mesh ID");
check((await send("summary", output)).triangleCount === 192, "Graph parameter edit did not update topology");
check((await send("snapshot", output)).indices.byteLength === 192 * 12, "Stale graph render snapshot");
check((await send("shapeKeysList", [output])).length === 0, "Unexpected shape keys");
const levels = await send("multiresInfo", [output]);
await send("multiresOp", [output, "add"]);
check((await send("multiresInfo", [output]))[0] > levels[0], "Multires level not added");
print("New Scene worker: placement, snapshot, raycast, UV, rig, Geometry Nodes, shape keys and multires passed.");

// 3MF entries are stored without compression. Check that the worker uses the selected
// mesh's live stack even before the next viewport snapshot, and respects the color limit.
const mesh = BigInt(await send("primitive", {symbol: "cube", parameters: [2]}));
const plain = async paintMode => String.fromCharCode(...await send("export", {id: mesh, format: "ThreeMf", maxColors: 6, maxSubdiv: 0, paintMode}));
const sides = [0xff0000, 0x00ff00, 0x0000ff, 0xffff00, 0xff00ff, 0x00ffff];
check(await send("setTriangleColors", {id: mesh, colors: Int32Array.from({length: 12}, (_, t) => sides[t >> 1])}), "triangle colors");
const [geometry, standard, slicer] = [await plain(0), await plain(1), await plain(2)];
check(!geometry.includes("colorgroup") && !geometry.includes("project_settings"), "geometry only");
check(sides.every(side => standard.includes("#" + side.toString(16).padStart(6, "0").toUpperCase())), "the color of every side");
check(!standard.includes("project_settings") && slicer.includes("project_settings"), "slicer settings only when asked for");
check(await send("setTriangleColors", {id: mesh, colors: new Int32Array(12).fill(-1)}), "white again");
const paint = (command, ...args) => send("paintCommand", {mesh, command, args});
const threeMf = async (target, maxColors) => {
    const bytes = await send("export", {id: target, format: "ThreeMf", sets: [String(target)], maxColors, scaleToMm: 10, maxSubdiv: 1});
    check(bytes[0] === 80 && bytes[1] === 75, "Missing 3MF ZIP");
    let xml = "";
    for (let i = 0; i < bytes.length; i += 8192) xml += String.fromCharCode(...bytes.subarray(i, i + 8192));
    check(xml.includes("Metadata/project_settings.config") && xml.includes("filament_colour"), "Missing AMS settings");
    return xml;
};
const bare = await threeMf(mesh, 4);
check(bare.includes('x="10') && !bare.includes('paint_color="'), "Unpainted 3MF scale or colors");
await paint("create", 32, await paint("prepare", .95, .02), 0);
const fillId = await paint("fill", 1, 0, 0, 1, 0, .4, 0);
const ordinaryMaps = (await paint("snapshotRgba")).maps;
check(ordinaryMaps.length === 4, "Ordinary material should emit 4 PBR maps without OpenPBR allocation");
const layer = await paint("paint");
await send("paintCommand", {mesh, command: "dabs2d",
    args: [layer, 0, 0, 0, 0, 0, 1, 0, 1, 0, 0, .4, .5, .28, 1, 0, 0, 0, 1],
    maps: [Float32Array.of(.4, .4, .5, .4)]});
const painted = await threeMf(mesh, 4);
check(painted.includes('paint_color="8"') && painted.includes("<m:colorgroup"), "Paint missing in 3MF");
check(!(await threeMf(mesh, 1)).includes('paint_color="'), "3MF color limit ignored");
const utf8 = text => Uint8Array.from(text, ch => ch.charCodeAt(0));
for (const [name, value] of [["Coat", 0.8], ["Coat Roughness", 0.2], ["Sheen", 0.6], ["Subsurface", 0.4]]) {
    await send("paintCommand", {mesh, command: "channel", args: [], maps: [utf8(name)]});
    await send("paintCommand", {mesh, command: "fillCustom", args: [fillId, value, value, value, 1], maps: [utf8(name)]});
}
const openPbrMaps = (await paint("snapshotRgba")).maps;
check(openPbrMaps.length === 5, "OpenPBR material should emit 5 RGBA maps");
const openPbrBytes = new Uint8Array(openPbrMaps[4].buffer, 0, 4);
check(
    Math.abs(openPbrBytes[0] - 204) <= 1 && Math.abs(openPbrBytes[1] - 51) <= 1 &&
    Math.abs(openPbrBytes[2] - 153) <= 1 && Math.abs(openPbrBytes[3] - 102) <= 1,
    "OpenPBR RGBA packing mismatch: " + Array.from(openPbrBytes),
);
const mtlxFloat = (xml, name) => Number(xml.match(new RegExp(`name="${name}" type="float" [^/]*ditto3d_average="([0-9.]+)"`))?.[1]);
const mtlxInitial = new TextDecoder().decode(
    await send("paintCommand", {mesh, command: "exportMaterialX", args: [0], maps: [utf8("BrowserCoat"), utf8("maps")]}),
);
const coat1 = mtlxFloat(mtlxInitial, "coat_weight");
const fuzz1 = mtlxFloat(mtlxInitial, "fuzz_weight");
const sss1 = mtlxFloat(mtlxInitial, "subsurface_weight");
check(
    mtlxInitial.includes('<materialx version="1.39"') &&
    mtlxInitial.includes('<open_pbr_surface name="SR_BrowserCoat"') &&
    coat1 > 0.6 && fuzz1 > 0.45 && sss1 > 0.3,
    "MaterialX export missing OpenPBR inputs: " + mtlxInitial,
);
await send("paintCommand", {mesh, command: "fillCustom", args: [fillId, 0.25, 0.25, 0.25, 1], maps: [utf8("Coat")]});
const mtlxUpdated = new TextDecoder().decode(
    await send("paintCommand", {mesh, command: "exportMaterialX", args: [0], maps: [utf8("BrowserCoat"), utf8("maps")]}),
);
const coat2 = mtlxFloat(mtlxUpdated, "coat_weight");
check(coat2 > 0.15 && coat2 < coat1 * 0.4, "MaterialX did not update after Fill edit: " + coat1 + " -> " + coat2);
await paint("release");
check(await threeMf(mesh, 4) === bare, "3MF reused a released paint stack");
print("Painted 3MF worker export, scaling, filament limit, OpenPBR lobe packing, MaterialX and unpainted fallback passed.");

const grid = size => send("primitive", {symbol: "grid", parameters: [2, 2, size, size]});
const sourceGrid = await grid(4);
const targetGrid = await grid(6);
check(await send("sculptSetAutoMask", [sourceGrid, "1"]) === 1, "Set auto-mask");
check(await send("sculptGetAutoMask", [sourceGrid]) === 1, "Read auto-mask");
check(await send("sculptSetAutoMask", [sourceGrid, "0"]) === 1, "Clear auto-mask");
check(await send("sculptClothFilter", [sourceGrid, "1", "0.25", "3"]) > 0, "Cloth filter");
check(await send("sculptColorFilter", [sourceGrid, "0", "0.2", "0.6", "0.9", "1", "1"]) > 0, "Color fill");
const targetCount = (await send("summary", BigInt(targetGrid))).vertexCount;
const matched = await send("meshTransferData", [sourceGrid, targetGrid, "63", "0"]);
check(targetCount > 0 && matched === targetCount, "Cross-topology transfer " + matched + "/" + targetCount);
print("Auto-masking, cloth and color filters, and cross-topology transfer passed.");

// A mesh with a Shrinkwrap follows later edits of its target, also in what the view is sent.
const wrapped = BigInt(await grid(4));
const wall = BigInt(await grid(6));
const height = async () => (await send("summary", wrapped)).maxY;
await send("meshOperation", {op: "modifierSetSlot", id: wrapped, parameters: [-1, 21, 1, Number(wall)]});
const shownBefore = await send("surfaceSnapshot", {id: wrapped, version: 0});
check(Math.abs(await height()) < 1e-5, "wrapped onto the target");
for (const [op, ...parameters] of [["setMode", 1], ["selectAll", 0], ["translate", 0, 3, 0], ["clear", 0], ["setMode", 0]])
    await send("meshOperation", {op, id: wall, parameters});
const shownAfter = await send("surfaceSnapshot", {id: wrapped, version: shownBefore.version});
const moved = shownAfter.vertices ? new Float32Array(shownAfter.vertices)[1] : new Float32Array(shownAfter.patches[0].bytes.buffer)[1];
check(Math.abs(moved - 3) < 1e-4 && Math.abs(await height() - 3) < 1e-4, "follows the target " + moved);

// The objects of a file become meshes of their own.
const square = (name, y) => `def Mesh "${name}" { point3f[] points = [(0, ${y}, 0), (1, ${y}, 0), (1, ${y}, 1)]
    int[] faceVertexCounts = [3]
    int[] faceVertexIndices = [0, 2, 1] }\n`;
const twoBodies = `#usda 1.0\n( metersPerUnit = 1 upAxis = "Y" )\n${square("body", 1)}${square("body_old", 2)}`;
const bodies = (await send("readSceneFile", {extension: "usda", contents: Uint8Array.from(twoBodies, c => c.charCodeAt(0))})).meshes;
check(bodies.map(body => body.name).join() === "body,body_old", "two objects in a file");
check(Math.abs((await send("summary", BigInt(bodies[1].id))).maxY - 2) < 1e-5, "the second object where the file has it");

// A copied skeleton has its own bones.
await send("rigCommand", {op: "duplicate", skeletonId: -1n, meshId: 0n, args: ["-9"]});
const copiedRig = (op, args = []) => send("rigCommand", {op, skeletonId: -9n, meshId: 0n, args});
const bones = (await copiedRig("world")).length;
check(bones === (await rig("world")).length && bones > 0, "copied skeleton");
await copiedRig("add", [0, 0, 1, 0, 0, 2, 0, 0]);
check((await copiedRig("world")).length === bones + 7 && (await rig("world")).length === bones, "the copy is separate");
print("Shrinkwrap targets and copied skeletons passed.");

// The clips of a file stay with its skeleton, and go out again.
const liftedSquare = `GlobalSettings: { Properties70: { P: "UnitScaleFactor", "double", "Number", "",100 } }
Objects: {
    Geometry: 10, "Geometry::", "Mesh" {
        Vertices: *12 { a: 0,0,0,1,0,0,1,0,-1,0,0,-1 }
        PolygonVertexIndex: *4 { a: 0,1,2,-4 }
    }
    Model: 11, "Model::Square", "Mesh" { }
    Model: 20, "Model::Hip", "LimbNode" { }
    Deformer: 12, "Deformer::", "Skin" { }
    Deformer: 13, "SubDeformer::", "Cluster" {
        Indexes: *4 { a: 0,1,2,3 }
        Weights: *4 { a: 1,1,1,1 }
    }
    AnimationStack: 30, "AnimStack::Lift", "" { }
    AnimationLayer: 31, "AnimLayer::", "" { }
    AnimationCurveNode: 32, "AnimCurveNode::T", "" { }
    AnimationCurve: 33, "AnimCurve::", "" {
        KeyTime: *2 { a: 0,92372316000 }
        KeyValueFloat: *2 { a: 0,4 }
    }
}
Connections: {
    C: "OO",11,0
    C: "OO",20,0
    C: "OO",10,11
    C: "OO",12,10
    C: "OO",13,12
    C: "OO",20,13
    C: "OO",31,30
    C: "OO",32,31
    C: "OP",32,20,"Lcl Translation"
    C: "OP",33,32,"d|Y"
}`;
const lifted = await send("readSceneFile", {extension: "fbx", contents: Uint8Array.from(liftedSquare, c => c.charCodeAt(0))});
const liftedId = BigInt(lifted.meshes[0].id);
await send("rigCommand", {op: "adopt", skeletonId: -20n, meshId: 0n, args: [lifted.skeletons[0].handle]});
const clipsOf = async skeletonId => (await send("rigCommand", {op: "clips", skeletonId, meshId: 0n, args: []})).join();
check(await clipsOf(-20n) === "Lift,2", "the clips of a file");
for (const format of ["Glb", "Fbx"]) {
    const file = new Uint8Array(await send("export", {id: liftedId, format, skeletonId: "-20"}));
    const back = await send("readSceneFile", {extension: format.toLowerCase(), contents: file});
    await send("rigCommand", {op: "adopt", skeletonId: -21n, meshId: 0n, args: [back.skeletons[0].handle]});
    check(await clipsOf(-21n) === "Lift,2", "clips in a " + format);
    check(Math.abs((await send("summary", BigInt(back.meshes[0].id))).maxY) < 1e-4, "the mesh at rest in a " + format);
}
print("Skeleton clips passed.");

const block = String(await send("primitive", {symbol: "cube", parameters: [2]}));
check((await send("modelingLoopCutLines", [block, "-1", "1", "0"])).length === 0, "a loop cut needs an edge");
const loop = await send("modelingLoopCutLines", [block, "0", "2", "0"]);
check(loop.length === 8 * 6 && loop.every(at => Math.abs(at) <= 1), "two loops around a cube");
check((await send("summary", BigInt(block))).triangleCount === 12, "showing a loop cut cuts nothing");
await send("modelingLoopCutMulti", [block, "0", "2", "0"]);
check((await send("summary", BigInt(block))).triangleCount === 28, "the loop cut");
check((await send("modelingEdgeSlideLines", [block, "0.5", "1", "0"])).length === 0, "nothing is selected to slide");
check((await send("modelingVertexSlideLines", [block, "0.5", "1", "0", "0", "1"])).length === 0, "no vertex is selected to slide");
print("Lines of modeling tools passed.");
