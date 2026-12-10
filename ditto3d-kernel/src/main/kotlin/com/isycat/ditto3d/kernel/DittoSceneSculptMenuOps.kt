package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator

private const val DEFAULT_SHARPEN_CONTRAST = 1.5f
private const val DEFAULT_FILTER_STRENGTH = 0.35f
private const val DEFAULT_FILTER_ITERS = 3
private const val DEFAULT_MASK_THRESHOLD = 0.5f

fun DittoSceneSculpt.maskSharpen(meshId: Long, contrast: Float = DEFAULT_SHARPEN_CONTRAST): Int =
    scene.native.menus.dmSculptMaskSharpen.invokeExact(scene.scenePtr, meshId, contrast) as Int

fun DittoSceneSculpt.maskByNormal(meshId: Long, nx: Float = 0f, ny: Float = 1f, nz: Float = 0f, power: Float = 2f): Int =
    scene.native.menus.dmSculptMaskByNormal.invokeExact(scene.scenePtr, meshId, nx, ny, nz, power) as Int

fun DittoSceneSculpt.maskSlice(meshId: Long, threshold: Float = DEFAULT_MASK_THRESHOLD): EditResult = Arena.ofConfined().use { arena ->
    scene.edit.readEditResult(
        scene.native.menus.dmSculptMaskSlice.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId, threshold) as MemorySegment,
    )
}

fun DittoSceneSculpt.meshFilter(
    meshId: Long,
    filterKind: Int,
    strength: Float = DEFAULT_FILTER_STRENGTH,
    iterations: Int = DEFAULT_FILTER_ITERS,
): Int = scene.native.menus.dmSculptMeshFilter.invokeExact(scene.scenePtr, meshId, filterKind, strength, iterations) as Int

fun DittoSceneSculpt.faceSetInitLoose(meshId: Long): Int =
    scene.native.menus.dmSculptFaceSetInitLoose.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneSculpt.faceSetFromMasked(meshId: Long, newId: Int = 1): Int =
    scene.native.menus.dmSculptFaceSetFromMasked.invokeExact(scene.scenePtr, meshId, DEFAULT_MASK_THRESHOLD, newId) as Int

fun DittoSceneSculpt.revealAll(meshId: Long): Boolean =
    (scene.native.menus.dmSculptVisibilityRevealAll.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSculpt.multiresAddLevel(meshId: Long): Int = scene.native.menus.dmMultiresAddLevel.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneSculpt.multiresSwitchLevel(meshId: Long, targetLevel: Int): Boolean =
    (scene.native.menus.dmMultiresSwitchLevel.invokeExact(scene.scenePtr, meshId, targetLevel) as Int) != 0
