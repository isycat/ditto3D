package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

private const val SNAP_QUERY_FLOATS = 6L
private const val FLOATS_PER_POINT = 3
private const val EDIT_RES_TRI_IDX = 3L

data class ModelingSnapHit(val kind: Int, val posNrm6: FloatArray)

data class ModelingBisectArgs(
    val ox: Float,
    val oy: Float,
    val oz: Float,
    val nx: Float,
    val ny: Float,
    val nz: Float,
    val clearInner: Boolean = false,
    val clearOuter: Boolean = false,
    val fillCap: Boolean = true,
)

data class ModelingVertexSlideArgs(
    val factor: Float,
    val gx: Float = 0f,
    val gy: Float = 0f,
    val gz: Float = 0f,
    val clamp: Boolean = true,
)

data class ModelingSnapArgs(val ignoreMeshId: Long, val px: Float, val py: Float, val pz: Float, val snapMask: Int, val maxDist: Float)

fun DittoScene.modelingLoopCutMulti(meshId: Long, startEdge: Int, cuts: Int, offset: Float): EditResult = Arena.ofConfined().use { arena ->
    val seg = native.modeling.dmEditLoopCutMulti.invokeExact(
        arena as SegmentAllocator,
        scenePtr,
        meshId,
        startEdge,
        cuts,
        offset,
    ) as MemorySegment
    readModelingEditResult(seg)
}

fun DittoScene.modelingEdgeSlide(meshId: Long, factor: Float, clamp: Boolean, even: Boolean): Int =
    native.modeling.dmEditEdgeSlide.invokeExact(
        scenePtr,
        meshId,
        factor,
        if (clamp) 1 else 0,
        if (even) 1 else 0,
    ) as Int

fun DittoScene.modelingVertexSlide(meshId: Long, args: ModelingVertexSlideArgs): Int = native.modeling.dmEditVertexSlide.invokeExact(
    scenePtr,
    meshId,
    args.factor,
    args.gx,
    args.gy,
    args.gz,
    if (args.clamp) 1 else 0,
) as Int

fun DittoScene.modelingKnifeCut(meshId: Long, pointsXyz: FloatArray, viewDir3: FloatArray): EditResult {
    val count = pointsXyz.size / FLOATS_PER_POINT
    if (count < 2 || viewDir3.size < FLOATS_PER_POINT) return EditResult(0, 0, 0, 0)
    return Arena.ofConfined().use { arena ->
        val seg = arena.allocate(ValueLayout.JAVA_FLOAT, (count * FLOATS_PER_POINT).toLong())
        MemorySegment.copy(pointsXyz, 0, seg, ValueLayout.JAVA_FLOAT, 0L, count * FLOATS_PER_POINT)
        val res = native.modeling.dmEditKnifeCutPolyline.invokeExact(
            arena as SegmentAllocator,
            scenePtr,
            meshId,
            seg,
            count,
            viewDir3[0],
            viewDir3[1],
            viewDir3[2],
        ) as MemorySegment
        readModelingEditResult(res)
    }
}

fun DittoScene.modelingBisectPlane(meshId: Long, args: ModelingBisectArgs): EditResult = Arena.ofConfined().use { arena ->
    val res = native.modeling.dmEditBisectPlane.invokeExact(
        arena as SegmentAllocator,
        scenePtr,
        meshId,
        args.ox,
        args.oy,
        args.oz,
        args.nx,
        args.ny,
        args.nz,
        if (args.clearInner) 1 else 0,
        if (args.clearOuter) 1 else 0,
        if (args.fillCap) 1 else 0,
    ) as MemorySegment
    readModelingEditResult(res)
}

fun DittoScene.modelingBridgeSelectedLoops(meshId: Long, segments: Int): EditResult = Arena.ofConfined().use { arena ->
    val res = native.modeling.dmEditBridgeSelectedLoops.invokeExact(
        arena as SegmentAllocator,
        scenePtr,
        meshId,
        segments,
    ) as MemorySegment
    readModelingEditResult(res)
}

fun DittoScene.modelingGridFill(meshId: Long, span: Int, offset: Int): EditResult = Arena.ofConfined().use { arena ->
    val res = native.modeling.dmEditGridFill.invokeExact(
        arena as SegmentAllocator,
        scenePtr,
        meshId,
        span,
        offset,
    ) as MemorySegment
    readModelingEditResult(res)
}

fun DittoScene.modelingSnapQuery(args: ModelingSnapArgs): ModelingSnapHit? = Arena.ofConfined().use { arena ->
    val out = arena.allocate(ValueLayout.JAVA_FLOAT, SNAP_QUERY_FLOATS)
    val kind = native.modeling.dmSnapQuery.invokeExact(
        scenePtr,
        args.ignoreMeshId,
        args.px,
        args.py,
        args.pz,
        args.snapMask,
        args.maxDist,
        out,
    ) as Int
    if (kind > 0) ModelingSnapHit(kind, out.toArray(ValueLayout.JAVA_FLOAT)) else null
}

private fun readModelingEditResult(seg: MemorySegment): EditResult = EditResult(
    vertCount = seg.get(ValueLayout.JAVA_INT, 0L),
    edgeCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES),
    faceCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * 2L),
    triCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * EDIT_RES_TRI_IDX),
)
