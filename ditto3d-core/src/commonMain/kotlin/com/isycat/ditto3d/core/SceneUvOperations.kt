package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import com.isycat.ditto3d.kernel.UvSelectionBox

interface SceneUvOperations : SceneUvEditing {
    suspend fun autoSeams(meshId: Long, angleDeg: Float)
    suspend fun markSelectedSeams(meshId: Long, seam: Boolean)
    suspend fun unwrapSlim(meshId: Long, iterations: Int, margin: Float)
    suspend fun unwrapPelt(meshId: Long, iterations: Int, margin: Float, stretcherTension: Float)
    suspend fun unwrapLscm(meshId: Long, margin: Float, relaxIters: Int)
    suspend fun projectBox(meshId: Long, scale: Float)
    suspend fun projectCylindrical(meshId: Long)
    suspend fun projectSpherical(meshId: Long)
    suspend fun resetUvs(meshId: Long)
}

interface SceneUvEditing {
    suspend fun orientSelected(meshId: Long)
    suspend fun averageIslandsScale(meshId: Long)
    suspend fun relaxUvs(meshId: Long, iterations: Int)
    suspend fun packUdim(meshId: Long, tileCount: Int, margin: Float)

    /** Selects the island at a point, as vertices, edges or faces. */
    suspend fun selectIslandAt(meshId: Long, domain: SelectionDomain, u: Float, v: Float, additive: Boolean)

    /** Selects the vertices, edges or faces that [box] covers. */
    suspend fun selectBox(meshId: Long, domain: SelectionDomain, box: UvSelectionBox, op: SelectionOp)

    suspend fun transformSelected(meshId: Long, step: UvTransformStep)
    suspend fun sculptDab(meshId: Long, spec: UvSculptDabSpec)
}

data class UvTransformStep(val du: Float, val dv: Float, val rotRad: Float, val scaleU: Float, val scaleV: Float, val recordUndo: Boolean)
