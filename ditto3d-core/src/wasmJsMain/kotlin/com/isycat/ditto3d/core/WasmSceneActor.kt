@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.FaceGroupInfo
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SceneRayHit
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.await
import kotlin.js.Promise

@JsModule("./scene-actor.mjs")
@JsName("WorkerScene")
internal external class WorkerScene {
    fun ingestCad(bodyId: String, positions: JsAny, normals: JsAny?, indices: JsAny, faces: JsAny): Promise<JsString>
    fun command(op: String, bytes: JsAny?): Promise<JsAny>
    fun enforceSelectionInvariant(allowedIds: JsArray<JsString>, allowedDomain: Int): Promise<JsNumber>
    fun meshOperation(op: String, meshId: String, parameters: JsArray<JsNumber>): Promise<JsAny?>
    fun rigCommand(op: String, skeletonId: String, meshId: String, args: JsArray<JsNumber>): Promise<JsAny>
    fun summary(meshId: String): Promise<WorkerMeshInfo>
    fun duplicate(meshId: String): Promise<JsString>
    fun faceGroups(meshId: String): Promise<JsArray<JsNumber>>
    fun meshTool(op: String, meshId: String, parameters: JsArray<JsNumber>, data: JsAny?): Promise<JsNumber>
    fun assignFaceGroup(meshId: String, groupId: Int): Promise<JsArray<JsNumber>>
    fun fitConstruction(meshId: String, context: String, kind: String): Promise<JsArray<JsNumber>?>
    fun uvOverlay(meshId: String): Promise<WorkerUvOverlay>
    fun raycast(ray: JsArray<JsNumber>): Promise<WorkerRayHit?>
    fun readSceneFile(extension: String, contents: JsAny): Promise<JsArray<WorkerFileMesh>>
    fun paintCommand(id: String, command: String, args: JsArray<JsNumber>, maps: JsArray<JsAny?>?): Promise<JsAny?>
    fun inputRaw(op: String, id: String, args: JsArray<JsNumber>): Promise<JsAny?>
    fun setVertexColors(id: String, rgba: JsAny): Promise<JsBoolean>
    fun exportMesh(id: String, format: String): Promise<JsAny>
    fun exportThreeMf(id: String, name: String, maxColors: Int, scaleToMm: Float, maxSubdiv: Int): Promise<JsAny>
    fun primitive(symbol: String, parameters: JsArray<JsNumber>): Promise<JsString>
    fun evalGeoGraph(targetId: String, kinds: JsAny, in0s: JsAny, in1s: JsAny, params: JsAny, outputIdx: Int): Promise<JsString>
    fun snapshot(meshId: String): Promise<JsAny>
    fun remove(meshId: String): Promise<JsAny?>
    fun close()
}

class WasmSceneActor :
    SceneBackendInfo,
    ScenePrimitives,
    SceneFileReader,
    MeshExporter,
    SceneRaycaster {
    override val uv: SceneUvOperations = WasmSceneUvOperations(this)
    override val multires: SceneMultiresOperations = WasmMultiresOperations(this)
    override val shapeKeys: SceneShapeKeyOperations = WasmShapeKeyOperations(this)
    override val filters: SceneSculptFilterOperations = WasmSculptFilterOperations(this)
    override val retopo: SceneRetopoOperations = WasmRetopoOperations(this)
    override val modeling: SceneModelingOperations = WasmModelingOperations(this)
    override val sculptToolkit: SceneSculptToolkitOperations = WasmSculptToolkitOperations(this)
    override val organic: SceneOrganicBlockOperations = WasmOrganicBlockOperations(this)
    override val production: SceneProductionOperations = WasmProductionOperations(this)

    internal val worker = WorkerScene()
    override val platformName = "WebAssembly"
    override val supportsMultithreadedKernel = false
    override val supportsZeroCopyBufferView = true

    suspend fun primitive(symbol: String, vararg parameters: Double): Long {
        val values = JsArray<JsNumber>()
        parameters.forEachIndexed { index, value -> values[index] = value.toJsNumber() }
        return worker.primitive(symbol, values).await<JsString>().toString().toLong()
    }

    override suspend fun ingestCadTessellation(
        bodyId: Long,
        positions: FloatArray,
        normals: FloatArray?,
        indices: IntArray,
        cadFaceIds: IntArray,
    ): Long = worker.ingestCad(
        bodyId.toString(),
        positions.toJsFloats(),
        normals?.toJsFloats(),
        indices.toJsInts(),
        cadFaceIds.toJsInts(),
    ).await<JsString>().toString().toLong()

    override suspend fun evaluateNodes(preset: String) = primitive("nodes:$preset")

    override suspend fun evaluateGeoGraph(targetMeshId: Long, graph: GeoGraphBytecode): Long {
        if (graph.kinds.isEmpty()) return 0L
        return worker.evalGeoGraph(
            targetMeshId.toString(),
            graph.kinds.toJsInts(),
            graph.in0s.toJsInts(),
            graph.in1s.toJsInts(),
            graph.params.toJsFloats(),
            graph.outputIndex,
        ).await<JsString>().toString().toLong()
    }

    override suspend fun cube(size: Float) = primitive("cube", size.toDouble())
    override suspend fun sphere(radius: Float, segments: Int, rings: Int) =
        primitive("uv_sphere", radius.toDouble(), segments.toDouble(), rings.toDouble())
    override suspend fun icosphere(radius: Float, subdivisions: Int) = primitive("icosphere", radius.toDouble(), subdivisions.toDouble())
    override suspend fun cylinder(radius: Float, depth: Float, vertices: Int, capEnds: Boolean) =
        primitive("cylinder", radius.toDouble(), depth.toDouble(), vertices.toDouble(), if (capEnds) 1.0 else 0.0)
    override suspend fun torus(major: Float, minor: Float, segments: Int, rings: Int) =
        primitive("torus", major.toDouble(), minor.toDouble(), segments.toDouble(), rings.toDouble())
    override suspend fun grid(width: Float, depth: Float, columns: Int, rows: Int) =
        primitive("sculpt_grid", width.toDouble(), depth.toDouble(), columns.toDouble(), rows.toDouble())
    override suspend fun solidify(meshId: Long, thickness: Float, offset: Float) =
        meshOperation("solidify", meshId, thickness.toDouble(), offset.toDouble())
    override suspend fun mirror(meshId: Long, axis: Int, bisect: Boolean, weld: Float) =
        meshOperation("mirror", meshId, axis.toDouble(), if (bisect) 1.0 else 0.0, weld.toDouble())
    override suspend fun smooth(meshId: Long, factor: Float, iterations: Int) =
        meshOperation("smooth", meshId, factor.toDouble(), iterations.toDouble())
    override suspend fun decimate(meshId: Long, ratio: Float, preserveBoundaries: Boolean) =
        meshOperation("decimate", meshId, ratio.toDouble(), if (preserveBoundaries) 1.0 else 0.0)
    override suspend fun remesh(meshId: Long, voxel: Float, iterations: Int) =
        meshOperation("remesh", meshId, voxel.toDouble(), iterations.toDouble())
    override suspend fun applyTransform(meshId: Long, matrix: FloatArray, wholeMesh: Boolean, drag: Boolean) {
        meshOperation(
            "transform",
            meshId,
            if (wholeMesh) 1.0 else 0.0,
            if (drag) 1.0 else 0.0,
            *DoubleArray(matrix.size) {
                matrix[it].toDouble()
            },
        )
    }

    override val meshTools: SceneMeshTools = WasmSceneMeshTools(worker)

    override suspend fun stepHistory(meshId: Long, forward: Boolean) = meshOperation(if (forward) "redo" else "undo", meshId)

    override suspend fun setModifierSlot(meshId: Long, index: Int, kind: Int, enabled: Boolean, params: FloatArray): Int {
        val args = DoubleArray(MOD_PREFIX_ARGS + MOD_PARAM_SLOTS) { i ->
            when (i) {
                0 -> index.toDouble()
                1 -> kind.toDouble()
                2 -> if (enabled) 1.0 else 0.0
                else -> params.getOrElse(i - MOD_PREFIX_ARGS) { 0f }.toDouble()
            }
        }
        meshOperation("modifierSetSlot", meshId, *args)
        return index
    }

    override suspend fun setModifierEnabled(meshId: Long, index: Int, enabled: Boolean): Boolean {
        meshOperation("modifierSetEnabled", meshId, index.toDouble(), if (enabled) 1.0 else 0.0)
        return true
    }

    override suspend fun moveModifier(meshId: Long, fromIndex: Int, toIndex: Int): Boolean {
        meshOperation("modifierMove", meshId, fromIndex.toDouble(), toIndex.toDouble())
        return true
    }

    override suspend fun removeModifier(meshId: Long, index: Int): Boolean {
        meshOperation("modifierRemove", meshId, index.toDouble())
        return true
    }

    override suspend fun clearModifiers(meshId: Long): Boolean {
        meshOperation("modifierClear", meshId)
        return true
    }

    override suspend fun applyModifierAt(meshId: Long, index: Int) = meshOperation("modifierApplyAt", meshId, index.toDouble())

    override suspend fun applyAllModifiers(meshId: Long) = meshOperation("modifierApplyAll", meshId)

    override suspend fun subdivide(meshId: Long, levels: Int) = meshOperation("subdivide", meshId, levels.toDouble())
    override suspend fun setMode(meshId: Long, mode: MeshMode) = meshOperation("setMode", meshId, mode.code.toDouble())
    override suspend fun selectAll(meshId: Long, domain: SelectionDomain) = meshOperation("selectAll", meshId, domain.code.toDouble())
    override suspend fun translateSelected(meshId: Long, x: Float, y: Float, z: Float) =
        meshOperation("translate", meshId, x.toDouble(), y.toDouble(), z.toDouble())
    override suspend fun clearSelection(meshId: Long, domain: SelectionDomain) = meshOperation("clear", meshId, domain.code.toDouble())
    override suspend fun convertSelection(meshId: Long, from: SelectionDomain, to: SelectionDomain) =
        meshOperation("convert", meshId, from.code.toDouble(), to.code.toDouble())
    override suspend fun enforceSelectionInvariant(allowedMeshIds: LongArray, allowedDomain: SelectionDomain?) {
        val ids = JsArray<JsString>()
        allowedMeshIds.forEachIndexed { index, id -> ids[index] = id.toString().toJsString() }
        worker.enforceSelectionInvariant(ids, allowedDomain?.code ?: -1).await<JsAny?>()
    }
    override suspend fun setWeightPreview(meshId: Long, boneId: Int) = meshOperation("weightPreview", meshId, boneId.toDouble())
    override suspend fun setVisible(meshId: Long, visible: Boolean) = meshOperation("visible", meshId, if (visible) 1.0 else 0.0)
    override suspend fun duplicate(meshId: Long) = worker.duplicate(meshId.toString()).await<JsString>().toString().toLong()
    override suspend fun smartProject(meshId: Long, angle: Float, margin: Float) =
        meshOperation("smartProject", meshId, angle.toDouble(), margin.toDouble())

    suspend fun uvOverlay(meshId: Long): Pair<FloatArray, ByteArray> {
        val overlay = worker.uvOverlay(meshId.toString()).await<WorkerUvOverlay>()
        val flags = overlay.flags.toBytes()
        return FloatArray(flags.size * 4) { overlay.pairs[it]!!.toDouble().toFloat() } to flags
    }
    override suspend fun listFaceGroups(meshId: Long): List<FaceGroupInfo> {
        val groups = worker.faceGroups(meshId.toString()).await<JsArray<JsNumber>>()
        return List(groups.length / 2) { i -> FaceGroupInfo(groups[2 * i]!!.toInt(), groups[2 * i + 1]!!.toInt()) }
    }

    internal suspend fun meshOperation(op: String, meshId: Long, vararg parameters: Double) {
        val values = JsArray<JsNumber>()
        parameters.forEachIndexed { index, value -> values[index] = value.toJsNumber() }
        worker.meshOperation(op, meshId.toString(), values).await<JsAny?>()
    }

    override suspend fun objectInfo(meshId: Long, name: String): SceneObjectInfo {
        val info = worker.summary(meshId.toString()).await<WorkerMeshInfo>()
        val bounds = if (info.vertexCount == 0) {
            BoundingBox.UNIT
        } else {
            BoundingBox(
                Vec3(info.minX, info.minY, info.minZ),
                Vec3(info.maxX, info.maxY, info.maxZ),
            )
        }
        return SceneObjectInfo(
            id = meshId,
            name = name,
            bounds = bounds,
            location = bounds.center,
            vertexCount = info.vertexCount,
            triangleCount = info.triangleCount,
            edgeCount = info.edgeCount,
        )
    }

    suspend fun snapshot(meshId: Long): JsAny = worker.snapshot(meshId.toString()).await()
    suspend fun remove(meshId: Long) {
        worker.remove(meshId.toString()).await<JsAny?>()
    }

    override suspend fun exportMesh(meshId: Long, format: MeshExportFormat): ByteArray =
        worker.exportMesh(meshId.toString(), format.name).await<JsAny>().toBytes()

    suspend fun exportPaintedThreeMf(meshId: Long, name: String, maxColors: Int, scaleToMm: Float, maxSubdiv: Int): ByteArray =
        worker.exportThreeMf(meshId.toString(), name, maxColors, scaleToMm, maxSubdiv).await<JsAny>().toBytes()
    override suspend fun raycastScene(ray: RayQuery): SceneRayHit? {
        val args = JsArray<JsNumber>()
        with(ray) {
            floatArrayOf(ox, oy, oz, dx, dy, dz, tMax).forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
        }
        val hit = worker.raycast(args).await<WorkerRayHit?>() ?: return null
        return with(hit) { SceneRayHit(meshId.toLong(), RayHit(t, triIndex, faceIndex, posX, posY, posZ, normX, normY, normZ)) }
    }

    suspend fun projectMeshIds(): List<Long> {
        val ids = worker.command("projectMeshIds", null).await<JsArray<JsString>>()
        return List(ids.length) { ids[it].toString().toLong() }
    }

    suspend fun exportProject(names: Map<Long, String> = emptyMap()): ByteArray {
        val entries = JsArray<JsString>()
        names.forEach { (id, name) ->
            entries[entries.length] = id.toString().toJsString()
            entries[entries.length] = name.toJsString()
        }
        return worker.command("exportProject", entries).await<JsAny>().toBytes()
    }

    suspend fun paintCommand(meshId: Long, command: String, vararg arguments: Number, maps: JsArray<JsAny?>? = null): JsAny {
        val args = JsArray<JsNumber>()
        arguments.forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
        return checkNotNull(worker.paintCommand(meshId.toString(), command, args, maps).await<JsAny?>())
    }

    override suspend fun readSceneFile(extension: String, bytes: ByteArray): List<SceneFileMesh> {
        val meshes = worker.readSceneFile(extension, bytes.toJsBytes()).await<JsArray<WorkerFileMesh>>()
        return List(meshes.length) { index ->
            val mesh = checkNotNull(meshes[index])
            val materials = List(mesh.materials.length) { checkNotNull(mesh.materials[it]).toString() }
            SceneFileMesh(mesh.id.toLong(), mesh.name, materials)
        }
    }

    override suspend fun setVertexColors(meshId: Long, rgba: FloatArray): Boolean =
        worker.setVertexColors(meshId.toString(), rgba.toJsFloats()).await<JsBoolean>().toBoolean()

    fun close() = worker.close()
}

suspend fun WasmSceneActor.paintCommandRaw(meshId: Long, command: String, arguments: List<Number>, maps: JsArray<JsAny?>? = null): JsAny? {
    val args = JsArray<JsNumber>()
    arguments.forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
    return worker.paintCommand(meshId.toString(), command, args, maps).await<JsAny?>()
}

suspend fun WasmSceneActor.inputCommandRaw(op: String, meshId: Long, arguments: List<Number>): JsAny? {
    val args = JsArray<JsNumber>()
    arguments.forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
    return worker.inputRaw(op, meshId.toString(), args).await<JsAny?>()
}

private const val MOD_PREFIX_ARGS = 3
private const val MOD_PARAM_SLOTS = 8

internal external interface WorkerFileMesh : JsAny {
    val id: String
    val name: String
    val materials: JsArray<JsString>
}

internal external interface WorkerRayHit : JsAny {
    val meshId: String
    val t: Float
    val triIndex: Int
    val faceIndex: Int
    val posX: Float
    val posY: Float
    val posZ: Float
    val normX: Float
    val normY: Float
    val normZ: Float
}

internal external interface WorkerMeshInfo : JsAny {
    val vertexCount: Int
    val triangleCount: Int
    val edgeCount: Int
    val minX: Float
    val minY: Float
    val minZ: Float
    val maxX: Float
    val maxY: Float
    val maxZ: Float
}

internal external interface WorkerUvOverlay : JsAny {
    val pairs: JsArray<JsNumber>
    val flags: JsAny
}
