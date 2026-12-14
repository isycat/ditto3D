package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.DittoMeshLibrary
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SceneRayHit
import com.isycat.ditto3d.kernel.SceneRaycaster
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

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
    MeshExporter,
    SceneRaycaster {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ditto3d-kernel").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val revisionCounter = AtomicLong(0L)
    val nativeLock: ReentrantLock = ReentrantLock()

    @Volatile
    private var scene: DittoScene? = null

    private fun ensureScene(): DittoScene = scene ?: DittoScene.open(libraryPath).also { scene = it }

    override suspend fun raycastScene(ray: RayQuery): SceneRayHit? = runOnKernel { it.views.raycastScene(ray) }

    override suspend fun exportMesh(meshId: Long, format: MeshExportFormat): ByteArray = runOnKernel { scene ->
        when (format) {
            MeshExportFormat.Stl -> scene.interchange.exportStl(meshId)
            MeshExportFormat.Glb -> scene.interchange.exportGlb(meshId)
            MeshExportFormat.Fbx -> scene.interchange.exportFbxBinary(meshId)
            MeshExportFormat.Usda -> scene.interchange.exportUsda(meshId)
        }
    }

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
                block(ensureScene())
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
        val active = scene ?: return false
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

    override fun close() {
        val active = scene
        if (active != null) {
            executor.submit { active.close() }.get()
            scene = null
        }
        dispatcher.close()
        executor.shutdown()
    }
}
