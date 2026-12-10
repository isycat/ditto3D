package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator

private const val DEFAULT_WEIGHT_POWER = 1.0f
private const val DEFAULT_SMOOTH_FACTOR = 0.5f
private const val DEFAULT_SMOOTH_ITERS = 2

fun DittoSceneEdit.recalculateNormalsOutside(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditRecalcNormalsOutside.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.recalculateNormalsInside(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmNormalsRecalcInside.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.flipNormals(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditFlipNormals.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.recomputeNormalsFull(meshId: Long): Boolean =
    (scene.native.menus.dmNormalsRecomputeFull.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneEdit.weightedNormals(meshId: Long, mode: Int = 2, weightPower: Float = DEFAULT_WEIGHT_POWER): Int =
    scene.native.menus.dmNormalsWeighted.invokeExact(scene.scenePtr, meshId, mode, weightPower) as Int

fun DittoSceneEdit.smoothNormals(meshId: Long, factor: Float = DEFAULT_SMOOTH_FACTOR, iterations: Int = DEFAULT_SMOOTH_ITERS): Int =
    scene.native.menus.dmNormalsSmooth.invokeExact(scene.scenePtr, meshId, factor, iterations) as Int

fun DittoSceneEdit.spherizeNormals(meshId: Long, cx: Float, cy: Float, cz: Float, factor: Float = 1.0f): Int =
    scene.native.menus.dmNormalsSpherize.invokeExact(scene.scenePtr, meshId, cx, cy, cz, factor) as Int

fun DittoSceneEdit.shadeFaces(meshId: Long, smooth: Boolean): Int =
    scene.native.menus.dmShadeFaces.invokeExact(scene.scenePtr, meshId, if (smooth) 1 else 0) as Int

fun DittoSceneEdit.shadeAutoSmooth(meshId: Long, angleRad: Float): Int =
    scene.native.menus.dmShadeAutoSmooth.invokeExact(scene.scenePtr, meshId, angleRad) as Int

fun DittoSceneEdit.markSharpByAngle(meshId: Long, angleRad: Float): Int =
    scene.native.menus.dmEditMarkSharpByAngle.invokeExact(scene.scenePtr, meshId, angleRad) as Int
