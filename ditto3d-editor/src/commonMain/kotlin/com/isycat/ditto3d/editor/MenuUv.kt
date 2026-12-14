package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.followActiveQuads(meshId: Long, activeFace: Int = 0)

internal expect suspend fun Ditto3dDocument.lightmapPack(meshId: Long, margin: Float = 0.02f)

internal expect suspend fun Ditto3dDocument.mirrorSelected(meshId: Long, axis: Int)

internal expect suspend fun Ditto3dDocument.randomizeIslands(meshId: Long, seed: Int = 42)

internal expect suspend fun Ditto3dDocument.seamsFromIslands(meshId: Long)
