package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu

internal actual suspend fun Ditto3dDocument.beautifyFill(meshId: Long, maxAngleRad: Float, maxPasses: Int) {
    actor.sceneMenu("beautifyFill", meshId, maxAngleRad, maxPasses)
}

internal actual suspend fun Ditto3dDocument.gridFill(meshId: Long, span: Int, offset: Int) {
    actor.sceneMenu("gridFill", meshId, span, offset)
}

internal actual suspend fun Ditto3dDocument.makeFace(meshId: Long) {
    actor.sceneMenu("makeFace", meshId)
}

internal actual suspend fun Ditto3dDocument.pokeSelectedFaces(meshId: Long, offset: Float) {
    actor.sceneMenu("pokeSelectedFaces", meshId, offset)
}

internal actual suspend fun Ditto3dDocument.triangulateFaces(meshId: Long, method: Int) {
    actor.sceneMenu("triangulateFaces", meshId, method)
}

internal actual suspend fun Ditto3dDocument.trisToQuads(meshId: Long, maxAngleRad: Float) {
    actor.sceneMenu("trisToQuads", meshId, maxAngleRad)
}

internal actual suspend fun Ditto3dDocument.wireframeFaces(meshId: Long, thickness: Float, depth: Float) {
    actor.sceneMenu("wireframeFaces", meshId, thickness, depth)
}
