package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val FLOATS_PER_BEZIER_PT = 5
private const val FLOATS_PER_NURBS_PT = 4
private const val FLOATS_PER_METABALL_PRIM = 10

data class BezierCurveArgs(
    val pointsXyzrt: FloatArray,
    val cyclic: Boolean,
    val samplesPerSeg: Int,
    val baseRadius: Float,
    val sides: Int,
    val profileKind: Int,
    val fillCaps: Boolean,
)

data class NurbsSurfaceArgs(
    val nu: Int,
    val nv: Int,
    val degreeU: Int,
    val degreeV: Int,
    val gridXyzw: FloatArray,
    val resU: Int,
    val resV: Int,
)

data class MetaballFieldArgs(val prims10: FloatArray, val threshold: Float, val voxelSize: Float)

fun DittoScene.evaluateBezierCurve(targetMeshId: Long, a: BezierCurveArgs): Long {
    val count = a.pointsXyzrt.size / FLOATS_PER_BEZIER_PT
    if (count < 2) return 0L
    return Arena.ofConfined().use { arena ->
        val seg = arena.allocate(ValueLayout.JAVA_FLOAT, (count * FLOATS_PER_BEZIER_PT).toLong())
        MemorySegment.copy(a.pointsXyzrt, 0, seg, ValueLayout.JAVA_FLOAT, 0L, count * FLOATS_PER_BEZIER_PT)
        native.curves.dmCurveBezierMesh.invokeExact(
            scenePtr,
            targetMeshId,
            seg,
            count,
            if (a.cyclic) 1 else 0,
            a.samplesPerSeg,
            a.baseRadius,
            a.sides,
            a.profileKind,
            if (a.fillCaps) 1 else 0,
        ) as Long
    }
}

fun DittoScene.evaluateNurbsSurface(targetMeshId: Long, a: NurbsSurfaceArgs): Long {
    val total = a.nu * a.nv
    if (a.nu < 2 || a.nv < 2 || a.gridXyzw.size < total * FLOATS_PER_NURBS_PT) return 0L
    return Arena.ofConfined().use { arena ->
        val seg = arena.allocate(ValueLayout.JAVA_FLOAT, (total * FLOATS_PER_NURBS_PT).toLong())
        MemorySegment.copy(a.gridXyzw, 0, seg, ValueLayout.JAVA_FLOAT, 0L, total * FLOATS_PER_NURBS_PT)
        native.curves.dmNurbsSurfaceMesh.invokeExact(
            scenePtr,
            targetMeshId,
            a.nu,
            a.nv,
            a.degreeU,
            a.degreeV,
            seg,
            a.resU,
            a.resV,
        ) as Long
    }
}

fun DittoScene.evaluateMetaballField(targetMeshId: Long, a: MetaballFieldArgs): Long {
    val count = a.prims10.size / FLOATS_PER_METABALL_PRIM
    if (count <= 0) return 0L
    return Arena.ofConfined().use { arena ->
        val seg = arena.allocate(ValueLayout.JAVA_FLOAT, (count * FLOATS_PER_METABALL_PRIM).toLong())
        MemorySegment.copy(a.prims10, 0, seg, ValueLayout.JAVA_FLOAT, 0L, count * FLOATS_PER_METABALL_PRIM)
        native.curves.dmMetaballFieldMesh.invokeExact(
            scenePtr,
            targetMeshId,
            seg,
            count,
            a.threshold,
            a.voxelSize,
        ) as Long
    }
}
