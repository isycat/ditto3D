package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.beautifyFill(meshId: Long, maxAngleRad: Float = 0.70f, maxPasses: Int = 4)

internal expect suspend fun Ditto3dDocument.gridFill(meshId: Long, span: Int = 2, offset: Int = 0)

internal expect suspend fun Ditto3dDocument.makeFace(meshId: Long)

internal expect suspend fun Ditto3dDocument.pokeSelectedFaces(meshId: Long, offset: Float = 0f)

internal expect suspend fun Ditto3dDocument.triangulateFaces(meshId: Long, method: Int = 0)

internal expect suspend fun Ditto3dDocument.trisToQuads(meshId: Long, maxAngleRad: Float = 0.70f)

internal expect suspend fun Ditto3dDocument.wireframeFaces(meshId: Long, thickness: Float = 0.03f, depth: Float = 0f)
