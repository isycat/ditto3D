package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.FaceGroupInfo
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain

/** Flat-encoded Geometry Nodes DAG evaluated atomically in `dittomesh` (`9` float params per node). */
class GeoGraphBytecode(val kinds: IntArray, val in0s: IntArray, val in1s: IntArray, val params: FloatArray, val outputIndex: Int)

/** Kernel operations used by both the material preview and the scene's Add menu. */
interface ScenePrimitives :
    SceneMeshModifiers,
    SceneModifierStack,
    SceneMeshSelection,
    SceneObjectOperations {
    suspend fun evaluateNodes(preset: String): Long
    suspend fun evaluateGeoGraph(targetMeshId: Long, graph: GeoGraphBytecode): Long = 0L
    val uv: SceneUvOperations
    val meshTools: SceneMeshTools
    val multires: SceneMultiresOperations get() = NoOpMultiresOperations
    val shapeKeys: SceneShapeKeyOperations get() = NoOpShapeKeyOperations
    val filters: SceneSculptFilterOperations get() = NoOpSculptFilterOperations
    val retopo: SceneRetopoOperations get() = NoOpRetopoOperations
    val modeling: SceneModelingOperations get() = NoOpModelingOperations
    val sculptToolkit: SceneSculptToolkitOperations get() = NoOpSculptToolkitOperations
    val organic: SceneOrganicBlockOperations get() = NoOpOrganicBlockOperations
    val production: SceneProductionOperations get() = NoOpProductionOperations
    suspend fun ingestCadTessellation(
        bodyId: Long,
        positions: FloatArray,
        normals: FloatArray?,
        indices: IntArray,
        cadFaceIds: IntArray,
    ): Long
    suspend fun setVertexColors(meshId: Long, rgba: FloatArray): Boolean
    suspend fun cube(size: Float = 2f): Long
    suspend fun sphere(radius: Float = 1f, segments: Int = 32, rings: Int = 16): Long
    suspend fun icosphere(radius: Float, subdivisions: Int): Long
    suspend fun cylinder(radius: Float = 1f, depth: Float = 2f, vertices: Int = 32, capEnds: Boolean = true): Long
    suspend fun torus(major: Float = 1f, minor: Float = 0.35f, segments: Int = 32, rings: Int = 16): Long
    suspend fun grid(width: Float = 4f, depth: Float = 4f, columns: Int = 32, rows: Int = 32): Long
}

interface SceneMeshModifiers {
    suspend fun subdivide(meshId: Long, levels: Int)
    suspend fun solidify(meshId: Long, thickness: Float, offset: Float)
    suspend fun mirror(meshId: Long, axis: Int, bisect: Boolean, weld: Float)
    suspend fun smooth(meshId: Long, factor: Float, iterations: Int)
    suspend fun decimate(meshId: Long, ratio: Float, preserveBoundaries: Boolean = true)
    suspend fun remesh(meshId: Long, voxel: Float, iterations: Int)
    suspend fun transformWholeMesh(meshId: Long, matrix: FloatArray) = applyTransform(meshId, matrix, wholeMesh = true, drag = false)

    suspend fun applyTransform(meshId: Long, matrix: FloatArray, wholeMesh: Boolean, drag: Boolean)
    suspend fun stepHistory(meshId: Long, forward: Boolean)
}

interface SceneModifierStack {
    suspend fun setModifierSlot(meshId: Long, index: Int, kind: Int, enabled: Boolean, params: FloatArray): Int = -1
    suspend fun setModifierEnabled(meshId: Long, index: Int, enabled: Boolean): Boolean = false
    suspend fun moveModifier(meshId: Long, fromIndex: Int, toIndex: Int): Boolean = false
    suspend fun removeModifier(meshId: Long, index: Int): Boolean = false
    suspend fun clearModifiers(meshId: Long): Boolean = false
    suspend fun applyModifierAt(meshId: Long, index: Int) {}
    suspend fun applyAllModifiers(meshId: Long) {}
}

interface SceneMeshSelection {
    suspend fun setMode(meshId: Long, mode: MeshMode)
    suspend fun selectAll(meshId: Long, domain: SelectionDomain)
    suspend fun translateSelected(meshId: Long, x: Float, y: Float, z: Float)
    suspend fun clearSelection(meshId: Long, domain: SelectionDomain)
    suspend fun convertSelection(meshId: Long, from: SelectionDomain, to: SelectionDomain)
    suspend fun enforceSelectionInvariant(allowedMeshIds: LongArray, allowedDomain: SelectionDomain?)
    suspend fun setWeightPreview(meshId: Long, boneId: Int)
}

interface SceneObjectOperations {
    suspend fun duplicate(meshId: Long): Long
    suspend fun setVisible(meshId: Long, visible: Boolean)
    suspend fun listFaceGroups(meshId: Long): List<FaceGroupInfo>
    suspend fun smartProject(meshId: Long, angle: Float, margin: Float)
    suspend fun objectInfo(meshId: Long, name: String): SceneObjectInfo
}

/** Creates the same topology, tessellation and ground-plane placement for New Scene and Add. */
suspend fun ScenePrimitives.createPrimitiveInfo(kind: String, name: String): SceneObjectInfo {
    val id = when (kind) {
        "quadsphere" -> cube().also { subdivide(it, levels = 4) }
        "sphere" -> sphere()
        "icosphere" -> icosphere(radius = 1.2f, subdivisions = 4)
        "cylinder" -> cylinder()
        "torus" -> torus()
        "grid" -> grid()
        else -> cube()
    }
    val initial = objectInfo(id, name)
    if (kind == "grid" || initial.bounds.min.y >= 0f) return initial
    setMode(id, MeshMode.Edit)
    selectAll(id, SelectionDomain.Vertex)
    translateSelected(id, 0f, -initial.bounds.min.y, 0f)
    clearSelection(id, SelectionDomain.Vertex)
    setMode(id, MeshMode.Object)
    return objectInfo(id, name)
}
