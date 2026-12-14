package com.isycat.ditto3d.kernel

fun DittoSceneSculpt.setSculptLayerMuted(meshId: Long, layerIdx: Int, muted: Boolean): Boolean = (
    scene.native.parity.dmSculptLayerSetMuted.invokeExact(
        scene.scenePtr,
        meshId,
        layerIdx,
        if (muted) 1 else 0,
    ) as Int
    ) != 0

fun DittoSceneSculpt.mergeSculptLayerDown(meshId: Long, layerIdx: Int): Boolean =
    (scene.native.parity.dmSculptLayerMergeDown.invokeExact(scene.scenePtr, meshId, layerIdx) as Int) != 0

fun DittoSceneSculpt.bakeAllSculptLayers(meshId: Long): Boolean =
    (scene.native.parity.dmSculptLayerBakeAll.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSculpt.removeSculptLayer(meshId: Long, layerIdx: Int): Boolean =
    (scene.native.parity.dmSculptLayerRemove.invokeExact(scene.scenePtr, meshId, layerIdx) as Int) != 0

fun DittoSceneSculpt.moveSculptLayer(meshId: Long, fromIdx: Int, toIdx: Int): Boolean =
    (scene.native.parity.dmSculptLayerMove.invokeExact(scene.scenePtr, meshId, fromIdx, toIdx) as Int) != 0

fun DittoSceneSculpt.setActiveSculptLayer(meshId: Long, layerIdx: Int): Boolean =
    (scene.native.parity.dmSculptLayerSetActive.invokeExact(scene.scenePtr, meshId, layerIdx) as Int) != 0

fun DittoSceneSculpt.maskByFaceSet(meshId: Long, faceSetId: Int, value: Float = 1f): Int =
    scene.native.parity.dmSculptMaskByFaceSet.invokeExact(scene.scenePtr, meshId, faceSetId, value) as Int

fun DittoSceneSculpt.topologyRake(meshId: Long, p: TopologyRakeParams): Int = scene.native.parity.dmSculptTopologyRake.invokeExact(
    scene.scenePtr,
    meshId,
    p.cx,
    p.cy,
    p.cz,
    p.dx,
    p.dy,
    p.dz,
    p.radius,
    p.strength,
) as Int
