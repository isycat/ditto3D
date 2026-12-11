package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

data class ProportionalMoveSpec(
    val dx: Float,
    val dy: Float,
    val dz: Float,
    val radius: Float,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
    val connectedOnly: Boolean = false,
)

data class BisectPlaneSpec(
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

data class UvSculptDabSpec(
    val brushKind: Int,
    val cu: Float,
    val cv: Float,
    val du: Float,
    val dv: Float,
    val radius: Float = 0.14f,
    val strength: Float = 0.45f,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
    val lockBorders: Boolean = true,
)

fun DittoSceneEdit.loopCutMulti(meshId: Long, startEdge: Int = 0, cuts: Int = 1, offset: Float = 0f): EditResult =
    Arena.ofConfined().use { arena ->
        readEditResult(
            scene.native.round2.dmEditLoopCutMulti.invokeExact(
                arena as SegmentAllocator,
                scene.scenePtr,
                meshId,
                startEdge,
                cuts,
                offset,
            ) as MemorySegment,
        )
    }

fun DittoSceneEdit.edgeSlide(meshId: Long, factor: Float = 0.25f, clamp: Boolean = true, even: Boolean = false): Int =
    scene.native.round2.dmEditEdgeSlide.invokeExact(
        scene.scenePtr,
        meshId,
        factor,
        if (clamp) 1 else 0,
        if (even) 1 else 0,
    ) as Int

fun DittoSceneEdit.offsetEdgeLoopSlide(meshId: Long, factor: Float = 0.2f): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.round2.dmEditOffsetEdgeLoopSlide.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
            factor,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.ripSelectedVertices(meshId: Long, ox: Float = 0f, oy: Float = 0.1f, oz: Float = 0f, fill: Boolean = false): EditResult =
    Arena.ofConfined().use { arena ->
        readEditResult(
            scene.native.round2.dmEditRipSelectedVertices.invokeExact(
                arena as SegmentAllocator,
                scene.scenePtr,
                meshId,
                ox,
                oy,
                oz,
                if (fill) 1 else 0,
            ) as MemorySegment,
        )
    }

fun DittoSceneEdit.bisectPlane(meshId: Long, spec: BisectPlaneSpec): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.round2.dmEditBisectPlane.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
            spec.ox,
            spec.oy,
            spec.oz,
            spec.nx,
            spec.ny,
            spec.nz,
            if (spec.clearInner) 1 else 0,
            if (spec.clearOuter) 1 else 0,
            if (spec.fillCap) 1 else 0,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.proportionalTranslate(meshId: Long, spec: ProportionalMoveSpec): Int =
    scene.native.round2.dmEditProportionalTranslate.invokeExact(
        scene.scenePtr,
        meshId,
        spec.dx,
        spec.dy,
        spec.dz,
        spec.radius,
        spec.falloff.code,
        if (spec.connectedOnly) 1 else 0,
    ) as Int

fun DittoSceneEdit.bevelEdgesProfile(meshId: Long, width: Float = 0.08f, segments: Int = 3, profile: Float = 0.5f): EditResult =
    Arena.ofConfined().use { arena ->
        readEditResult(
            scene.native.round2.dmEditBevelEdgesProfile.invokeExact(
                arena as SegmentAllocator,
                scene.scenePtr,
                meshId,
                width,
                segments,
                profile,
            ) as MemorySegment,
        )
    }

fun DittoSceneEdit.selectEdgeRing(meshId: Long, startEdge: Int = 0): Int =
    scene.native.round2.dmEditSelectEdgeRing.invokeExact(scene.scenePtr, meshId, startEdge) as Int

fun DittoSceneEdit.selectCoplanarFaces(meshId: Long, seedFace: Int = 0, maxAngleRad: Float = DEFAULT_COPLANAR_RAD): Int =
    scene.native.round2.dmEditSelectCoplanarFaces.invokeExact(scene.scenePtr, meshId, seedFace, maxAngleRad) as Int

fun DittoSceneEdit.selectFacesBySides(meshId: Long, minSides: Int, maxSides: Int): Int =
    scene.native.round2.dmEditSelectFacesBySides.invokeExact(scene.scenePtr, meshId, minSides, maxSides) as Int

private const val DEFAULT_COPLANAR_RAD = 0.15f
