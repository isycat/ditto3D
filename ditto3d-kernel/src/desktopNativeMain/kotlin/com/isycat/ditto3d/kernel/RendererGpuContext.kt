@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.kernel

import cnames.structs.DmScene
import com.isycat.ditto3d.kernel.cinterop.DM_UPLOAD_NONE
import com.isycat.ditto3d.kernel.cinterop.DM_UPLOAD_RANGES
import com.isycat.ditto3d.kernel.cinterop.DmDirtyRange
import com.isycat.ditto3d.kernel.cinterop.DmMeshUpload
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_material_count
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_material_hides_backs
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_take_upload
import com.isycat.ditto3d.renderer.Area
import com.isycat.ditto3d.renderer.FrameReader
import com.isycat.ditto3d.renderer.MaterialRun
import com.isycat.ditto3d.renderer.MemoryView
import com.isycat.ditto3d.renderer.MeshChange
import com.isycat.ditto3d.renderer.MeshData
import com.isycat.ditto3d.renderer.PixelTarget
import com.isycat.ditto3d.renderer.Renderer
import com.isycat.ditto3d.renderer.open
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.Pinned
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlin.time.Duration

actual fun createNativeGpuContext(): NativeGpuContext? {
    var context: RendererGpuContext? = null
    val renderer = Renderer.open { context?.refuse(it) } ?: return null
    return RendererGpuContext(renderer).also { context = it }
}

/** Draws with ditto3D-renderer. The kernel keeps the meshes and says what changed in them. */
private class RendererGpuContext(private val renderer: Renderer) : NativeGpuContext {
    private val reader = FrameReader(renderer)

    /** What the renderer has of each mesh, in the kernel's terms. */
    private val meshStates = HashMap<Long, ULong>()
    private val textures = HashMap<Long, TextureState>()
    private val colourTextures = HashSet<Long>()
    private var counted = GpuViewportStats()
    private var before = Sent()
    private var closed = false

    override var refused: String? = null
        private set

    /** Keeps the first [message], because the others follow from it. */
    fun refuse(message: String) {
        if (refused == null) refused = message
    }

    /** What [work] returns, or -1 if the graphics card refused something, now or before. */
    private inline fun unlessRefused(work: () -> Int): Int {
        if (refused != null) return -1
        val done = try {
            work()
        } catch (e: IllegalStateException) {
            // The picture never came back, for example because the GPU was reset.
            refuse(e.message.orEmpty())
            -1
        }
        return if (refused == null) done else -1
    }

    private class TextureState(val width: Int, val height: Int, val revision: Long)

    private inner class Sent {
        val vertices = renderer.sentMeshBytes
        val overlays = renderer.sentOverlayBytes
        val waits = reader.waits
    }

    override val backendName: String get() = renderer.name
    override val copyTime: Duration get() = reader.copyTime
    override val startedFrame: Long get() = reader.started
    override val deliveredFrame: Long get() = reader.delivered

    private fun syncMesh(scene: CPointer<DmScene>, meshId: Long): Unit = memScoped {
        val upload = alloc<DmMeshUpload>()
        if (dm_mesh_take_upload(scene, meshId.toULong(), meshStates[meshId] ?: 0u, upload.ptr) == 0) return@memScoped
        meshStates[meshId] = upload.state
        if (upload.mode != DM_UPLOAD_NONE) send(meshId, upload)
    }

    private fun send(meshId: Long, upload: DmMeshUpload) {
        val vertexCount = upload.vertex_count.toInt()
        val pointer = upload.vertices ?: return removeMesh(meshId)
        val vertices = MemoryView(pointer, vertexCount.toLong() * MeshData.VERTEX_BYTES)
        val changed = upload.vertex_ranges.toRanges(upload.vertex_range_count)
        val partial = upload.mode == DM_UPLOAD_RANGES
        val indices = upload.indices
        val changedIndices = upload.index_ranges.toRanges(upload.index_range_count)
        if (partial && (indices == null || changedIndices.isEmpty())) {
            renderer.updateVertices(meshId, vertices, changed)
        } else {
            val data = MeshData(
                vertices,
                vertexCount,
                MemoryView(indices ?: return removeMesh(meshId), upload.index_count.toLong() * MeshData.INDEX_BYTES),
                upload.index_count.toInt(),
                List(upload.run_count.toInt()) { i ->
                    val run = checkNotNull(upload.runs)[i]
                    MaterialRun(run.slot.toInt(), run.first_index.toInt(), run.index_count.toInt())
                },
            )
            if (partial) renderer.updateMesh(meshId, data, MeshChange(changed, changedIndices)) else renderer.setMesh(meshId, data)
        }
        counted = counted.copy(
            vboPartialUploads = counted.vboPartialUploads + if (partial) 1 else 0,
            vboFullUploads = counted.vboFullUploads + if (partial) 0 else 1,
            iboUploads = counted.iboUploads + if (partial && changedIndices.isEmpty()) 0 else 1,
        )
    }

    private fun CPointer<DmDirtyRange>?.toRanges(count: UInt): List<IntRange> = List(count.toInt()) { i ->
        val range = checkNotNull(this)[i]
        range.start.toInt() until range.start.toInt() + range.count.toInt()
    }

    private fun GpuMeshDrawSpec.toDraw(scene: CPointer<DmScene>) = toDraw(dm_mesh_material_count(scene, meshId.toULong()).toInt()) { slot ->
        dm_mesh_material_hides_backs(scene, meshId.toULong(), slot.toUInt()) != 0u
    }

    override fun removeMesh(meshId: Long) {
        if (meshStates.remove(meshId) != null) renderer.removeMesh(meshId)
    }

    override fun markColourTexture(texKey: Long) {
        if (colourTextures.add(texKey)) forgetTexture(texKey)
    }

    override fun uploadTextureBgra(texKey: Long, width: Int, height: Int, pixelsArgb: IntArray, revision: Long): Boolean {
        if (closed || !isValidUpload(texKey, width, height, pixelsArgb.size)) return false
        if (textures[texKey]?.let { it.width == width && it.height == height && it.revision == revision } == true) return true
        pixelsArgb.usePinned { renderer.setTexture(texKey, width, height, it.view(), texKey in colourTextures) }
        textures[texKey] = TextureState(width, height, revision)
        return true
    }

    override fun uploadTextureRectsBgra(texKey: Long, batch: GpuTextureRectBatch, fullPixelsArgb: IntArray, revision: Long): Boolean {
        if (closed || !batch.fits(texKey, fullPixelsArgb.size)) return batch.rectCount == 0
        val known = textures[texKey]
        if (known?.width != batch.fullWidth || known.height != batch.fullHeight) {
            return uploadTextureBgra(texKey, batch.fullWidth, batch.fullHeight, fullPixelsArgb, revision)
        }
        val areas = List(batch.rectCount) { i ->
            val (x, y, width, height) = batch.rectsXywh.slice(i * RECT_STRIDE until (i + 1) * RECT_STRIDE)
            Area(x, y, width, height)
        }
        fullPixelsArgb.usePinned { renderer.updateTexture(texKey, it.view(), areas) }
        textures[texKey] = TextureState(batch.fullWidth, batch.fullHeight, revision)
        return true
    }

    private fun Pinned<IntArray>.view() = MemoryView(addressOf(0), get().size.toLong() * Int.SIZE_BYTES)

    override fun removeTexture(texKey: Long) {
        forgetTexture(texKey)
        colourTextures.remove(texKey)
    }

    private fun forgetTexture(texKey: Long) {
        if (textures.remove(texKey) != null) renderer.removeTexture(texKey)
    }

    override fun renderFrameToTarget(
        scene: CPointer<DmScene>,
        spec: GpuFrameSpec,
        draws: List<GpuMeshDrawSpec>,
        overlays: GpuOverlayVerts,
        target: NativePixelTarget,
        pipelined: Boolean,
    ): Int {
        val bytes = spec.width.coerceAtLeast(1).toLong() * spec.height.coerceAtLeast(1) * BYTES_PER_PIXEL
        if (closed || target.capacityBytes < bytes) return -1
        return unlessRefused {
            for (draw in draws) syncMesh(scene, draw.meshId)
            val frame = spec.toFrame()
            val shown = draws.map { it.toDraw(scene) }
            val pixels = target.pixels()
            val delivered = if (pipelined) {
                reader.renderPipelined(frame, shown, overlays.toOverlays(), pixels)
            } else {
                reader.render(frame, shown, overlays.toOverlays(), pixels)
                true
            }
            counted = counted.copy(framesSubmitted = counted.framesSubmitted + 1)
            count(delivered, bytes)
        }
    }

    override fun flushReadbackToTarget(target: NativePixelTarget): Int = take(target, reader::flush)

    override fun takeReadyFrameToTarget(target: NativePixelTarget): Int = take(target, reader::takeReady)

    private fun take(target: NativePixelTarget, from: (PixelTarget) -> Boolean): Int = when {
        closed || target.capacityBytes <= 0 -> 0
        else -> unlessRefused { count(from(target.pixels()), target.capacityBytes.toLong()) }
    }

    /** Returns how many of [bytes] were delivered. */
    private fun count(delivered: Boolean, bytes: Long): Int {
        if (!delivered) return 0
        counted = counted.copy(framesReadBack = counted.framesReadBack + 1)
        return bytes.toInt()
    }

    private fun NativePixelTarget.pixels() = PixelTarget(pointer, capacityBytes.toLong())

    override fun stats(): GpuViewportStats = counted.copy(
        blockingWaitCount = reader.waits - before.waits,
        vboBytesUploaded = renderer.sentMeshBytes - before.vertices,
        overlayUploadBytes = renderer.sentOverlayBytes - before.overlays,
    )

    override fun resetStats() {
        counted = GpuViewportStats()
        before = Sent()
    }

    override fun close() {
        if (closed) return
        closed = true
        reader.close()
        renderer.close()
    }

    private companion object {
        const val BYTES_PER_PIXEL = 4
        const val RECT_STRIDE = 4
    }
}
