package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator

private const val DEFAULT_SHRINK_DIST = 0.08f
private const val DEFAULT_LAPLACIAN_LAMBDA = 0.35f
private const val DEFAULT_LAPLACIAN_ITERS = 3

fun DittoSceneEdit.setOrigin(meshId: Long, mode: Int): Boolean =
    (scene.native.menus.dmMeshSetOrigin.invokeExact(scene.scenePtr, meshId, mode) as Int) != 0

fun DittoSceneEdit.applyTransform(meshId: Long): Boolean =
    (scene.native.menus.dmMeshApplyTransform.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneEdit.edgeSplitSelected(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditEdgeSplitSelected.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId) as MemorySegment,
    )
}

fun DittoSceneEdit.unsubdivide(meshId: Long, iterations: Int = 2): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEdgeUnsubdivide.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId, iterations) as MemorySegment,
    )
}

fun DittoSceneEdit.shrinkFatten(meshId: Long, distance: Float = DEFAULT_SHRINK_DIST): Int =
    scene.native.menus.dmEditShrinkFatten.invokeExact(scene.scenePtr, meshId, distance) as Int

fun DittoSceneEdit.laplacianSmooth(meshId: Long, lambda: Float = DEFAULT_LAPLACIAN_LAMBDA, iterations: Int = DEFAULT_LAPLACIAN_ITERS): Int =
    scene.native.menus.dmEditLaplacianSmooth.invokeExact(scene.scenePtr, meshId, lambda, iterations, 1) as Int

fun DittoSceneEdit.selectBoundaryEdges(meshId: Long): Int =
    scene.native.menus.dmEditSelectBoundaryEdges.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneEdit.selectByTrait(meshId: Long, kind: Int, param: Float = 0f): Int =
    scene.native.menus.dmSelectByTrait.invokeExact(scene.scenePtr, meshId, kind, param) as Int

fun DittoSceneEdit.selectCheckerDeselect(meshId: Long, domain: SelectionDomain, keepNth: Int = 1, skip: Int = 1): Int =
    scene.native.menus.dmSelectCheckerDeselect.invokeExact(scene.scenePtr, meshId, domain.code, keepNth, skip, 0) as Int

fun DittoSceneEdit.selectMirror(meshId: Long, domain: SelectionDomain, axis: Int = 0, extend: Boolean = true): Int =
    scene.native.menus.dmSelectMirror.invokeExact(scene.scenePtr, meshId, domain.code, axis, if (extend) 1 else 0) as Int
