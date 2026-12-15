package com.isycat.ditto3d.core

data class MultiresInfo(val levelCount: Int = 0, val activeLevel: Int = 0) {
    val maxLevel: Int get() = (levelCount - 1).coerceAtLeast(0)
}

data class ShapeKeyInfo(val index: Int, val name: String, val weight: Float, val muted: Boolean)

interface SceneMultiresOperations {
    suspend fun info(meshId: Long): MultiresInfo = MultiresInfo()
    suspend fun addLevel(meshId: Long): Int = 0
    suspend fun switchLevel(meshId: Long, targetLevel: Int): Boolean = false
    suspend fun conformBase(meshId: Long): Boolean = false
    suspend fun applyBase(meshId: Long): Boolean = false
    suspend fun rebuildSubdivisions(meshId: Long, maxLevels: Int = 6): Int = 0
    suspend fun applyMeshFilter(meshId: Long, filterKind: Int, strength: Float, iterations: Int): Int = 0
}

interface SceneShapeKeyOperations {
    suspend fun list(meshId: Long): List<ShapeKeyInfo> = emptyList()
    suspend fun captureBasis(meshId: Long): Boolean = false
    suspend fun resetToBasis(meshId: Long): Boolean = false
    suspend fun addFromCurrent(meshId: Long, name: String): Int = -1
    suspend fun setWeight(meshId: Long, keyIndex: Int, weight: Float): Boolean = false
    suspend fun setMuted(meshId: Long, keyIndex: Int, muted: Boolean): Boolean = false
    suspend fun remove(meshId: Long, keyIndex: Int): Boolean = false
    suspend fun bakeMix(meshId: Long, name: String): Int = -1
}

internal object NoOpMultiresOperations : SceneMultiresOperations

internal object NoOpShapeKeyOperations : SceneShapeKeyOperations
