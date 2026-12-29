package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneGpuViewport
import com.isycat.ditto3d.kernel.GpuCameraBasis
import com.isycat.ditto3d.kernel.GpuCameraFrame
import com.isycat.ditto3d.kernel.GpuFrameSpec
import com.isycat.ditto3d.kernel.GpuGridFrame
import com.isycat.ditto3d.kernel.GpuMaterialSlotSpec
import com.isycat.ditto3d.kernel.GpuMeshDrawSpec
import com.isycat.ditto3d.kernel.GpuOverlayGenerations
import com.isycat.ditto3d.kernel.GpuOverlayVerts
import com.isycat.ditto3d.kernel.GpuPaletteFrame
import com.isycat.ditto3d.kernel.GpuRenderFlags
import com.isycat.ditto3d.kernel.GpuTextureRectBatch
import com.isycat.ditto3d.kernel.GpuViewportStats
import com.isycat.ditto3d.kernel.flushReadbackToAddress
import com.isycat.ditto3d.kernel.stats
import com.isycat.ditto3d.kernel.uploadTextureRectsBgra
import com.isycat.ditto3d.kernel.uploadTextureRectsBgraSegment
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.util.concurrent.locks.ReentrantLock

/**
 * The Vulkan (Windows/Linux) and Metal (macOS) 3D viewport renderer behind the JVM tests,
 * powered directly by `dittomesh-gpu` (`wgpu`).
 *
 * - Reads geometry zero-copy straight from [DittoScene] inside Rust (incremental dirty-range VBOs)
 * - Uploads painted textures zero-copy from off-heap `Texture2D.nativePixels` via dirty sub-rects
 * - Renders directly into a recycled 3-slot Skia `Bitmap` ring (`BGRA_8888`, zero per-frame alloc)
 * - Caches edit-mode wireframe, selection, and vertex dot batches across camera-only orbits
 */
class VulkanViewportRenderer(private val scene: DittoScene) : AutoCloseable {
    private class RingSlot(val index: Int, val bitmap: Bitmap, val composeBitmap: ImageBitmap, val pixelAddr: Long, val byteLen: Int)

    private var gpu: DittoSceneGpuViewport? = null
    private var initialized: Boolean = false
    private var pixelBuffer: ByteArray = ByteArray(0)
    private val resources = GpuResourceTracker()

    private val ring = arrayOfNulls<RingSlot>(RING_SIZE)
    private var ringWidth: Int = 0
    private var ringHeight: Int = 0
    private var smoothedGpuMs: Double = 0.0

    private var cachedDepthLinesKey: Long = Long.MIN_VALUE
    private var cachedDepthLines: FloatArray = EMPTY_FLOATS
    private var cachedDepthTrisKey: Long = Long.MIN_VALUE
    private var cachedDepthTris: FloatArray = EMPTY_FLOATS
    private var cachedDepthPointsKey: Long = Long.MIN_VALUE
    private var cachedDepthPoints: FloatArray = EMPTY_FLOATS
    private var cachedOverlayPointsKey: Long = Long.MIN_VALUE
    private var cachedOverlayPoints: FloatArray = EMPTY_FLOATS
    var overlayRebuildCount: Long = 0L
        private set

    val backendName: String get() = ensureGpu()?.backendName ?: "Unavailable"

    val isAvailable: Boolean get() = ensureGpu() != null

    fun stats(): GpuViewportStats = ensureGpu()?.stats() ?: GpuViewportStats()

    fun resetStats() {
        ensureGpu()?.stats(reset = true)
        overlayRebuildCount = 0L
    }

    private fun ensureGpu(): DittoSceneGpuViewport? {
        if (!initialized) {
            initialized = true
            gpu = scene.gpu.createViewport()
        }
        return gpu
    }

    fun renderToImageBitmap(req: ViewportRenderRequest, syncLock: ReentrantLock? = null, overlays: GpuOverlayVerts? = null): ImageBitmap? {
        val ctx = ensureGpu() ?: return null
        val w = req.width.coerceAtLeast(1)
        val h = req.height.coerceAtLeast(1)
        val needed = w * h * BYTES_PER_PIXEL
        if (pixelBuffer.size < needed) pixelBuffer = ByteArray(needed)

        val spec = buildFrameSpec(req, w, h)
        val written = renderLocked(ctx, req, syncLock, overlays) { draws, ov ->
            ctx.renderFrame(spec, draws, ov, pixelBuffer)
        }
        if (written < needed) return null

        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        val bytes = if (pixelBuffer.size == needed) pixelBuffer.copyOf() else pixelBuffer.copyOf(needed)
        return Image.makeRaster(info, bytes, w * BYTES_PER_PIXEL).toComposeImageBitmap()
    }

    /**
     * Renders straight into [bridge]'s zero-allocation 3-slot Skia [Bitmap] ring via Vulkan/Metal,
     * publishing honest GPU frame timing and adapter name to the viewport HUD.
     */
    fun renderToBridge(
        req: ViewportRenderRequest,
        bridge: DirectViewportBridge,
        syncLock: ReentrantLock? = null,
        asyncReadback: Boolean = false,
    ): Boolean {
        val ctx = ensureGpu() ?: return false
        val w = req.width.coerceAtLeast(1)
        val h = req.height.coerceAtLeast(1)
        ensureRing(w, h, bridge)
        val slot = pickFreeSlot(bridge) ?: return false

        val spec = buildFrameSpec(req, w, h)
        val startNs = System.nanoTime()
        val written = renderLocked(ctx, req, syncLock, explicitOverlays = null) { draws, ov ->
            ctx.renderFrameToAddress(spec, draws, ov, slot.pixelAddr, slot.byteLen, pipelined = asyncReadback)
        }
        if (written < slot.byteLen) return asyncReadback && written == 0

        val elapsedMs = (System.nanoTime() - startNs) / NANOS_PER_MS
        smoothedGpuMs = if (smoothedGpuMs <= 0.0) elapsedMs else smoothedGpuMs * EMA_KEEP + elapsedMs * EMA_NEW
        bridge.gpuRendererName = ctx.backendName
        bridge.lastVulkanGpuMs = smoothedGpuMs
        slot.bitmap.notifyPixelsChanged()
        bridge.publishFrame(slot.composeBitmap, slot.index)
        return true
    }

    /** Flushes any in-flight pipelined staging slot into [bridge]'s next free Skia ring slot. */
    fun flushPendingToBridge(bridge: DirectViewportBridge): Boolean {
        val ctx = gpu ?: return false
        if (ringWidth <= 0 || ringHeight <= 0) return false
        val slot = pickFreeSlot(bridge) ?: return false
        val written = ctx.flushReadbackToAddress(slot.pixelAddr, slot.byteLen)
        if (written < slot.byteLen) return false
        slot.bitmap.notifyPixelsChanged()
        bridge.publishFrame(slot.composeBitmap, slot.index)
        return true
    }

    private fun pickFreeSlot(bridge: DirectViewportBridge): RingSlot? {
        val drawing = bridge.drawingSlot.get()
        val published = bridge.publishedSlot.get()
        val slotIdx = (0 until RING_SIZE).firstOrNull { it != drawing && it != published } ?: 0
        return ring[slotIdx]
    }

    private fun renderLocked(
        ctx: DittoSceneGpuViewport,
        req: ViewportRenderRequest,
        syncLock: ReentrantLock?,
        explicitOverlays: GpuOverlayVerts?,
        execute: (List<GpuMeshDrawSpec>, GpuOverlayVerts) -> Int,
    ): Int {
        syncLock?.lock()
        return try {
            val current = req.copy(meshes = req.meshes.readAgain())
            val draws = buildMeshDraws(ctx, current)
            val overlays = explicitOverlays ?: buildOverlays(current)
            execute(draws, overlays)
        } finally {
            syncLock?.unlock()
        }
    }

    /**
     * The views point into the kernel's memory, which any edit since the request was made may have moved or freed. So they
     * are read again here, where the kernel is locked. Meshes that are gone are left out.
     */
    private fun List<RenderMeshInput>.readAgain(): List<RenderMeshInput> {
        val alive = scene.meshIds().toHashSet()
        return filter { it.id in alive }.map { mesh ->
            val surface = scene.surface.syncSurfaceRenderView(mesh.id)
            val faces = mesh.triToFace?.let { scene.surface.triToFace(mesh.id) }
            mesh.copy(
                surfaceView = surface,
                overlayView = mesh.overlayView?.let { scene.views.syncEditOverlay(mesh.id) },
                overlayRenderView = mesh.overlayRenderView?.let { scene.views.syncRenderView(mesh.id) },
                triToFace = faces?.triToFace,
                triToFaceCount = faces?.count ?: 0,
            )
        }
    }

    private fun buildMeshDraws(ctx: DittoSceneGpuViewport, req: ViewportRenderRequest): List<GpuMeshDrawSpec> {
        val showOutline = !req.inSubEdit && req.shading != ShadingMode.Wireframe
        val opacity = if (req.shading == ShadingMode.XRay) XRAY_OPACITY else 1f
        resources.beginFrame()
        // Selected meshes come last, so they show where another mesh has the same surface.
        val draws = req.meshes.sortedBy { it.selected }.map { mesh ->
            resources.markMeshActive(mesh.id)
            val slots = mesh.materialTextures.map { pbr ->
                GpuMaterialSlotSpec(
                    baseTexKey = syncTexture(ctx, pbr.baseColor, colour = true),
                    aormTexKey = syncTexture(ctx, pbr.aorm),
                    emissiveTexKey = syncTexture(ctx, pbr.emissive, colour = true),
                    normalTexKey = if (req.showMaterialBumps) syncTexture(ctx, pbr.normal) else 0L,
                    openPbrTexKey = syncTexture(ctx, pbr.openPbr),
                    udimCols = pbr.udimCols.coerceAtLeast(1),
                    udimRows = pbr.udimRows.coerceAtLeast(1),
                    hasGlowStrength = pbr.hasGlowStrength,
                )
            }
            GpuMeshDrawSpec(
                meshId = mesh.id,
                selected = showOutline && mesh.selected,
                opacity = opacity,
                slots = slots,
            )
        }
        resources.evictUnused(onRemoveTexture = ctx::removeTexture, onRemoveMesh = ctx::removeMesh)
        return draws
    }

    private fun syncTexture(ctx: DittoSceneGpuViewport, tex: Texture2D?, colour: Boolean = false): Long {
        if (tex == null || tex.width <= 0 || tex.height <= 0) return 0L
        return resources.resolveTextureKey(tex) { key, _, isSameSize ->
            if (colour && !isSameSize) ctx.markColourTexture(key)
            val (rev, dirtyRects) = tex.consumeRevisionAndDirtyRects()
            val nativeSeg = tex.nativePixels
            val uploaded = when {
                isSameSize && dirtyRects != null && dirtyRects.size >= RECT_STRIDE ->
                    uploadSubRects(ctx, key, tex, dirtyRects, rev)
                nativeSeg != null -> ctx.uploadTextureBgraSegment(key, tex.width, tex.height, nativeSeg, rev)
                else -> ctx.uploadTextureBgra(key, tex.width, tex.height, tex.pixels, rev)
            }
            rev.takeIf { uploaded }
        }
    }

    private fun uploadSubRects(ctx: DittoSceneGpuViewport, key: Long, tex: Texture2D, dirtyRects: IntArray, rev: Long): Boolean {
        val batch = GpuTextureRectBatch(tex.width, tex.height, dirtyRects, dirtyRects.size / RECT_STRIDE)
        val nativeSeg = tex.nativePixels
        return if (nativeSeg != null) {
            ctx.uploadTextureRectsBgraSegment(key, batch, nativeSeg, rev)
        } else {
            ctx.uploadTextureRectsBgra(key, batch, tex.pixels, rev)
        }
    }

    private fun buildOverlays(req: ViewportRenderRequest): GpuOverlayVerts {
        val drawWire = req.shading == ShadingMode.Wireframe || req.wireframe > 0f || req.inSubEdit
        val onSolid = req.shading != ShadingMode.Wireframe
        val depthLines = resolveDepthLines(req, drawWire, onSolid)
        val depthTris = resolveSelectedFaces(req)
        val depthPoints = resolveIdlePoints(req)
        val overlayPoints = resolveSelectedPoints(req)
        val symPlanes = if (req.symmetryOverlay != null) GpuSymmetryPlaneBatch.buildTriangles(req.symmetryOverlay) else EMPTY_FLOATS
        val fgCursor = if (req.sculptCursor != null) brushCursorVertices(req.sculptCursor) else EMPTY_FLOATS
        val overlayLines = concatFloats(fgCursor, GpuSceneExtrasOverlayBatch.build(req.constructionOverlays))
        val gens = GpuOverlayGenerations(
            depthLines = if (depthLines.isNotEmpty()) nonZeroGen(cachedDepthLinesKey) else 0L,
            depthPoints = if (depthPoints.isNotEmpty()) nonZeroGen(cachedDepthPointsKey) else 0L,
            overlayPoints = if (overlayPoints.isNotEmpty()) nonZeroGen(cachedOverlayPointsKey) else 0L,
            depthTris = if (depthTris.isNotEmpty()) nonZeroGen(cachedDepthTrisKey) else 0L,
        )
        return GpuOverlayVerts(
            depthLineVerts = depthLines,
            overlayLineVerts = overlayLines,
            depthPointVerts = depthPoints,
            overlayPointVerts = overlayPoints,
            symPlaneVerts = symPlanes,
            depthTriVerts = depthTris,
            generations = gens,
        )
    }

    private fun nonZeroGen(key: Long): Long = if (key == 0L) 1L else key

    private fun resolveDepthLines(req: ViewportRenderRequest, drawWire: Boolean, onSolid: Boolean): FloatArray {
        if (!drawWire && !req.inSubEdit && req.planeCuts.isEmpty()) return EMPTY_FLOATS
        val flags = (if (drawWire) 1L else 0L) * 4L + (if (onSolid) 2L else 0L) + if (req.inSubEdit) 1L else 0L
        val share = if (req.inSubEdit || req.shading == ShadingMode.Wireframe) 1f else req.wireframe
        val key = overlayKey(req.meshes, (flags * CACHE_PRIME + req.planeCuts.hashCode()) * CACHE_PRIME + share.toRawBits())
        if (key == cachedDepthLinesKey) return cachedDepthLines
        val wire = if (drawWire) {
            GpuOverlayBatch.buildWireframeLines(req.meshes, onSolidMesh = onSolid, showSelectedEdges = req.inSubEdit, share = share)
        } else {
            EMPTY_FLOATS
        }
        val seams = if (req.inSubEdit) GpuOverlayBatch.buildUvSeamEdges(req.meshes) else EMPTY_FLOATS
        val selEdges = if (req.inSubEdit) GpuOverlayBatch.buildSelectedEdges(req.meshes) else EMPTY_FLOATS
        val cuts = if (req.planeCuts.isEmpty()) EMPTY_FLOATS else GpuOverlayBatch.buildCuts(req.meshes, req.planeCuts)
        cachedDepthLines = concatFloats(wire, seams, selEdges, cuts)
        cachedDepthLinesKey = key
        overlayRebuildCount++
        return cachedDepthLines
    }

    private fun resolveSelectedFaces(req: ViewportRenderRequest): FloatArray {
        if (!req.inSubEdit) return EMPTY_FLOATS
        val key = overlayKey(req.meshes, KEY_TAG_FACES)
        if (key == cachedDepthTrisKey) return cachedDepthTris
        cachedDepthTris = GpuOverlayBatch.buildSelectedFaces(req.meshes)
        cachedDepthTrisKey = key
        overlayRebuildCount++
        return cachedDepthTris
    }

    private fun resolveIdlePoints(req: ViewportRenderRequest): FloatArray {
        if (!req.inSubEdit || req.editContext != EditContext.Vertex) return EMPTY_FLOATS
        val onSolid = req.shading != ShadingMode.Wireframe
        val key = overlayKey(req.meshes, if (onSolid) KEY_TAG_IDLE_PTS else KEY_TAG_IDLE_PTS_VOID)
        if (key == cachedDepthPointsKey) return cachedDepthPoints
        cachedDepthPoints = GpuOverlayBatch.buildIdleVertexPoints(req.meshes, req.editContext, onSolid)
        cachedDepthPointsKey = key
        overlayRebuildCount++
        return cachedDepthPoints
    }

    private fun resolveSelectedPoints(req: ViewportRenderRequest): FloatArray {
        if (!req.inSubEdit) return EMPTY_FLOATS
        val key = overlayKey(req.meshes, KEY_TAG_SEL_PTS)
        if (key == cachedOverlayPointsKey) return cachedOverlayPoints
        cachedOverlayPoints = GpuOverlayBatch.buildSelectedVertexPoints(req.meshes)
        cachedOverlayPointsKey = key
        overlayRebuildCount++
        return cachedOverlayPoints
    }

    private fun overlayKey(meshes: List<RenderMeshInput>, tag: Long): Long {
        var key = CACHE_SEED * CACHE_PRIME + tag
        for (m in meshes) {
            val g = m.surfaceView.generations
            val ov = m.overlayView
            val rv = m.overlayRenderView
            key = key * CACHE_PRIME + m.id
            key = key * CACHE_PRIME + g.geometry
            key = key * CACHE_PRIME + g.topology
            key = key * CACHE_PRIME + g.attribute
            key = key * CACHE_PRIME + if (m.selected) 1L else 0L
            key = key * CACHE_PRIME + (rv?.vertexCount ?: -1)
            key = key * CACHE_PRIME + (ov?.edges?.edgeCount ?: -1)
            key = key * CACHE_PRIME + (ov?.selection?.vertSelectWordCount ?: -1)
            key = key * CACHE_PRIME + (ov?.selection?.faceSelectWordCount ?: -1)
            key = key * CACHE_PRIME + m.triToFaceCount
        }
        return key
    }

    private fun concatFloats(vararg arrays: FloatArray): FloatArray {
        var total = 0
        var nonEmpty: FloatArray? = null
        var nonEmptyCount = 0
        for (arr in arrays) {
            if (arr.isNotEmpty()) {
                total += arr.size
                nonEmpty = arr
                nonEmptyCount++
            }
        }
        if (nonEmptyCount == 0) return EMPTY_FLOATS
        if (nonEmptyCount == 1) return requireNotNull(nonEmpty)
        val out = FloatArray(total)
        var offset = 0
        for (arr in arrays) {
            if (arr.isNotEmpty()) {
                arr.copyInto(out, offset)
                offset += arr.size
            }
        }
        return out
    }

    private fun ensureRing(w: Int, h: Int, bridge: DirectViewportBridge) {
        if (ringWidth == w && ringHeight == h && ring[0] != null) return
        bridge.clearUnderLock(::closeRing)
        val byteLen = w * h * BYTES_PER_PIXEL
        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        for (i in 0 until RING_SIZE) {
            val bmp = Bitmap()
            bmp.allocPixels(info)
            val pixmap = bmp.peekPixels() ?: error("Skia Bitmap peekPixels returned null for ${w}x$h")
            val addr = pixmap.addr
            pixmap.close()
            ring[i] = RingSlot(i, bmp, bmp.asComposeImageBitmap(), addr, byteLen)
        }
        ringWidth = w
        ringHeight = h
    }

    private fun closeRing() {
        for (i in 0 until RING_SIZE) {
            ring[i]?.bitmap?.close()
            ring[i] = null
        }
        ringWidth = 0
        ringHeight = 0
    }

    private fun buildFrameSpec(req: ViewportRenderRequest, w: Int, h: Int): GpuFrameSpec {
        val cam = req.camera
        val aspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
        val vp = cam.viewProjectionMatrix(aspect)
        val eye = cam.eye
        val facing = cam.facing()
        val right = cam.right()
        val up = cam.up()
        val grid = GroundGrid(cam, w, h, req.grid.pixelsPerDp)
        val colors = Ditto3dTheme.colors
        val win = colors.window
        val accent = colors.accent
        val line = req.grid.line
        val axisX = req.grid.axisX
        val axisZ = req.grid.axisZ
        return GpuFrameSpec(
            width = w,
            height = h,
            camera = GpuCameraFrame(
                viewProj = vp,
                pos = floatArrayOf(eye.x, eye.y, eye.z),
                basis = GpuCameraBasis(
                    viewDir = floatArrayOf(facing.x, facing.y, facing.z),
                    right = floatArrayOf(right.x, right.y, right.z),
                    up = floatArrayOf(up.x, up.y, up.z),
                ),
                distance = cam.distance,
                ortho = cam.isOrthographic,
            ),
            grid = GpuGridFrame(
                minorStep = grid.minorStep,
                fadeRadius = grid.reach,
                halfSize = floatArrayOf(grid.halfW, grid.halfH),
                centerXz = floatArrayOf(grid.centerX, grid.centerZ),
            ),
            palette = GpuPaletteFrame(
                topColor = floatArrayOf(win.red, win.green, win.blue, 1f),
                bottomColor = floatArrayOf(win.red, win.green, win.blue, 1f),
                outlineColor = floatArrayOf(accent.red, accent.green, accent.blue, 1f),
                gridLineColor = floatArrayOf(line.red, line.green, line.blue, line.alpha),
                gridAxisXColor = floatArrayOf(axisX.red, axisX.green, axisX.blue, axisX.alpha),
                gridAxisZColor = floatArrayOf(axisZ.red, axisZ.green, axisZ.blue, axisZ.alpha),
            ),
            flags = GpuRenderFlags(
                shadingMode = packShadingAndDisplacement(req.shading.ordinal, req.heightDisplacementScale),
                channelSolo = req.channelSolo.ordinal,
                showGrid = req.showGrid,
                bloom = req.bloom,
            ),
        )
    }

    fun close(bridge: DirectViewportBridge?) {
        if (bridge != null) {
            bridge.clearUnderLock(::closeRing)
        } else {
            closeRing()
        }
        gpu?.close()
        gpu = null
        resources.clear()
    }

    override fun close() = close(bridge = null)

    private companion object {
        val EMPTY_FLOATS = FloatArray(0)
        const val BYTES_PER_PIXEL = 4
        const val RING_SIZE = 3
        const val RECT_STRIDE = 4
        const val XRAY_OPACITY = 0.55f
        const val NANOS_PER_MS = 1_000_000.0
        const val EMA_KEEP = 0.85
        const val EMA_NEW = 0.15
        const val CACHE_SEED = 17L
        const val CACHE_PRIME = 31L
        const val KEY_TAG_FACES = 11L
        const val KEY_TAG_IDLE_PTS = 13L
        const val KEY_TAG_SEL_PTS = 19L
        const val KEY_TAG_IDLE_PTS_VOID = 23L
    }
}
