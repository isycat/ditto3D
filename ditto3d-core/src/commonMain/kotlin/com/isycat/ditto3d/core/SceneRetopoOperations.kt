package com.isycat.ditto3d.core

/** Surface snap query hit returned by `SceneRetopoOperations.snapPoint`. */
data class RetopoSnapHit(val position: Vec3, val normal: Vec3)

/** Parameters for `SceneRetopoOperations.snapAndRelax`. */
data class RetopoRelaxParams(val offset: Float, val relaxStrength: Float = 0f, val iterations: Int = 0, val selectedOnly: Boolean = false)

/** Surface-snapped Quad Retopology and Relax operations (`D3D-33`). */
interface SceneRetopoOperations {
    suspend fun createEmptyMesh(): Long = 0L
    suspend fun snapPoint(targetId: Long, point: Vec3, offset: Float): RetopoSnapHit? = null
    suspend fun addQuad(meshId: Long, targetId: Long, corners: List<Vec3>, weldRadius: Float, offset: Float): Int = 0
    suspend fun extrudeEdge(meshId: Long, targetId: Long, point: Vec3, weldRadius: Float, offset: Float): Int = 0
    suspend fun snapAndRelax(meshId: Long, targetId: Long, params: RetopoRelaxParams): Int = 0
}

internal object NoOpRetopoOperations : SceneRetopoOperations
