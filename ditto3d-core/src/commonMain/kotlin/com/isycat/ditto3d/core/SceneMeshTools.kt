package com.isycat.ditto3d.core

/** Optional cleanup steps execute as one scene-actor command. */
data class MeshCleanup(
    val mergeDistance: Float?,
    val deleteLoose: Boolean,
    val fillHoles: Boolean,
    val dissolveAngle: Float?,
    val recalculateNormals: Boolean,
)

interface SceneMeshTools : SceneSculptLayers {
    suspend fun fitConstruction(meshId: Long, context: EditContext, kind: SceneObjectKind): ConstructionData?
    suspend fun cleanMesh(meshId: Long, options: MeshCleanup)
    suspend fun assignFaceGroup(meshId: Long, groupId: Int): Pair<Int, Int>
    suspend fun faceSetFromMask(meshId: Long, groupId: Int): Int
    suspend fun initFaceSets(meshId: Long)
    suspend fun selectFaceGroup(meshId: Long, groupId: Int, additive: Boolean): Int
    suspend fun maskFaceGroup(meshId: Long, groupId: Int)

    /** The group of a triangle of the mesh, 0 for none. */
    suspend fun faceGroupAt(meshId: Long, triangle: Int): Int
    suspend fun setAlphaStencil(meshId: Long, width: Int, height: Int, alpha: FloatArray?)
}

data class SculptLayerInfo(val name: String, val strength: Float, val muted: Boolean)

/** The sculpt layers of a mesh. [active] is the one that strokes go to, or -1. */
data class SculptLayerStack(val layers: List<SculptLayerInfo> = emptyList(), val active: Int = -1)

interface SceneSculptLayers {
    suspend fun listSculptLayers(meshId: Long): SculptLayerStack
    suspend fun addSculptLayer(meshId: Long, name: String): Int
    suspend fun setSculptLayerStrength(meshId: Long, index: Int, strength: Float)
    suspend fun setSculptLayerMuted(meshId: Long, index: Int, muted: Boolean)
    suspend fun mergeSculptLayer(meshId: Long, index: Int): Boolean
    suspend fun bakeSculptLayers(meshId: Long): Boolean
    suspend fun removeSculptLayer(meshId: Long, index: Int): Boolean
    suspend fun moveSculptLayer(meshId: Long, fromIndex: Int, toIndex: Int): Boolean
    suspend fun setActiveSculptLayer(meshId: Long, index: Int): Boolean
}
