package com.isycat.ditto3d.kernel

fun DittoSceneSculpt.multiresLevelCount(meshId: Long): Int =
    scene.native.menus.dmMultiresLevelCount.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneSculpt.multiresActiveLevel(meshId: Long): Int =
    scene.native.menus.dmMultiresActiveLevel.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneSculpt.multiresConformBase(meshId: Long): Boolean =
    (scene.native.menus.dmMultiresConformBase.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSculpt.multiresApplyBase(meshId: Long): Boolean =
    (scene.native.menus.dmMultiresApplyBase.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSculpt.multiresRebuildSubdivisions(meshId: Long, maxLevels: Int = 6): Int =
    scene.native.menus.dmMultiresRebuildSubdivisions.invokeExact(scene.scenePtr, meshId, maxLevels) as Int
