package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu

private const val ISLAND_SHIFT = 0.1f
private const val ISLAND_ROTATION = 0.5f
private const val MIN_ISLAND_SCALE = 0.9f
private const val MAX_ISLAND_SCALE = 1.1f

internal actual suspend fun Ditto3dDocument.followActiveQuads(meshId: Long, activeFace: Int) {
    actor.sceneMenu("followActiveQuads", meshId, activeFace)
}

internal actual suspend fun Ditto3dDocument.lightmapPack(meshId: Long, margin: Float) {
    actor.sceneMenu("lightmapPack", meshId, margin)
}

internal actual suspend fun Ditto3dDocument.mirrorSelected(meshId: Long, axis: Int) {
    actor.sceneMenu("mirrorSelected", meshId, axis)
}

internal actual suspend fun Ditto3dDocument.randomizeIslands(meshId: Long, seed: Int) {
    actor.sceneMenu("randomizeIslands", meshId, ISLAND_SHIFT, ISLAND_SHIFT, ISLAND_ROTATION, MIN_ISLAND_SCALE, MAX_ISLAND_SCALE, seed)
}

internal actual suspend fun Ditto3dDocument.seamsFromIslands(meshId: Long) {
    actor.sceneMenu("seamsFromIslands", meshId)
}
