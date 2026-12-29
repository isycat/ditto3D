package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout

private const val LAYER_NAME_BYTES = 256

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

/** A sculpt layer as the kernel has it. */
data class KernelSculptLayer(val name: String, val strength: Float, val muted: Boolean)

fun DittoSceneSculpt.sculptLayers(meshId: Long): List<KernelSculptLayer> = Arena.ofConfined().use { arena ->
    val strength = arena.allocate(ValueLayout.JAVA_FLOAT)
    val muted = arena.allocate(ValueLayout.JAVA_INT)
    val text = arena.allocate(LAYER_NAME_BYTES.toLong())
    val native = scene.native.surface
    List(native.dmSculptLayerCount.invokeExact(scene.scenePtr, meshId) as Int) { index ->
        check((native.dmSculptLayerGet.invokeExact(scene.scenePtr, meshId, index, strength, muted) as Int) != 0)
        val length = native.dmSculptLayerName.invokeExact(scene.scenePtr, meshId, index, text, LAYER_NAME_BYTES) as Int
        val name = text.asSlice(0, length.toLong()).toArray(ValueLayout.JAVA_BYTE).decodeToString().trimEnd('\u0000')
        KernelSculptLayer(name, strength.get(ValueLayout.JAVA_FLOAT, 0), muted.get(ValueLayout.JAVA_INT, 0) != 0)
    }
}

/** The sculpt layer that strokes go to, or -1. */
fun DittoSceneSculpt.activeSculptLayer(meshId: Long): Int =
    scene.native.surface.dmSculptLayerActive.invokeExact(scene.scenePtr, meshId) as Int
