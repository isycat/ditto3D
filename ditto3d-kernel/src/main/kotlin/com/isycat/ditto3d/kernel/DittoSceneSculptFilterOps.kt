package com.isycat.ditto3d.kernel

fun DittoSceneSculpt.setAutoMaskFlags(meshId: Long, flags: Int): Boolean =
    (scene.native.menus.dmSculptSetAutoMask.invokeExact(scene.scenePtr, meshId, flags) as Int) != 0

fun DittoSceneSculpt.autoMaskFlags(meshId: Long): Int = scene.native.menus.dmSculptGetAutoMask.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneSculpt.colorFilter(meshId: Long, filterKind: Int, rgba: FloatArray, strength: Float): Int {
    val r = rgba.getOrElse(0) { 0f }
    val g = rgba.getOrElse(1) { 0f }
    val b = rgba.getOrElse(2) { 0f }
    val a = rgba.getOrElse(3) { 1f }
    return scene.native.menus.dmSculptColorFilter.invokeExact(scene.scenePtr, meshId, filterKind, r, g, b, a, strength) as Int
}

fun DittoSceneSculpt.transferMeshData(sourceId: Long, targetId: Long, flags: Int, maxDistance: Float = 0f): Int =
    scene.native.menus.dmMeshTransferData.invokeExact(scene.scenePtr, sourceId, targetId, flags, maxDistance) as Int
