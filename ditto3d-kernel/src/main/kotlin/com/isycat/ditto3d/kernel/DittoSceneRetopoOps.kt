package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

private const val SNAP_OUT_FLOATS = 6L
private const val QUAD_CORNER_FLOATS = 12
private const val TRI_COUNT_IDX = 3L

fun DittoScene.createEmptyMesh(): Long = native.retopo.dmSceneCreateEmptyMesh.invokeExact(scenePtr) as Long

fun DittoScene.retopoSnapPoint(targetId: Long, x: Float, y: Float, z: Float, offset: Float): FloatArray? = Arena.ofConfined().use { arena ->
    val out = arena.allocate(ValueLayout.JAVA_FLOAT, SNAP_OUT_FLOATS)
    val ok = native.retopo.dmRetopoSnapPoint.invokeExact(scenePtr, targetId, x, y, z, offset, out) as Int
    if (ok != 0) out.toArray(ValueLayout.JAVA_FLOAT) else null
}

fun DittoScene.retopoAddQuad(meshId: Long, targetId: Long, corners12: FloatArray, weldRadius: Float, offset: Float): EditResult {
    require(corners12.size >= QUAD_CORNER_FLOATS) { "corners12 requires 12 floats" }
    return Arena.ofConfined().use { arena ->
        val seg = arena.allocate(ValueLayout.JAVA_FLOAT, QUAD_CORNER_FLOATS.toLong())
        MemorySegment.copy(corners12, 0, seg, ValueLayout.JAVA_FLOAT, 0L, QUAD_CORNER_FLOATS)
        val res = native.retopo.dmRetopoAddQuad.invokeExact(
            arena as SegmentAllocator,
            scenePtr,
            meshId,
            targetId,
            seg,
            weldRadius,
            offset,
        ) as MemorySegment
        readRetopoEditResult(res)
    }
}

fun DittoScene.retopoExtrudeEdge(meshId: Long, targetId: Long, point3: FloatArray, weldRadius: Float, offset: Float): EditResult =
    Arena.ofConfined().use { arena ->
        val res = native.retopo.dmRetopoExtrudeEdge.invokeExact(
            arena as SegmentAllocator,
            scenePtr,
            meshId,
            targetId,
            point3[0],
            point3[1],
            point3[2],
            weldRadius,
            offset,
        ) as MemorySegment
        readRetopoEditResult(res)
    }

data class RetopoSnapRelaxArgs(
    val offset: Float,
    val relaxStrength: Float = 0f,
    val iterations: Int = 0,
    val selectedOnly: Boolean = false,
)

fun DittoScene.retopoSnapRelax(meshId: Long, targetId: Long, args: RetopoSnapRelaxArgs): Int = native.retopo.dmRetopoSnapRelax.invokeExact(
    scenePtr,
    meshId,
    targetId,
    args.offset,
    args.relaxStrength,
    args.iterations,
    if (args.selectedOnly) 1 else 0,
) as Int

private fun readRetopoEditResult(seg: MemorySegment): EditResult = EditResult(
    vertCount = seg.get(ValueLayout.JAVA_INT, 0L),
    edgeCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES),
    faceCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * 2L),
    triCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * TRI_COUNT_IDX),
)
