package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

private const val PIVOT_FLOATS = 3L
private const val LASSO_FLOATS_PER_PT = 2
private const val SCULPT_EDIT_TRI_IDX = 3L
private const val MIN_LASSO_PTS = 3

data class SculptLineTrimArgs(
    val ox: Float,
    val oy: Float,
    val oz: Float,
    val nx: Float,
    val ny: Float,
    val nz: Float,
    val fillCap: Boolean,
)

data class SculptLassoTrimArgs(
    val polyUv: FloatArray,
    val ux: Float,
    val uy: Float,
    val uz: Float,
    val vx: Float,
    val vy: Float,
    val vz: Float,
    val invert: Boolean,
)

data class SculptTransformArgs(
    val px: Float,
    val py: Float,
    val pz: Float,
    val tx: Float,
    val ty: Float,
    val tz: Float,
    val ax: Float,
    val ay: Float,
    val az: Float,
    val angleRad: Float,
    val sx: Float,
    val sy: Float,
    val sz: Float,
)

fun DittoScene.sculptLineTrim(meshId: Long, a: SculptLineTrimArgs): EditResult = Arena.ofConfined().use { arena ->
    val res = native.sculptToolkit.dmSculptLineTrim.invokeExact(
        arena as SegmentAllocator,
        scenePtr,
        meshId,
        a.ox,
        a.oy,
        a.oz,
        a.nx,
        a.ny,
        a.nz,
        if (a.fillCap) 1 else 0,
    ) as MemorySegment
    readSculptEditResult(res)
}

fun DittoScene.sculptBoxTrim(meshId: Long, min3: FloatArray, max3: FloatArray): EditResult = Arena.ofConfined().use { arena ->
    val res = native.sculptToolkit.dmSculptBoxTrim.invokeExact(
        arena as SegmentAllocator,
        scenePtr,
        meshId,
        min3[0],
        min3[1],
        min3[2],
        max3[0],
        max3[1],
        max3[2],
    ) as MemorySegment
    readSculptEditResult(res)
}

fun DittoScene.sculptLassoTrim(meshId: Long, a: SculptLassoTrimArgs): EditResult {
    val count = a.polyUv.size / LASSO_FLOATS_PER_PT
    if (count < MIN_LASSO_PTS) return EditResult(0, 0, 0, 0)
    return Arena.ofConfined().use { arena ->
        val seg = arena.allocate(ValueLayout.JAVA_FLOAT, (count * LASSO_FLOATS_PER_PT).toLong())
        MemorySegment.copy(a.polyUv, 0, seg, ValueLayout.JAVA_FLOAT, 0L, count * LASSO_FLOATS_PER_PT)
        val res = native.sculptToolkit.dmSculptLassoTrim.invokeExact(
            arena as SegmentAllocator,
            scenePtr,
            meshId,
            seg,
            count,
            a.ux,
            a.uy,
            a.uz,
            a.vx,
            a.vy,
            a.vz,
            if (a.invert) 1 else 0,
        ) as MemorySegment
        readSculptEditResult(res)
    }
}

fun DittoScene.sculptLineProject(meshId: Long, orig3: FloatArray, norm3: FloatArray): Int =
    native.sculptToolkit.dmSculptLineProject.invokeExact(
        scenePtr,
        meshId,
        orig3[0],
        orig3[1],
        orig3[2],
        norm3[0],
        norm3[1],
        norm3[2],
    ) as Int

fun DittoScene.sculptMaskExtract(meshId: Long, threshold: Float, thickness: Float): Long =
    native.sculptToolkit.dmSculptMaskExtract.invokeExact(scenePtr, meshId, threshold, thickness) as Long

fun DittoScene.sculptMaskSlice(meshId: Long, threshold: Float): EditResult = Arena.ofConfined().use { arena ->
    val res = native.sculptToolkit.dmSculptMaskSlice.invokeExact(
        arena as SegmentAllocator,
        scenePtr,
        meshId,
        threshold,
    ) as MemorySegment
    readSculptEditResult(res)
}

fun DittoScene.sculptComputePivot(meshId: Long, mode: Int, activeVert: Int, surf3: FloatArray): FloatArray? =
    Arena.ofConfined().use { arena ->
        val out = arena.allocate(ValueLayout.JAVA_FLOAT, PIVOT_FLOATS)
        val ok = native.sculptToolkit.dmSculptComputePivot.invokeExact(
            scenePtr,
            meshId,
            mode,
            activeVert,
            surf3[0],
            surf3[1],
            surf3[2],
            out,
        ) as Int
        if (ok != 0) out.toArray(ValueLayout.JAVA_FLOAT) else null
    }

fun DittoScene.sculptTransform(meshId: Long, a: SculptTransformArgs): Int = native.sculptToolkit.dmSculptTransform.invokeExact(
    scenePtr,
    meshId,
    a.px,
    a.py,
    a.pz,
    a.tx,
    a.ty,
    a.tz,
    a.ax,
    a.ay,
    a.az,
    a.angleRad,
    a.sx,
    a.sy,
    a.sz,
) as Int

private fun readSculptEditResult(seg: MemorySegment): EditResult = EditResult(
    vertCount = seg.get(ValueLayout.JAVA_INT, 0L),
    edgeCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES),
    faceCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * 2L),
    triCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * SCULPT_EDIT_TRI_IDX),
)
