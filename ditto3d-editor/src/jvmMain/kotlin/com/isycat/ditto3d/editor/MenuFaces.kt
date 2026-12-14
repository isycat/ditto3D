package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.beautifyFill
import com.isycat.ditto3d.kernel.gridFill
import com.isycat.ditto3d.kernel.makeFace
import com.isycat.ditto3d.kernel.pokeSelectedFaces
import com.isycat.ditto3d.kernel.triangulateFaces
import com.isycat.ditto3d.kernel.trisToQuads
import com.isycat.ditto3d.kernel.wireframeFaces

internal actual suspend fun Ditto3dDocument.beautifyFill(meshId: Long, maxAngleRad: Float, maxPasses: Int) {
    actor.runOnKernel { it.edit.beautifyFill(meshId, maxAngleRad, maxPasses) }
}

internal actual suspend fun Ditto3dDocument.gridFill(meshId: Long, span: Int, offset: Int) {
    actor.runOnKernel { it.edit.gridFill(meshId, span, offset) }
}

internal actual suspend fun Ditto3dDocument.makeFace(meshId: Long) {
    actor.runOnKernel { it.edit.makeFace(meshId) }
}

internal actual suspend fun Ditto3dDocument.pokeSelectedFaces(meshId: Long, offset: Float) {
    actor.runOnKernel { it.edit.pokeSelectedFaces(meshId, offset) }
}

internal actual suspend fun Ditto3dDocument.triangulateFaces(meshId: Long, method: Int) {
    actor.runOnKernel { it.edit.triangulateFaces(meshId, method) }
}

internal actual suspend fun Ditto3dDocument.trisToQuads(meshId: Long, maxAngleRad: Float) {
    actor.runOnKernel { it.edit.trisToQuads(meshId, maxAngleRad) }
}

internal actual suspend fun Ditto3dDocument.wireframeFaces(meshId: Long, thickness: Float, depth: Float) {
    actor.runOnKernel { it.edit.wireframeFaces(meshId, thickness, depth) }
}
