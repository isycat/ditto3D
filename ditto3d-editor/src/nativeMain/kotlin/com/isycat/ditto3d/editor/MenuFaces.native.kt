@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.cinterop.dm_edit_grid_fill
import com.isycat.ditto3d.kernel.cinterop.dm_edit_make_face
import com.isycat.ditto3d.kernel.cinterop.dm_edit_poke_selected_faces
import com.isycat.ditto3d.kernel.cinterop.dm_edit_triangulate_faces
import com.isycat.ditto3d.kernel.cinterop.dm_edit_tris_to_quads
import com.isycat.ditto3d.kernel.cinterop.dm_edit_wireframe_faces
import com.isycat.ditto3d.kernel.cinterop.dm_face_beautify_fill

internal actual suspend fun Ditto3dDocument.beautifyFill(meshId: Long, maxAngleRad: Float, maxPasses: Int) {
    actor.runOnKernel { dm_face_beautify_fill(it, meshId.toULong(), maxAngleRad, maxPasses.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.gridFill(meshId: Long, span: Int, offset: Int) {
    actor.runOnKernel { dm_edit_grid_fill(it, meshId.toULong(), span.toUInt(), offset) }
}

internal actual suspend fun Ditto3dDocument.makeFace(meshId: Long) {
    actor.runOnKernel { dm_edit_make_face(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.pokeSelectedFaces(meshId: Long, offset: Float) {
    actor.runOnKernel { dm_edit_poke_selected_faces(it, meshId.toULong(), offset) }
}

internal actual suspend fun Ditto3dDocument.triangulateFaces(meshId: Long, method: Int) {
    actor.runOnKernel { dm_edit_triangulate_faces(it, meshId.toULong(), method.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.trisToQuads(meshId: Long, maxAngleRad: Float) {
    actor.runOnKernel { dm_edit_tris_to_quads(it, meshId.toULong(), maxAngleRad) }
}

internal actual suspend fun Ditto3dDocument.wireframeFaces(meshId: Long, thickness: Float, depth: Float) {
    actor.runOnKernel { dm_edit_wireframe_faces(it, meshId.toULong(), thickness, depth) }
}
