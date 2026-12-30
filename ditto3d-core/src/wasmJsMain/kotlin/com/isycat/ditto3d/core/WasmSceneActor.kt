@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.FaceGroupInfo
import com.isycat.ditto3d.kernel.GlbTextureFormat
import com.isycat.ditto3d.kernel.ImportedMaterial
import com.isycat.ditto3d.kernel.ImportedPicture
import com.isycat.ditto3d.kernel.MOST_MESHES_ON_RAY
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.MeshOnRay
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.RemeshReport
import com.isycat.ditto3d.kernel.SceneRayHit
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlin.js.Promise

@JsModule("./scene-actor.mjs")
@JsName("WorkerScene")
internal external class WorkerScene {
    fun ingestCad(bodyId: String, positions: JsAny, normals: JsAny?, indices: JsAny, faces: JsAny): Promise<JsString>
    fun command(op: String, bytes: JsAny?): Promise<JsAny>
    fun enforceSelectionInvariant(allowedIds: JsArray<JsString>, allowedDomain: Int): Promise<JsNumber>
    fun meshOperation(
        op: String,
        meshId: String,
        parameters: JsArray<JsNumber>,
        sets: JsArray<JsString> = definedExternally,
    ): Promise<JsAny?>
    fun rigCommand(op: String, skeletonId: String, meshId: String, args: JsArray<JsNumber>): Promise<JsAny>
    fun summary(meshId: String): Promise<WorkerMeshInfo>
    fun duplicate(meshId: String): Promise<JsString>
    fun faceGroups(meshId: String): Promise<JsArray<JsNumber>>
    fun meshTool(op: String, meshId: String, parameters: JsArray<JsNumber>, data: JsAny?): Promise<JsNumber>
    fun assignFaceGroup(meshId: String, groupId: Int): Promise<JsArray<JsNumber>>
    fun fitConstruction(meshId: String, context: String, kind: String): Promise<JsArray<JsNumber>?>
    fun uvOverlay(meshId: String): Promise<WorkerUvOverlay>
    fun raycast(ray: JsArray<JsNumber>): Promise<WorkerRayHit?>
    fun readSceneFile(extension: String, contents: JsAny): Promise<WorkerProject>
    fun readProject(contents: JsAny): Promise<WorkerProject>
    fun materialNames(meshId: String): Promise<JsArray<JsString>>
    fun paintCommand(set: String, command: String, args: JsArray<JsNumber>, maps: JsArray<JsAny?>?): Promise<JsAny?>
    fun inputRaw(op: String, id: String, args: JsArray<JsNumber>): Promise<JsAny?>
    fun setTriangleColors(id: String, colors: JsAny): Promise<JsBoolean>
    fun exportMesh(
        id: String,
        format: String,
        skeletonId: String?,
        sets: JsArray<JsString> = definedExternally,
        textures: Int = definedExternally,
    ): Promise<JsAny>
    fun exportThreeMf(
        id: String,
        sets: JsArray<JsString>,
        name: String,
        maxColors: Int,
        scaleToMm: Float,
        maxSubdiv: Int,
        paintMode: Int,
    ): Promise<JsAny>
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

    /** Rebuilds a mesh as even quads. The paint layers that the worker holds for it move to its new UVs. */
    suspend fun remesh(meshId: Long, sets: List<String>, voxel: Float, iterations: Int): RemeshReport =
        remeshOperation("remesh", meshId, sets, voxel.toDouble(), iterations.toDouble())

    /** Applies the modifier at [index], or all of them. A Voxel Remesh among them moves the paint layers to the new UVs. */
    suspend fun applyModifiersWithPaint(meshId: Long, sets: List<String>, index: Int?): RemeshReport =
        remeshOperation("modifierApplyPainted", meshId, sets, (index ?: -1).toDouble())

    private suspend fun remeshOperation(name: String, meshId: Long, sets: List<String>, vararg arguments: Double): RemeshReport {
        val report = checkNotNull(paintedOperation(name, meshId, sets, arguments)?.unsafeCast<JsArray<JsNumber>>())
        return RemeshReport(checkNotNull(report[0]).toInt(), checkNotNull(report[1]).toDouble().toFloat())
    }

    /** Moves the surface by the height of the layers of [sets], the keys of paint sets. Returns how many vertices moved. */
    suspend fun displace(meshId: Long, sets: List<String>, strength: Float, midlevel: Float): Int {
        val moved = paintedOperation("displace", meshId, sets, doubleArrayOf(strength.toDouble(), midlevel.toDouble()))
        return checkNotNull(moved).unsafeCast<JsNumber>().toInt()
    }

    private suspend fun paintedOperation(name: String, meshId: Long, sets: List<String>, arguments: DoubleArray): JsAny? {
        val parameters = JsArray<JsNumber>()
        arguments.forEachIndexed { index, value -> parameters[index] = value.toJsNumber() }
        return worker.meshOperation(name, meshId.toString(), parameters, sets.toJsStrings()).await<JsAny?>()
    }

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

    override val history = object : SceneMeshHistory {
        override suspend fun beginEdit(meshId: Long) = meshOperation("beginEdit", meshId)
        override suspend fun endEdit(meshId: Long): Boolean = number("endEdit", meshId) != 0L
        override suspend fun position(meshId: Long): Long = number("historyPosition", meshId)
        override suspend fun seek(meshId: Long, position: Long) = meshOperation("seekHistory", meshId, position.toDouble())
        override suspend fun cancel(meshId: Long, position: Long) = meshOperation("cancelHistory", meshId, position.toDouble())

        private suspend fun number(op: String, meshId: Long): Long =
            checkNotNull(worker.meshOperation(op, meshId.toString(), JsArray()).await<JsNumber?>()).toDouble().toLong()
    }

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
    override suspend fun setMaterialHidesBacks(meshId: Long, slot: Int, hides: Boolean) =
        meshOperation("materialHidesBacks", meshId, slot.toDouble(), if (hides) 1.0 else 0.0)
    override suspend fun duplicate(meshId: Long) = worker.duplicate(meshId.toString()).await<JsString>().toString().toLong()
    override suspend fun smartProject(meshId: Long, angle: Float, margin: Float) =
        meshOperation("smartProject", meshId, angle.toDouble(), margin.toDouble())

    suspend fun uvOverlay(meshId: Long): Pair<FloatArray, ByteArray> {
        val overlay = worker.uvOverlay(meshId.toString()).await<WorkerUvOverlay>()
        val flags = overlay.flags.toBytes()
        return overlay.pairs.toFloats(flags.size * UV_PAIR_FLOATS) to flags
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
            materials = List(info.materials.length) { info.materials[it]!!.toString() }.ifEmpty { listOf("") }
                .mapIndexed { slot, material -> MaterialSlot(material, info.hidesBacks[slot]!!.toBoolean()) },
        )
    }

    suspend fun snapshot(meshId: Long): JsAny = worker.snapshot(meshId.toString()).await()
    suspend fun remove(meshId: Long) {
        worker.remove(meshId.toString()).await<JsAny?>()
    }

    override suspend fun exportMesh(meshId: Long, format: MeshExportFormat, skeletonId: Long?): ByteArray =
        worker.exportMesh(meshId.toString(), format.name, skeletonId?.toString()).await<JsAny>().toBytes()

    /** Writes a GLB file with the layers of [sets], the keys of paint sets. */
    suspend fun exportPaintedGlb(meshId: Long, sets: List<String>, skeletonId: Long?, textures: GlbTextureFormat): ByteArray =
        worker.exportMesh(meshId.toString(), MeshExportFormat.Glb.name, skeletonId?.toString(), sets.toJsStrings(), textures.code)
            .await<JsAny>()
            .toBytes()

    suspend fun exportPaintedThreeMf(meshId: Long, sets: List<String>, name: String, options: ThreeMfOptions): ByteArray =
        worker.exportThreeMf(
            meshId.toString(),
            sets.toJsStrings(),
            name,
            options.maxColors,
            options.scaleToMm,
            options.maxSubdiv,
            options.paintMode,
        ).await<JsAny>().toBytes()

    override suspend fun raycastAll(ray: RayQuery): List<MeshOnRay> {
        val found = worker.command(
            "raycastAll",
            (ray.numbers() + MOST_MESHES_ON_RAY).map {
                it.toString()
            }.toJsStrings(),
        ).await<JsArray<JsString>>()
        return List(found.length / 2) { MeshOnRay(found[it * 2].toString().toLong(), found[it * 2 + 1].toString().toFloat()) }
    }

    private fun RayQuery.numbers(): List<Number> = listOf(ox, oy, oz, dx, dy, dz, tMax)

    override suspend fun raycastScene(ray: RayQuery): SceneRayHit? {
        val args = JsArray<JsNumber>()
        args[0] = ray.ox.toDouble().toJsNumber()
        args[1] = ray.oy.toDouble().toJsNumber()
        args[2] = ray.oz.toDouble().toJsNumber()
        args[RAY_DX_IDX] = ray.dx.toDouble().toJsNumber()
        args[RAY_DY_IDX] = ray.dy.toDouble().toJsNumber()
        args[RAY_DZ_IDX] = ray.dz.toDouble().toJsNumber()
        args[RAY_TMAX_IDX] = ray.tMax.toDouble().toJsNumber()
        val hit = worker.raycast(args).await<WorkerRayHit?>() ?: return null
        return with(hit) { SceneRayHit(meshId.toLong(), RayHit(t, triIndex, faceIndex, posX, posY, posZ, normX, normY, normZ)) }
    }

    override suspend fun materialNames(meshId: Long): List<String> {
        val names = worker.materialNames(meshId.toString()).await<JsArray<JsString>>()
        return List(names.length) { names[it].toString() }
    }

    override suspend fun meshIds(): List<Long> {
        val ids = worker.command("projectMeshIds", null).await<JsArray<JsString>>()
        return List(ids.length) { ids[it].toString().toLong() }
    }

    /** The triangles of a face group as a `Float32Array`, with a position and [rgba] for each corner. */
    suspend fun faceGroupFill(meshId: Long, groupId: Int, rgba: FloatArray): JsAny =
        worker.command("faceGroupFill", (listOf(meshId, groupId) + rgba.toList()).map { it.toString() }.toJsStrings()).await()

    suspend fun exportProject(names: Map<Long, String>, meshes: List<Long>, skeletons: List<Long>): ByteArray {
        val contents = JsArray<JsArray<JsString>>()
        contents[0] = names.flatMap { (id, name) -> listOf(id.toString(), name) }.toJsStrings()
        contents[1] = meshes.map { it.toString() }.toJsStrings()
        contents[2] = skeletons.map { it.toString() }.toJsStrings()
        return worker.command("exportProject", contents).await<JsAny>().toBytes()
    }

    private fun List<String>.toJsStrings(): JsArray<JsString> {
        val out = JsArray<JsString>()
        forEachIndexed { index, text -> out[index] = text.toJsString() }
        return out
    }

    /** Runs a command of `scene-paint.mjs` on the layers of [set], the key of a paint set. */
    suspend fun paintCommand(set: String, command: String, vararg arguments: Number, maps: JsArray<JsAny?>? = null): JsAny {
        val args = JsArray<JsNumber>()
        arguments.forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
        return checkNotNull(worker.paintCommand(set, command, args, maps).await<JsAny?>())
    }

    override suspend fun readSceneFile(extension: String, bytes: ByteArray): SceneFileContents =
        worker.readSceneFile(extension, bytes.toJsBytes()).await<WorkerProject>().toContents()

    override suspend fun readProject(source: ProjectSource, length: Long): SceneFileContents =
        worker.readProject(source.readAll(length).toJsBytes()).await<WorkerProject>().toContents()

    private fun WorkerProject.toContents(): SceneFileContents {
        val rigs = List(skeletons.length) { index ->
            val skeleton = checkNotNull(skeletons[index])
            val bones = List(skeleton.bones.length) { checkNotNull(skeleton.bones[it]).run { SceneFileBone(name, parent) } }
            SceneFileSkeleton(skeleton.handle.toLong(), bones)
        }
        val inside = List(pictures?.length ?: 0) { index ->
            val picture = checkNotNull(pictures?.get(index))
            ImportedPicture(picture.name, picture.bytes.toBytes())
        }
        return SceneFileContents(meshes.toFileMeshes(inside), rigs)
    }

    private fun JsArray<WorkerFileMesh>.toFileMeshes(pictures: List<ImportedPicture>): List<SceneFileMesh> = List(length) { index ->
        val mesh = checkNotNull(this[index])
        val materials = List(mesh.materials.length) { checkNotNull(mesh.materials[it]).toString() }
        val looks = List(mesh.looks?.length ?: 0) { slot ->
            mesh.looks?.get(slot)?.let { ImportedMaterial.of(it.toInts(ImportedMaterial.WORDS), pictures) }
        }
        SceneFileMesh(mesh.id.toLong(), mesh.name, materials, mesh.visible, looks)
    }

    override suspend fun setTriangleColors(meshId: Long, colors: IntArray): Boolean =
        worker.setTriangleColors(meshId.toString(), colors.toJsInts()).await<JsBoolean>().toBoolean()

    fun close() = worker.close()
}

suspend fun WasmSceneActor.paintCommandRaw(set: String, command: String, arguments: List<Number>, maps: JsArray<JsAny?>? = null): JsAny? {
    val args = JsArray<JsNumber>()
    arguments.forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
    return worker.paintCommand(set, command, args, maps).await<JsAny?>()
}

suspend fun WasmSceneActor.inputCommandRaw(op: String, meshId: Long, arguments: List<Number>): JsAny? {
    val args = JsArray<JsNumber>()
    arguments.forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
    return worker.inputRaw(op, meshId.toString(), args).await<JsAny?>()
}

/** [paintMode] is the number of the paint method in the kernel. */
class ThreeMfOptions(val maxColors: Int, val scaleToMm: Float, val maxSubdiv: Int, val paintMode: Int)

private const val MOD_PREFIX_ARGS = 3
private const val MOD_PARAM_SLOTS = 8
private const val UV_PAIR_FLOATS = 4
private const val RAY_DX_IDX = 3
private const val RAY_DY_IDX = 4
private const val RAY_DZ_IDX = 5
private const val RAY_TMAX_IDX = 6

internal external interface WorkerFileMesh : JsAny {
    val id: String
    val name: String
    val materials: JsArray<JsString>
    val visible: Boolean
    val looks: JsArray<JsAny?>?
}

internal external interface WorkerProject : JsAny {
    val meshes: JsArray<WorkerFileMesh>
    val skeletons: JsArray<WorkerFileSkeleton>
    val pictures: JsArray<WorkerFilePicture>?
}

internal external interface WorkerFilePicture : JsAny {
    val name: String
    val bytes: JsAny
}

internal external interface WorkerFileSkeleton : JsAny {
    val handle: Double
    val bones: JsArray<WorkerFileBone>
}

internal external interface WorkerFileBone : JsAny {
    val name: String
    val parent: Int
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
    val materials: JsArray<JsString>

    /** For each material, and for the only one of a mesh without materials. */
    val hidesBacks: JsArray<JsBoolean>
}

internal external interface WorkerUvOverlay : JsAny {
    val pairs: JsAny
    val flags: JsAny
}
