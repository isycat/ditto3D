package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

private const val DEFAULT_DRILL_SEGMENTS = 24

data class PlaneSpec(val ox: Float, val oy: Float, val oz: Float, val nx: Float, val ny: Float, val nz: Float)

data class LineDrillSpec(
    val ox: Float,
    val oy: Float,
    val oz: Float,
    val dx: Float,
    val dy: Float,
    val dz: Float,
    val radius: Float,
    val segments: Int = DEFAULT_DRILL_SEGMENTS,
)

/** Splits [meshA] by [meshB] into `(outerMeshId, innerMeshId)`, or `null` if unsuccessful. */
fun DittoSceneEdit.booleanSplit(meshA: Long, meshB: Long): Pair<Long, Long>? = Arena.ofConfined().use { arena ->
    val outOuter = arena.allocate(ValueLayout.JAVA_LONG)
    val outInner = arena.allocate(ValueLayout.JAVA_LONG)
    val ok = scene.native.selectBool.dmBooleanSplit.invokeExact(
        scene.scenePtr,
        meshA,
        meshB,
        outOuter,
        outInner,
    ) as Int
    if (ok == 0) {
        null
    } else {
        outOuter.get(ValueLayout.JAVA_LONG, 0L) to outInner.get(ValueLayout.JAVA_LONG, 0L)
    }
}

/** Cuts [meshId] along [plane], keeping either the positive (`keepPositive=true`) or negative half-space. */
fun DittoSceneEdit.planarCut(meshId: Long, plane: PlaneSpec, keepPositive: Boolean = true, capHoles: Boolean = true): EditResult =
    Arena.ofConfined().use { arena ->
        readEditResult(
            scene.native.selectBool.dmPlanarCut.invokeExact(
                arena as SegmentAllocator,
                scene.scenePtr,
                meshId,
                plane.ox,
                plane.oy,
                plane.oz,
                plane.nx,
                plane.ny,
                plane.nz,
                if (keepPositive) 1 else 0,
                if (capHoles) 1 else 0,
            ) as MemorySegment,
        )
    }

/** Splits [meshId] along [plane] into two capped child meshes `(positiveMeshId, negativeMeshId)`. */
fun DittoSceneEdit.planarSplit(meshId: Long, plane: PlaneSpec, capHoles: Boolean = true): Pair<Long, Long>? =
    Arena.ofConfined().use { arena ->
        val outPos = arena.allocate(ValueLayout.JAVA_LONG)
        val outNeg = arena.allocate(ValueLayout.JAVA_LONG)
        val ok = scene.native.selectBool.dmPlanarSplit.invokeExact(
            scene.scenePtr,
            meshId,
            plane.ox,
            plane.oy,
            plane.oz,
            plane.nx,
            plane.ny,
            plane.nz,
            if (capHoles) 1 else 0,
            outPos,
            outNeg,
        ) as Int
        if (ok == 0) {
            null
        } else {
            outPos.get(ValueLayout.JAVA_LONG, 0L) to outNeg.get(ValueLayout.JAVA_LONG, 0L)
        }
    }

/** Drills a cylindrical hole through [meshId] along an infinite construction line/ray. */
fun DittoSceneEdit.lineDrillHole(meshId: Long, spec: LineDrillSpec): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.selectBool.dmLineDrillHole.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
            spec.ox,
            spec.oy,
            spec.oz,
            spec.dx,
            spec.dy,
            spec.dz,
            spec.radius,
            spec.segments,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.selectSideOfActive(
    meshId: Long,
    domain: SelectionDomain,
    activeIdx: Int,
    axis: Int,
    positiveSide: Boolean = true,
    threshold: Float = 0f,
): Int = scene.native.selectBool.dmSelectSideOfActive.invokeExact(
    scene.scenePtr,
    meshId,
    domain.code,
    activeIdx,
    axis,
    if (positiveSide) 1 else 0,
    threshold,
) as Int
