package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import kotlin.math.cos
import kotlin.math.sin

fun DittoSceneEdit.connectVertexPairs(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.round3.dmMeshConnectVertexPairs.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
        ) as MemorySegment,
    )
}

/** Applies a CSG Boolean operation (`0 = Union`, `1 = Cut/Difference`, `2 = Intersect`) on [meshA] using [meshB]. */
fun DittoSceneEdit.meshBoolean(meshA: Long, meshB: Long, op: Int): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.round3.dmMeshBoolean.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshA,
            meshB,
            op,
        ) as MemorySegment,
    )
}

fun DittoSceneSculpt.clothFilter(meshId: Long, forceKind: Int, strength: Float = 0.12f, substeps: Int = 2): Int =
    scene.native.round3.dmMeshClothFilter.invokeExact(scene.scenePtr, meshId, forceKind, strength, substeps) as Int

fun DittoSceneUv.mirrorSelected(meshId: Long, axis: Int): Int =
    scene.native.round3.dmUvMirrorSelected.invokeExact(scene.scenePtr, meshId, axis) as Int

fun DittoSceneMaterialStack.addNoiseMask(
    layerId: Int,
    scale: Float = 4f,
    balance: Float = 0.5f,
    contrast: Float = 0.5f,
    seed: Int = 7,
): Boolean = (scene.native.round3.dmMatStackAddMaskNoise.invokeExact(stackPtr, layerId, scale, balance, contrast, seed) as Int) != 0

fun DittoSceneMaterialStack.addLayerFilter(layerId: Int, filterKind: Int, p0: Float = 0f, p1: Float = 0f, p2: Float = 0f): Boolean =
    (scene.native.round3.dmMatStackAddLayerFilter.invokeExact(stackPtr, layerId, filterKind, p0, p1, p2) as Int) != 0

fun DittoSceneMaterialStack.clearLayerFilters(layerId: Int): Boolean =
    (scene.native.round3.dmMatStackClearLayerFilters.invokeExact(stackPtr, layerId) as Int) != 0

/** Sets 3D paint material alignment (`0=BrushAligned, 1=ModelAligned, 2=WorldAligned, 3=Uv`). */
fun DittoSceneMaterialStack.setBrushAlignment(alignmentCode: Int): Boolean =
    (scene.native.round3.dmMatStackSetBrushAlignment.invokeExact(stackPtr, alignmentCode) as Int) != 0

/** Sets a bone's local pose rotation (Euler XYZ degrees) and evaluates live DQS skinning onto [meshId]. */
fun DittoSceneRig.poseBoneEulerAndSkin(meshId: Long, boneIndex: Short, rxDeg: Float, ryDeg: Float, rzDeg: Float): Int {
    val rad = (kotlin.math.PI / 180.0).toFloat()
    val hx = rxDeg * rad * 0.5f
    val hy = ryDeg * rad * 0.5f
    val hz = rzDeg * rad * 0.5f
    val (cx, sx) = cos(hx) to sin(hx)
    val (cy, sy) = cos(hy) to sin(hy)
    val (cz, sz) = cos(hz) to sin(hz)
    val qx = sx * cy * cz - cx * sy * sz
    val qy = cx * sy * cz + sx * cy * sz
    val qz = cx * cy * sz - sx * sy * cz
    val qw = cx * cy * cz + sx * sy * sz
    val ok = scene.native.round3.dmSkeletonSetPoseTrs.invokeExact(
        skelPtr,
        boneIndex,
        0f,
        0f,
        0f,
        qx,
        qy,
        qz,
        qw,
        1f,
        1f,
        1f,
    ) as Int
    if (ok == 0) return 0
    return scene.native.round3.dmSkeletonEvaluateAndSkin.invokeExact(skelPtr, scene.scenePtr, meshId, 1) as Int
}
