package com.isycat.ditto3d.core

/** Sculpt Auto-Masking bitmask flags matching `dittomesh_core::AutoMaskFlags`. */
object SculptAutoMaskFlags {
    const val TOPOLOGY = 1 shl 0
    const val FRONT_FACES = 1 shl 1
    const val FACE_GROUPS = 1 shl 2
    const val BOUNDARY_EDGES = 1 shl 3
    const val CAVITY = 1 shl 4
}

/** Cross-topology Data Transfer bitmask flags matching `dittomesh_core::DataTransferFlags`. */
object MeshTransferFlags {
    const val NORMALS = 1 shl 0
    const val UV0 = 1 shl 1
    const val COLOR0 = 1 shl 2
    const val SKIN_WEIGHTS = 1 shl 3
    const val SCULPT_MASK = 1 shl 4
    const val FACE_GROUPS = 1 shl 5
    const val ALL = 0x3F
}

/** Color or scalar parameter passed to `dm_sculpt_color_filter`. */
data class ColorFilterParam(val r: Float, val g: Float = 0f, val b: Float = 0f, val a: Float = 1f)

/** Sculpt Auto-Masking, Cloth/Color Filters, and cross-topology Data Transfer operations. */
interface SceneSculptFilterOperations {
    suspend fun setAutoMaskFlags(meshId: Long, flags: Int): Boolean = false
    suspend fun autoMaskFlags(meshId: Long): Int = 0
    suspend fun applyClothFilter(meshId: Long, forceKind: Int, strength: Float, substeps: Int): Int = 0
    suspend fun applyColorFilter(meshId: Long, filterKind: Int, param: ColorFilterParam, strength: Float): Int = 0
    suspend fun transferMeshData(sourceId: Long, targetId: Long, flags: Int, maxDistance: Float = 0f): Int = 0
}

internal object NoOpSculptFilterOperations : SceneSculptFilterOperations
