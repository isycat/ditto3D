package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.DittoMeshLibrary
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.lang.foreign.ValueLayout
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/**
 * Snapshot of a mesh's off-heap geometry copied out only when needed or read directly on the kernel thread.
 */
data class MeshSummary(
    val id: Long,
    val vertexCount: Int,
    val triangleCount: Int,
    val edgeCount: Int,
    val bounds: BoundingBox,
    val geometryGeneration: Long,
    val topologyGeneration: Long,
)

/**
 * Single-threaded kernel actor owning a [DittoScene].
 *
 * Guarantees that the UI thread never blocks on native geometry evaluation, FBX/GLB loading,
 * raycasting, or sculpting, while keeping all FFM calls confined to one native-owner thread.
 */
class JvmSceneActor(private val libraryPath: Path = DittoMeshLibrary.locate()) : AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ditto3d-kernel").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val revisionCounter = AtomicLong(0L)
    private var scene: DittoScene? = null

    private fun ensureScene(): DittoScene = scene ?: DittoScene.open(libraryPath).also { scene = it }

    fun nextRevision(): Long = revisionCounter.incrementAndGet()

    fun currentRevision(): Long = revisionCounter.get()

    suspend fun <T> runOnKernel(block: (DittoScene) -> T): T = withContext(dispatcher) {
        block(ensureScene())
    }

    /**
     * Runs [block] only if [ticket] is still the latest requested revision, dropping stale intermediate drag steps.
     */
    suspend fun <T> runLatest(ticket: Long, block: (DittoScene) -> T): T? = withContext(dispatcher) {
        if (ticket < revisionCounter.get()) return@withContext null
        block(ensureScene())
    }

    fun summarizeSync(nativeScene: DittoScene, meshId: Long): MeshSummary {
        val view: ZeroCopyRenderView = nativeScene.views.syncRenderView(meshId)
        val overlay: EditOverlayView = nativeScene.views.syncEditOverlay(meshId)
        val bounds = computeBounds(view)
        return MeshSummary(
            id = meshId,
            vertexCount = view.vertexCount,
            triangleCount = view.triCount,
            edgeCount = overlay.edgeCount,
            bounds = bounds,
            geometryGeneration = view.generations.geometry,
            topologyGeneration = view.generations.topology,
        )
    }

    private fun computeBounds(view: ZeroCopyRenderView): BoundingBox {
        if (view.vertexCount <= 0) return BoundingBox.UNIT
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val verts = view.moonshineVertices
        for (i in 0 until view.vertexCount) {
            val base = i.toLong() * stride
            val x = verts.get(ValueLayout.JAVA_FLOAT, base)
            val y = verts.get(ValueLayout.JAVA_FLOAT, base + 4L)
            val z = verts.get(ValueLayout.JAVA_FLOAT, base + 8L)
            minX = min(minX, x)
            minY = min(minY, y)
            minZ = min(minZ, z)
            maxX = max(maxX, x)
            maxY = max(maxY, y)
            maxZ = max(maxZ, z)
        }
        return BoundingBox(Vec3(minX, minY, minZ), Vec3(maxX, maxY, maxZ))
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
