import { RequestWorker } from "./request-worker.mjs";
import { applyPaintUpdate } from "./paint-snapshot.mjs";
export class WorkerScene extends RequestWorker {
    constructor() { super(new URL("./scene-worker.mjs", import.meta.url)); }
    ingestCad(bodyId, positions, normals, indices, faces) {
        return this.command("ingestCad", { bodyId: BigInt(bodyId), positions, normals, indices, faces },
            [positions, normals, indices, faces].filter(Boolean).map(array => array.buffer));
    }
    primitive(symbol, parameters) {
        return this.command("primitive", { symbol, parameters });
    }
    evalGeoGraph(targetId, kinds, in0s, in1s, params, outputIdx) {
        return this.command("evalGeoGraph", { targetId: BigInt(targetId), kinds, in0s, in1s, params, outputIdx },
            [kinds.buffer, in0s.buffer, in1s.buffer, params.buffer]);
    }
    rigCommand(op, skeletonId, meshId, args) {
        return this.command("rigCommand", {op, skeletonId: BigInt(skeletonId), meshId: BigInt(meshId), args});
    }
    snapshot(id) { return this.command("snapshot", BigInt(id)); }
    summary(id) { return this.command("summary", BigInt(id)); }
    duplicate(id) { return this.command("duplicate", BigInt(id)); }
    faceGroups(id) { return this.command("faceGroups", BigInt(id)); }
    assignFaceGroup(id, group) { return this.command("assignFaceGroup", {id: BigInt(id), group}); }
    meshTool(op, id, parameters, data) {
        return this.command("meshTool", {op, id: BigInt(id), parameters, data}, data?.buffer ? [data.buffer] : []);
    }
    fitConstruction(id, context, kind) { return this.command("fitConstruction", {id: BigInt(id), context, kind}); }
    uvOverlay(id) { return this.command("uvOverlay", BigInt(id)); }
    enforceSelectionInvariant(allowedIds, allowedDomain) {
        return this.command("enforceSelectionInvariant", {
            allowedIds: allowedIds.map(id => BigInt(id)),
            allowedDomain,
        });
    }
    meshOperation(op, id, parameters) { return this.command("meshOperation", { op, id: BigInt(id), parameters }); }
    remove(id) {
        this.paintMaps.delete(id);
        return this.command("remove", BigInt(id));
    }
    raycast(ray) {
        return this.command("raycast", ray);
    }
    readSceneFile(extension, contents) {
        return this.command("readSceneFile", {extension, contents}, [contents.buffer]);
    }
    paintMaps = new Map();
    paintCommand(id, command, args, maps) {
        if (command === "release") this.paintMaps.delete(id);
        if (command === "snapshotRgba") {
            return this.command("paintCommand", {mesh: BigInt(id), command: "streamRgba"}).then(update => {
                update.maps = applyPaintUpdate(this.paintMaps.get(id), update);
                this.paintMaps.set(id, update.maps);
                return update;
            });
        }
        if (command === "paintDragStep" || command === "dabs2dAndStream") {
            return this.command(
                "paintCommand",
                {mesh: BigInt(id), command, args, maps},
                maps?.filter(Boolean).map(array => array.buffer) ?? [],
            ).then(update => {
                if (!update) return null;
                if (update.maps) {
                    update.maps = applyPaintUpdate(this.paintMaps.get(id), update);
                    this.paintMaps.set(id, update.maps);
                }
                return update;
            });
        }
        return this.command("paintCommand", {mesh: BigInt(id), command, args, maps}, maps?.filter(Boolean).map(array => array.buffer) ?? []);
    }
    inputRaw(op, id, args) {
        return this.command("input", {op, id: BigInt(id), args});
    }
    setVertexColors(id, rgba) {
        return this.command("setVertexColors", {id: BigInt(id), rgba}, [rgba.buffer]);
    }
    exportMesh(id, format) {
        return this.command("export", { id: BigInt(id), format });
    }
    exportThreeMf(id, name, maxColors, scaleToMm, maxSubdiv) {
        return this.command("export", {id: BigInt(id), format: "ThreeMf", name, maxColors, scaleToMm, maxSubdiv});
    }
}

export default WorkerScene;
