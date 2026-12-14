package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu

internal actual suspend fun Ditto3dDocument.bevelEdgesProfile(meshId: Long, width: Float, segments: Int, profile: Float) {
    actor.sceneMenu("bevelEdgesProfile", meshId, width, segments, profile)
}

internal actual suspend fun Ditto3dDocument.bevelSelectedEdges(meshId: Long, width: Float) {
    actor.sceneMenu("bevelSelectedEdges", meshId, width)
}

internal actual suspend fun Ditto3dDocument.bevelSelectedVertices(meshId: Long, width: Float) {
    actor.sceneMenu("bevelSelectedVertices", meshId, width)
}

internal actual suspend fun Ditto3dDocument.extrudeIndividual(meshId: Long, distance: Float) {
    actor.sceneMenu("extrudeIndividual", meshId, distance)
}

internal actual suspend fun Ditto3dDocument.extrudeManifold(meshId: Long, distance: Float) {
    actor.sceneMenu("extrudeManifold", meshId, distance)
}

internal actual suspend fun Ditto3dDocument.extrudeSelectedFaces(meshId: Long, ox: Float, oy: Float, oz: Float, distance: Float) {
    actor.sceneMenu("extrudeSelectedFaces", meshId, ox, oy, oz, distance)
}

internal actual suspend fun Ditto3dDocument.insetSelectedFaces(meshId: Long, thickness: Float, depth: Float) {
    actor.sceneMenu("insetSelectedFaces", meshId, thickness, depth)
}
