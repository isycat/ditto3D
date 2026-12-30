package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.DittoMeshLibrary
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneRig
import com.isycat.ditto3d.kernel.GeoBytecodeSpec
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.MeshOnRay
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SceneRayHit
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.applyAllModifiers
import com.isycat.ditto3d.kernel.applyModifierAt
import com.isycat.ditto3d.kernel.bones
import com.isycat.ditto3d.kernel.clearModifiers
import com.isycat.ditto3d.kernel.convertSelection
import com.isycat.ditto3d.kernel.enforceSelectionInvariant
import com.isycat.ditto3d.kernel.hidesBacks
import com.isycat.ditto3d.kernel.importedPictures
import com.isycat.ditto3d.kernel.isVisible
import com.isycat.ditto3d.kernel.listFaceGroups
import com.isycat.ditto3d.kernel.moveModifier
import com.isycat.ditto3d.kernel.removeModifier
import com.isycat.ditto3d.kernel.setHidesBacks
import com.isycat.ditto3d.kernel.setModifierEnabled
import com.isycat.ditto3d.kernel.setModifierSlot
import com.isycat.ditto3d.kernel.setWeightPreview
import com.isycat.ditto3d.kernel.splitImported
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.kernel.takeImportedMaterials
import com.isycat.ditto3d.kernel.transformSelectedMat4
import com.isycat.ditto3d.kernel.translateSelected
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Snapshot of a mesh's metadata read directly from native `DmSurfaceRenderView` + `DmEditOverlayView`
 * with cached native bounds (zero Kotlin vertex iteration).
 */
data class MeshSummary(
    val id: Long,
    val vertexCount: Int,
    val triangleCount: Int,
    val edgeCount: Int,
    val bounds: BoundingBox,
    val materialNames: List<String>,
    val geometryGeneration: Long,
    val topologyGeneration: Long,
)

/**
 * Single-threaded kernel actor owning a [DittoScene].
 *
 * Guarantees that the UI thread never blocks on native geometry evaluation, FBX/GLB loading,
 * raycasting, or sculpting, while keeping all FFM calls confined to one native-owner thread.
 */
class JvmSceneActor(private val libraryPath: Path = DittoMeshLibrary.locate()) :
    AutoCloseable,
    ScenePrimitives,
    SceneFileReader,
    SceneRaycaster {
    override val uv: SceneUvOperations = JvmSceneUvOperations(this)
    override val multires: SceneMultiresOperations = JvmMultiresOperations(this)
    override val shapeKeys: SceneShapeKeyOperations = JvmShapeKeyOperations(this)
    override val filters: SceneSculptFilterOperations = JvmSculptFilterOperations(this)
    override val retopo: SceneRetopoOperations = JvmRetopoOperations(this)
    override val modeling: SceneModelingOperations = JvmModelingOperations(this)
    override val sculptToolkit: SceneSculptToolkitOperations = JvmSculptToolkitOperations(this)
    override val organic: SceneOrganicBlockOperations = JvmOrganicBlockOperations(this)
    override val production: SceneProductionOperations = JvmProductionOperations(this)

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ditto3d-kernel").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val revisionCounter = AtomicLong(0L)
    val nativeLock: ReentrantLock = ReentrantLock()

    @Volatile
    private var scene: DittoScene? = null

    fun activeScene(): DittoScene? = scene

    @Volatile
    private var closed = false

    private fun ensureScene(): DittoScene {
        if (closed) throw CancellationException("The scene is closed")
        return scene ?: DittoScene.open(libraryPath).also { scene = it }
    }

    override suspend fun ingestCadTessellation(
        bodyId: Long,
        positions: FloatArray,
        normals: FloatArray?,
        indices: IntArray,
        cadFaceIds: IntArray,
    ) = runOnKernel { it.primitives.ingestCadTessellation(bodyId, positions, normals, indices, cadFaceIds) }

    override suspend fun evaluateNodes(preset: String) = runOnKernel {
        when (preset) {
            "helix" -> it.nodes.evaluateHelixPipe()
            "scatter" -> it.nodes.evaluateScatteredCubes()
            else -> it.nodes.evaluateNoiseSphere()
        }
    }

    override suspend fun evaluateGeoGraph(targetMeshId: Long, graph: GeoGraphBytecode): Long = runOnKernel {
        it.nodes.evaluateBytecode(
            targetMeshId,
            GeoBytecodeSpec(graph.kinds, graph.in0s, graph.in1s, graph.params, graph.outputIndex),
        )
    }

    override suspend fun cube(size: Float) = runOnKernel { it.primitives.createCube(size) }
    override suspend fun sphere(radius: Float, segments: Int, rings: Int) =
        runOnKernel { it.primitives.createUvSphere(radius, segments, rings) }
    override suspend fun icosphere(radius: Float, subdivisions: Int) = runOnKernel { it.primitives.createIcosphere(radius, subdivisions) }
    override suspend fun cylinder(radius: Float, depth: Float, vertices: Int, capEnds: Boolean) =
        runOnKernel { it.primitives.createCylinder(radius, depth, vertices, capEnds) }
    override suspend fun torus(major: Float, minor: Float, segments: Int, rings: Int) =
        runOnKernel { it.primitives.createTorus(major, minor, segments, rings) }
    override suspend fun grid(width: Float, depth: Float, columns: Int, rows: Int) =
        runOnKernel { it.primitives.createSculptGrid(width, depth, columns, rows) }
    override suspend fun solidify(meshId: Long, thickness: Float, offset: Float) {
        runOnKernel { it.modifiers.solidify(meshId, thickness, offset) }
    }
    override suspend fun mirror(meshId: Long, axis: Int, bisect: Boolean, weld: Float) {
        runOnKernel { it.modifiers.mirror(meshId, axis, bisect, weld) }
    }
    override suspend fun smooth(meshId: Long, factor: Float, iterations: Int) {
        runOnKernel { it.modifiers.smoothVertices(meshId, factor, iterations) }
    }
    override suspend fun decimate(meshId: Long, ratio: Float, preserveBoundaries: Boolean) {
        runOnKernel { it.modifiers.decimate(meshId, ratio, preserveBoundaries) }
    }
    override suspend fun applyTransform(meshId: Long, matrix: FloatArray, wholeMesh: Boolean, drag: Boolean) {
        runOnKernel { scene ->
            if (wholeMesh) {
                for (domain in SelectionDomain.entries) scene.edit.clearSelection(meshId, domain)
            } else {
                scene.setMode(meshId, MeshMode.Edit)
            }
            if (drag) {
                scene.edit.beginTransformDrag(meshId)
                scene.edit.updateTransformDrag(meshId, matrix)
                scene.edit.endTransformDrag(meshId)
            } else {
                scene.edit.transformSelectedMat4(meshId, matrix)
            }
        }
    }

    override val meshTools: SceneMeshTools = JvmSceneMeshTools(this)

    override val history = object : SceneMeshHistory {
        override suspend fun beginEdit(meshId: Long) {
            runOnKernel { it.history.beginEdit(meshId) }
        }

        override suspend fun endEdit(meshId: Long): Boolean = runOnKernel { it.history.endEdit(meshId) }
        override suspend fun position(meshId: Long): Long = runOnKernel { it.history.position(meshId) }
        override suspend fun seek(meshId: Long, position: Long) {
            runOnKernel { it.history.seek(meshId, position) }
        }

        override suspend fun cancel(meshId: Long, position: Long) {
            runOnKernel { it.history.cancel(meshId, position) }
        }
    }

    override suspend fun setModifierSlot(meshId: Long, index: Int, kind: Int, enabled: Boolean, params: FloatArray): Int =
        runOnKernel { it.surface.setModifierSlot(meshId, index, kind, enabled, params) }

    override suspend fun setModifierEnabled(meshId: Long, index: Int, enabled: Boolean): Boolean =
        runOnKernel { it.surface.setModifierEnabled(meshId, index, enabled) }

    override suspend fun moveModifier(meshId: Long, fromIndex: Int, toIndex: Int): Boolean =
        runOnKernel { it.surface.moveModifier(meshId, fromIndex, toIndex) }

    override suspend fun removeModifier(meshId: Long, index: Int): Boolean = runOnKernel { it.surface.removeModifier(meshId, index) }

    override suspend fun clearModifiers(meshId: Long): Boolean = runOnKernel { it.surface.clearModifiers(meshId) }

    override suspend fun applyModifierAt(meshId: Long, index: Int) {
        runOnKernel { it.surface.applyModifierAt(meshId, index) }
    }

    override suspend fun applyAllModifiers(meshId: Long) {
        runOnKernel { it.surface.applyAllModifiers(meshId) }
    }

    override suspend fun subdivide(meshId: Long, levels: Int) {
        runOnKernel { it.edit.subdivideCatmullClark(meshId, levels) }
    }
    override suspend fun setMode(meshId: Long, mode: MeshMode) = runOnKernel { it.setMode(meshId, mode) }
    override suspend fun selectAll(meshId: Long, domain: SelectionDomain) {
        runOnKernel { it.edit.selectAll(meshId, domain) }
    }
    override suspend fun translateSelected(meshId: Long, x: Float, y: Float, z: Float) {
        runOnKernel { it.edit.translateSelected(meshId, x, y, z) }
    }
    override suspend fun clearSelection(meshId: Long, domain: SelectionDomain) {
        runOnKernel { it.edit.clearSelection(meshId, domain) }
    }
    override suspend fun convertSelection(meshId: Long, from: SelectionDomain, to: SelectionDomain) {
        runOnKernel { it.edit.convertSelection(meshId, from, to) }
    }
    override suspend fun enforceSelectionInvariant(allowedMeshIds: LongArray, allowedDomain: SelectionDomain?) {
        runOnKernel { it.enforceSelectionInvariant(allowedMeshIds, allowedDomain) }
    }
    override suspend fun setWeightPreview(meshId: Long, boneId: Int) {
        runOnKernel { it.setWeightPreview(meshId, boneId) }
    }
    override suspend fun duplicate(meshId: Long) = runOnKernel { it.duplicateMesh(meshId) }
    override suspend fun setVisible(meshId: Long, visible: Boolean) {
        runOnKernel { it.setVisible(meshId, visible) }
    }
    override suspend fun setMaterialHidesBacks(meshId: Long, slot: Int, hides: Boolean) {
        runOnKernel { it.surface.setHidesBacks(meshId, slot, hides) }
    }
    override suspend fun listFaceGroups(meshId: Long) = runOnKernel { it.listFaceGroups(meshId) }
    override suspend fun smartProject(meshId: Long, angle: Float, margin: Float) {
        runOnKernel { it.uv.smartProject(meshId, angle, margin) }
    }
    override suspend fun setTriangleColors(meshId: Long, colors: IntArray): Boolean = runOnKernel { scene ->
        scene.primitives.setCornerColors(meshId, cornerColors(colors))
    }
    override suspend fun objectInfo(meshId: Long, name: String): SceneObjectInfo = runOnKernel { scene ->
        val summary = summarizeSync(scene, meshId)
        SceneObjectInfo(
            id = meshId,
            name = name,
            location = summary.bounds.center,
            vertexCount = summary.vertexCount,
            triangleCount = summary.triangleCount,
            edgeCount = summary.edgeCount,
            bounds = summary.bounds,
            materials = summary.materialNames.ifEmpty { listOf("") }.mapIndexed { slot, material ->
                MaterialSlot(material, scene.surface.hidesBacks(meshId, slot))
            },
        )
    }

    override suspend fun raycastScene(ray: RayQuery): SceneRayHit? = runOnKernel { it.views.raycastScene(ray) }

    override suspend fun raycastAll(ray: RayQuery): List<MeshOnRay> = runOnKernel { it.views.raycastAll(ray) }

    suspend fun exportMesh(meshId: Long, format: MeshExportFormat, rig: () -> DittoSceneRig?): ByteArray = runOnKernel { scene ->
        when (format) {
            MeshExportFormat.Stl -> scene.interchange.exportStl(meshId)
            MeshExportFormat.ThreeMf -> scene.interchange.exportThreeMf(meshId)
            MeshExportFormat.Glb -> scene.interchange.exportGlb(meshId, rig())
            MeshExportFormat.Fbx -> scene.interchange.exportFbxBinary(meshId, rig())
            MeshExportFormat.Usda -> scene.interchange.exportUsda(meshId, rig())
        }
    }

    override suspend fun readSceneFile(extension: String, bytes: ByteArray): SceneFileContents = runOnKernel { scene ->
        val (id, rig) = scene.interchange.importWithRig(extension, bytes)
        check(id > 0) { scene.surface.lastError() }
        val pictures = scene.importedPictures(id)
        val meshes = scene.splitImported(id).map { part ->
            val mesh = fileMesh(scene, part)
            mesh.copy(materials = scene.takeImportedMaterials(part, mesh.materialNames.size, pictures))
        }
        SceneFileContents(meshes, listOfNotNull(rig).map(unownedRigs::add))
    }

    override suspend fun readProject(source: ProjectSource, length: Long): SceneFileContents {
        val bytes = source.readAll(length)
        return runOnKernel { scene ->
            val read = scene.interchange.importProject(bytes)
            SceneFileContents(read.meshIds.map { fileMesh(scene, it) }, read.rigs.map(unownedRigs::add))
        }
    }

    override suspend fun meshIds(): List<Long> = runOnKernel { it.meshIds().toList() }

    override suspend fun materialNames(meshId: Long): List<String> = runOnKernel { it.surface.materialNames(meshId) }

    private fun fileMesh(scene: DittoScene, id: Long) =
        SceneFileMesh(id, scene.surface.meshName(id), scene.surface.materialNames(id), scene.surface.isVisible(id))

    val unownedRigs = UnownedRigs()

    fun nextRevision(): Long = revisionCounter.incrementAndGet()

    fun currentRevision(): Long = revisionCounter.get()

    suspend fun <T> runOnKernel(block: (DittoScene) -> T): T = withContext(dispatcher) {
        nativeLock.lock()
        try {
            block(ensureScene())
        } finally {
            nativeLock.unlock()
        }
    }

    /**
     * Submits high-frequency hover raycasts and live paint strokes directly onto `ditto3d-kernel`
     * without coroutine dispatch or EDT round-trip overhead.
     */
    fun postOnKernel(block: (DittoScene) -> Unit) {
        if (executor.isShutdown) return
        executor.execute {
            nativeLock.lock()
            try {
                if (!closed) block(ensureScene())
            } finally {
                nativeLock.unlock()
            }
        }
    }

    /**
     * Non-blocking fast path for warm O(log T) BVH hover raycasts: runs inline ONLY when the
     * native scene is already open and `ditto3d-kernel` is idle (`tryLock` never waits).
     */
    fun tryRunInline(block: (DittoScene) -> Unit): Boolean {
        if (executor.isShutdown) return false
        if (scene == null) return false
        if (!nativeLock.tryLock()) return false
        return try {
            val current = scene ?: return false
            block(current)
            true
        } finally {
            nativeLock.unlock()
        }
    }

    /**
     * Runs [block] only if [ticket] is still the latest requested revision, dropping stale intermediate drag steps.
     */
    suspend fun <T> runLatest(ticket: Long, block: (DittoScene) -> T): T? = withContext(dispatcher) {
        if (ticket < revisionCounter.get()) return@withContext null
        nativeLock.lock()
        try {
            if (ticket < revisionCounter.get()) return@withContext null
            block(ensureScene())
        } finally {
            nativeLock.unlock()
        }
    }

    fun summarizeSync(nativeScene: DittoScene, meshId: Long): MeshSummary {
        val surface = nativeScene.surface.syncSurfaceRenderView(meshId)
        val overlay = nativeScene.views.syncEditOverlay(meshId)
        val materials = nativeScene.surface.materialNames(meshId)
        val bounds = if (surface.vertexCount > 0) {
            BoundingBox(
                Vec3(surface.boundsMin[0], surface.boundsMin[1], surface.boundsMin[2]),
                Vec3(surface.boundsMax[0], surface.boundsMax[1], surface.boundsMax[2]),
            )
        } else {
            BoundingBox.UNIT
        }
        return MeshSummary(
            id = meshId,
            vertexCount = if (overlay.vertexCount > 0) overlay.vertexCount else surface.vertexCount,
            triangleCount = surface.triCount,
            edgeCount = overlay.edgeCount,
            bounds = bounds,
            materialNames = materials,
            geometryGeneration = surface.generations.geometry,
            topologyGeneration = surface.generations.topology,
        )
    }

    override fun close() = close(release = {})

    /** Runs [release] and frees the scene, once the running work is done. Work that still waits in the queue is dropped. */
    fun close(release: () -> Unit) {
        if (executor.isShutdown) return
        executor.submit {
            nativeLock.withLock {
                closed = true
                try {
                    release()
                } finally {
                    scene?.close()
                    scene = null
                }
            }
        }.get()
        dispatcher.close()
    }
}

/** The skeletons that were read from files and have no object yet. */
class UnownedRigs {
    private val byHandle = HashMap<Long, DittoSceneRig>()
    private var lastHandle = 0L

    internal fun add(rig: DittoSceneRig): SceneFileSkeleton {
        byHandle[++lastHandle] = rig
        return SceneFileSkeleton(lastHandle, rig.bones().map { SceneFileBone(it.name, it.parent) })
    }

    fun take(handle: Long): DittoSceneRig = checkNotNull(byHandle.remove(handle))
}
