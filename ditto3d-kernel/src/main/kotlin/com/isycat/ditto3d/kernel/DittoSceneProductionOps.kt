package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

private const val MESH_STATS_BYTES = 48L
private const val OFF_EDGE_COUNT = 4L
private const val OFF_FACE_COUNT = 8L
private const val OFF_TRI_COUNT = 12L
private const val OFF_BOUNDARY = 16L
private const val OFF_NON_MANIFOLD = 20L
private const val OFF_DEGENERATE = 24L
private const val OFF_WATERTIGHT = 28L
private const val OFF_AREA = 32L
private const val OFF_VOLUME = 36L
private const val OFF_CAD_FACE = 8L

data class KernelMeshAudit(
    val vertexCount: Int,
    val edgeCount: Int,
    val faceCount: Int,
    val triCount: Int,
    val boundaryEdges: Int,
    val nonManifoldEdges: Int,
    val degenerateTris: Int,
    val isWatertight: Boolean,
    val surfaceArea: Float,
    val signedVolume: Float,
)

data class KernelCadProvenance(val bodyId: Long, val faceId: Int)

fun DittoScene.auditMesh(meshId: Long): KernelMeshAudit? = Arena.ofConfined().use { arena ->
    val seg = arena.allocate(MESH_STATS_BYTES, DittoScene.INT_BYTES)
    val ok = native.production.dmMeshAuditStats.invokeExact(scenePtr, meshId, seg) as Int
    if (ok == 0) return null
    KernelMeshAudit(
        vertexCount = seg.get(ValueLayout.JAVA_INT, 0L),
        edgeCount = seg.get(ValueLayout.JAVA_INT, OFF_EDGE_COUNT),
        faceCount = seg.get(ValueLayout.JAVA_INT, OFF_FACE_COUNT),
        triCount = seg.get(ValueLayout.JAVA_INT, OFF_TRI_COUNT),
        boundaryEdges = seg.get(ValueLayout.JAVA_INT, OFF_BOUNDARY),
        nonManifoldEdges = seg.get(ValueLayout.JAVA_INT, OFF_NON_MANIFOLD),
        degenerateTris = seg.get(ValueLayout.JAVA_INT, OFF_DEGENERATE),
        isWatertight = seg.get(ValueLayout.JAVA_INT, OFF_WATERTIGHT) != 0,
        surfaceArea = seg.get(ValueLayout.JAVA_FLOAT, OFF_AREA),
        signedVolume = seg.get(ValueLayout.JAVA_FLOAT, OFF_VOLUME),
    )
}

fun DittoScene.repairManifold(meshId: Long, weldEps: Float): Boolean =
    (native.production.dmMeshRepairManifold.invokeExact(scenePtr, meshId, weldEps) as Int) != 0

fun DittoScene.cadProvenanceOfFace(meshId: Long, meshFace: Int): KernelCadProvenance? = Arena.ofConfined().use { arena ->
    val res = native.production.dmCadProvenanceOfFace.invokeExact(
        arena as SegmentAllocator,
        scenePtr,
        meshId,
        meshFace,
    ) as MemorySegment
    val bodyId = res.get(ValueLayout.JAVA_LONG, 0L)
    if (bodyId == 0L) return null
    KernelCadProvenance(bodyId, res.get(ValueLayout.JAVA_INT, OFF_CAD_FACE))
}

fun DittoScene.cadSelectByFace(meshId: Long, bodyId: Long, cadFaceId: Int): Int =
    native.production.dmCadSelectByFace.invokeExact(scenePtr, meshId, bodyId, cadFaceId) as Int

fun DittoScene.weightMirrorGroup(meshId: Long, srcGroup: Int, dstGroup: Int, autoNormalize: Boolean): Int =
    native.production.dmWeightMirrorGroup.invokeExact(
        scenePtr,
        meshId,
        srcGroup.toShort(),
        dstGroup.toShort(),
        if (autoNormalize) 1 else 0,
    ) as Int

fun DittoScene.weightTransfer(srcMeshId: Long, dstMeshId: Long): Int =
    native.production.dmWeightTransfer.invokeExact(scenePtr, srcMeshId, dstMeshId) as Int

fun DittoScene.weightNormalizeAll(meshId: Long, lockActiveGroup: Int): Int =
    native.production.dmWeightNormalizeAll.invokeExact(scenePtr, meshId, lockActiveGroup) as Int

fun DittoScene.weightLimitTotal(meshId: Long, maxInfluences: Int): Int =
    native.production.dmWeightLimitTotal.invokeExact(scenePtr, meshId, maxInfluences) as Int
