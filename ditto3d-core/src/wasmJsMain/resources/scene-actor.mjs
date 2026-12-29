import { RequestWorker } from "./request-worker.mjs";
import { applyPaintUpdate } from "./paint-snapshot.mjs";

/** The mesh of a paint set. Its key starts with the id of the mesh. */
const meshOf = set => BigInt(set.split(":", 1)[0]);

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
    meshOperation(op, id, parameters, sets) { return this.command("meshOperation", { op, id: BigInt(id), parameters, sets }); }
    remove(id) {
        for (const set of Array.from(this.paintMaps.keys())) if (meshOf(set) === BigInt(id)) this.paintMaps.delete(set);
        return this.command("remove", BigInt(id));
    }
    materialNames(id) { return this.command("materialNames", BigInt(id)); }
    raycast(ray) {
        return this.command("raycast", ray);
    }
    readSceneFile(extension, contents) {
        return this.command("readSceneFile", {extension, contents}, [contents.buffer]);
    }
    readProject(contents) { return this.command("readProject", contents, [contents.buffer]); }
    paintMaps = new Map();
    paintCommand(set, command, args, maps) {
        if (command === "release" || command === "dropTextures") this.paintMaps.delete(set);
        if (command === "snapshotRgba") {
            return this.command("paintCommand", {mesh: meshOf(set), set, command: "streamRgba"}).then(update => {
                update.maps = applyPaintUpdate(this.paintMaps.get(set), update);
                this.paintMaps.set(set, update.maps);
                return update;
            });
        }
        if (command === "liveRgba") {
            return this.command("paintCommand", {mesh: meshOf(set), set, command, args}).then(update => {
                const {width, height, maps} = update;
                // A small copy stands in for the textures while a slider moves, so later updates do not build on it.
                if (maps.length) update.maps = applyPaintUpdate(null, {...update, rects: [{x: 0, y: 0, width, height}]});
                return update;
            });
        }
        if (command === "paintDragStep" || command === "dabs2dAndStream") {
            return this.command(
                "paintCommand",
                {mesh: meshOf(set), set, command, args, maps},
                maps?.filter(Boolean).map(array => array.buffer) ?? [],
            ).then(update => {
                if (!update) return null;
                if (update.maps) {
                    update.maps = applyPaintUpdate(this.paintMaps.get(set), update);
                    this.paintMaps.set(set, update.maps);
                }
                return update;
            });
        }
        return this.command("paintCommand", {mesh: meshOf(set), set, command, args, maps}, maps?.filter(Boolean).map(array => array.buffer) ?? []);
    }
    inputRaw(op, id, args) {
        return this.command("input", {op, id: BigInt(id), args});
    }
    setTriangleColors(id, colors) {
        return this.command("setTriangleColors", {id: BigInt(id), colors}, [colors.buffer]);
    }
    exportMesh(id, format, skeletonId, sets, textures) {
        return this.command("export", { id: BigInt(id), format, skeletonId, sets, textures });
    }
    exportThreeMf(id, sets, name, maxColors, scaleToMm, maxSubdiv, paintMode) {
        return this.command("export", {id: BigInt(id), format: "ThreeMf", sets, name, maxColors, scaleToMm, maxSubdiv, paintMode});
    }
}

export default WorkerScene;
