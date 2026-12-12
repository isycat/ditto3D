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

fun DittoSceneSculpt.maskByFaceSet(meshId: Long, faceSetId: Int, value: Float = 1f): Int =
    scene.native.parity.dmSculptMaskByFaceSet.invokeExact(scene.scenePtr, meshId, faceSetId, value) as Int

data class TopologyRakeParams(
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val dx: Float,
    val dy: Float,
    val dz: Float,
    val radius: Float,
    val strength: Float,
)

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
