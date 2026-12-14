package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.followActiveQuads
import com.isycat.ditto3d.kernel.lightmapPack
import com.isycat.ditto3d.kernel.mirrorSelected
import com.isycat.ditto3d.kernel.randomizeIslands
import com.isycat.ditto3d.kernel.seamsFromIslands

internal actual suspend fun Ditto3dDocument.followActiveQuads(meshId: Long, activeFace: Int) {
    actor.runOnKernel { it.uv.followActiveQuads(meshId, activeFace) }
}

internal actual suspend fun Ditto3dDocument.lightmapPack(meshId: Long, margin: Float) {
    actor.runOnKernel { it.uv.lightmapPack(meshId, margin) }
}

internal actual suspend fun Ditto3dDocument.mirrorSelected(meshId: Long, axis: Int) {
    actor.runOnKernel { it.uv.mirrorSelected(meshId, axis) }
}

internal actual suspend fun Ditto3dDocument.randomizeIslands(meshId: Long, seed: Int) {
    actor.runOnKernel { it.uv.randomizeIslands(meshId, seed) }
}

internal actual suspend fun Ditto3dDocument.seamsFromIslands(meshId: Long) {
    actor.runOnKernel { it.uv.seamsFromIslands(meshId) }
}
