package com.isycat.ditto3d.kernel

/** Conversion rule for [DittoSceneEdit.convertSelection] matching `SelectConvertMode` in `dittomesh`. */
enum class SelectConvertMode(val code: Int) {
    /** Strict Blender mode switch (e.g. Vertex->Face selects a face iff all its corner vertices are selected). */
    Contract(0),

    /** Expanding mode switch (keeps elements touching any selected source element). */
    Expand(1),

    /** Perimeter / rim extraction (e.g. Face->Edge selects only outer boundary edges). */
    BoundaryOnly(2),
}

fun DittoSceneEdit.convertSelection(
    meshId: Long,
    from: SelectionDomain,
    to: SelectionDomain,
    mode: SelectConvertMode = SelectConvertMode.Contract,
): Int = scene.native.ops.dmSelectConvert.invokeExact(scene.scenePtr, meshId, from.code, to.code, mode.code) as Int

fun DittoSceneEdit.selectShortestPath(meshId: Long, domain: SelectionDomain, startIdx: Int, endIdx: Int): Int = when (domain) {
    SelectionDomain.Vertex -> scene.native.ops.dmEditSelectShortestPath.invokeExact(
        scene.scenePtr,
        meshId,
        startIdx,
        endIdx,
    ) as Int
    SelectionDomain.Edge -> scene.native.ops.dmSelectShortestPathEdge.invokeExact(
        scene.scenePtr,
        meshId,
        startIdx,
        endIdx,
        0,
    ) as Int
    SelectionDomain.Face -> scene.native.ops.dmSelectShortestPathFace.invokeExact(
        scene.scenePtr,
        meshId,
        startIdx,
        endIdx,
        0,
    ) as Int
}
