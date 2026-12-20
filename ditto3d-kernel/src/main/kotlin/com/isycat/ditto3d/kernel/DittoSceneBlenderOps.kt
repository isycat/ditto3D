package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator

private const val DEFAULT_PLANAR_FACTOR = 0.7f
private const val DEFAULT_PLANAR_ITERS = 3
private const val DEFAULT_MERGE_DIST = 0.001f
private const val DEFAULT_DISSOLVE_ANGLE = 0.087f
private const val DEFAULT_FILL_HOLES_SIDES = 16
private const val DEFAULT_SYMMETRY_THRESH = 0.05f

fun DittoSceneEdit.deleteLoose(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(scene.native.menus.dmCleanDeleteLoose.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId) as MemorySegment)
}

fun DittoSceneEdit.makePlanarFaces(meshId: Long, factor: Float = DEFAULT_PLANAR_FACTOR, iterations: Int = DEFAULT_PLANAR_ITERS): Int =
    scene.native.menus.dmCleanMakePlanarFaces.invokeExact(scene.scenePtr, meshId, factor, iterations) as Int

fun DittoSceneEdit.mergeByDistance(meshId: Long, threshold: Float = DEFAULT_MERGE_DIST): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditMergeByDistance.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId, threshold) as MemorySegment,
    )
}

fun DittoSceneEdit.mergeAtCenter(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(scene.native.menus.dmMeshMergeAtCenter.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId) as MemorySegment)
}

fun DittoSceneEdit.limitedDissolve(meshId: Long, maxAngleRad: Float = DEFAULT_DISSOLVE_ANGLE): EditResult =
    Arena.ofConfined().use { arena ->
        readEditResult(
            scene.native.menus.dmEditLimitedDissolve.invokeExact(
                arena as SegmentAllocator,
                scene.scenePtr,
                meshId,
                maxAngleRad,
            ) as MemorySegment,
        )
    }

fun DittoSceneEdit.fillHoles(meshId: Long, maxSides: Int = DEFAULT_FILL_HOLES_SIDES): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditFillHoles.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId, maxSides) as MemorySegment,
    )
}

fun DittoSceneEdit.splitSelection(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(scene.native.menus.dmMeshSplitSelection.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId) as MemorySegment)
}

fun DittoSceneEdit.symmetrize(
    meshId: Long,
    axisMask: Int = 1,
    radialAxis: Int = 1,
    radialCount: Int = 1,
    originX: Float = 0f,
    originY: Float = 0f,
    originZ: Float = 0f,
    weldThreshold: Float = DEFAULT_MERGE_DIST,
): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditSymmetrizeEx.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
            axisMask,
            radialAxis,
            radialCount,
            originX,
            originY,
            originZ,
            weldThreshold,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.snapToSymmetry(
    meshId: Long,
    axisMask: Int = 1,
    radialAxis: Int = 1,
    radialCount: Int = 1,
    originX: Float = 0f,
    originY: Float = 0f,
    originZ: Float = 0f,
    threshold: Float = DEFAULT_SYMMETRY_THRESH,
    factor: Float = 1.0f,
    positiveToNegative: Boolean = true,
): Int = scene.native.menus.dmMeshSnapToSymmetryEx.invokeExact(
    scene.scenePtr,
    meshId,
    axisMask,
    radialAxis,
    radialCount,
    originX,
    originY,
    originZ,
    threshold,
    factor,
    if (positiveToNegative) 1 else 0,
) as Int

fun DittoSceneEdit.convexHull(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(scene.native.menus.dmEditConvexHull.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId) as MemorySegment)
}
