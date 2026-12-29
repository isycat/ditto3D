package com.isycat.ditto3d.kernel

private const val DEFAULT_MAX_WEIGHT_INFLUENCES = 4
private const val DEFAULT_WEIGHT_SMOOTH_FACTOR = 0.5f
private const val DEFAULT_WEIGHT_SMOOTH_ITERS = 2

fun DittoSceneRig.subdivideBone(boneId: Short, cuts: Int = 1): Int =
    scene.native.menus.dmSkeletonSubdivideBone.invokeExact(skelPtr, boneId, cuts) as Int

fun DittoSceneRig.symmetrizeX(): Int = scene.native.menus.dmSkeletonSymmetrizeX.invokeExact(skelPtr) as Int

fun DittoSceneRig.recalculateRoll(mode: Int = 0): Int =
    scene.native.menus.dmSkeletonRecalcRoll.invokeExact(skelPtr, mode, 0f, 1f, 0f) as Int

fun DittoSceneRig.computeEnvelopeWeights(meshId: Long): Boolean =
    (scene.native.menus.dmSkeletonComputeEnvelopeWeights.invokeExact(skelPtr, scene.scenePtr, meshId) as Int) != 0

fun DittoSceneEdit.weightNormalizeAll(meshId: Long): Int =
    scene.native.menus.dmWeightNormalizeAll.invokeExact(scene.scenePtr, meshId, -1) as Int

fun DittoSceneEdit.weightClearGroup(meshId: Long, group: Short, autoNormalize: Boolean = false): Int =
    scene.native.menus.dmWeightClearGroup.invokeExact(
        scene.scenePtr,
        meshId,
        group,
        if (autoNormalize) 1 else 0,
    ) as Int

fun DittoSceneEdit.weightSmooth(meshId: Long, group: Short = 0): Int = scene.native.menus.dmWeightSmooth.invokeExact(
    scene.scenePtr,
    meshId,
    group,
    DEFAULT_WEIGHT_SMOOTH_FACTOR,
    DEFAULT_WEIGHT_SMOOTH_ITERS,
    0f,
) as Int

fun DittoSceneEdit.weightLimitTotal(meshId: Long, maxInfluences: Int = DEFAULT_MAX_WEIGHT_INFLUENCES): Int =
    scene.native.menus.dmWeightLimitTotal.invokeExact(scene.scenePtr, meshId, maxInfluences) as Int
