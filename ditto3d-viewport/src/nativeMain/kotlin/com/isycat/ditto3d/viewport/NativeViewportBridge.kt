@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cnames.structs.DmScene
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.kernel.GpuCameraBasis
import com.isycat.ditto3d.kernel.GpuCameraFrame
import com.isycat.ditto3d.kernel.GpuFrameSpec
import com.isycat.ditto3d.kernel.GpuGridFrame
import com.isycat.ditto3d.kernel.GpuMaterialSlotSpec
import com.isycat.ditto3d.kernel.GpuMeshDrawSpec
import com.isycat.ditto3d.kernel.GpuOverlayVerts
import com.isycat.ditto3d.kernel.GpuPaletteFrame
import com.isycat.ditto3d.kernel.GpuRenderFlags
import com.isycat.ditto3d.kernel.GpuTextureRect
import com.isycat.ditto3d.kernel.GpuViewportStats
import com.isycat.ditto3d.kernel.NativeGpuContext
import com.isycat.ditto3d.kernel.NativePixelTarget
import kotlinx.cinterop.COpaque
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.interpretCPointer
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.DurationUnit
import kotlin.time.TimeSource

data class NativeMeshDrawRequest(
    val id: Long,
    val selected: Boolean = false,
    val opacity: Float = 1f,
    val materialTextures: List<PbrTextureSet> = emptyList(),
)

data class NativeViewportShading(
    val shading: ShadingMode = ShadingMode.StudioPbr,
    val showGrid: Boolean = true,
    val showWireframeOverlay: Boolean = false,
    val channelSolo: PbrChannelSolo = PbrChannelSolo.Lit,
    val showMaterialBumps: Boolean = true,
    val bloom: Boolean = true,
    val heightDisplacementScale: Float = 0f,
)

data class NativeViewportOverlays(
    val editContext: EditContext = EditContext.Scene,
    val inSubEdit: Boolean = false,
    val sculptCursor: SculptCursorState? = null,
    val symmetryOverlay: SymmetryPlaneOverlay? = null,
    val constructionOverlays: List<ConstructionOverlayItem> = emptyList(),
    val boneSegments: List<BoneOverlaySegment> = emptyList(),
)

data class NativeViewportRenderRequest(
    val width: Int,
    val height: Int,
    val camera: OrbitCamera,
    val meshes: List<NativeMeshDrawRequest>,
    val style: NativeViewportShading = NativeViewportShading(),
    val sceneOverlays: NativeViewportOverlays = NativeViewportOverlays(),
) {
    var measureOverlay: MeasureOverlayData? = null
    var explicitOverlays: GpuOverlayVerts? = null
}

/**
 * Hardware Vulkan (Windows/Linux) + Metal (macOS) [ViewportPresentation] for Kotlin/Native desktop.
 *
 * Uses `NativeGpuContext` (`dittomesh-gpu` via `wgpu`, statically linked in `libdittomesh.a`) with
 * a recycled 3-slot Skia `Bitmap` ring (`BGRA_8888`, zero per-frame allocation), generation-keyed
 * edit overlay caching, honest GPU frame timing HUD, and draw-phase-only 3D brush cursor rendering.
 */
class NativeViewportBridge(private val onKernelError: ((String) -> Unit)? = null) :
    ViewportPresentation,
    AutoCloseable {
    private class RingSlot(val bitmap: Bitmap, val composeBitmap: ImageBitmap, val target: NativePixelTarget)

    private var gpu: NativeGpuContext? = null
    private var gpuInitialized: Boolean = false
    private var lastReportedError: String? = null
    private val ring = arrayOfNulls<RingSlot>(RING_SIZE)
    private var ringWidth: Int = 0
    private var ringHeight: Int = 0
    private var ringCursor: Int = 0
    private var currentBitmap: ImageBitmap? = null
    private val overlayCache = NativeOverlayCache()
    private val frameTick = mutableLongStateOf(0L)
    private val cursorTick = mutableLongStateOf(0L)
    private val hudState = mutableStateOf("")
    private val resources = GpuResourceTracker()
    private var brushCursor: SculptCursorState? = null
    private val ringPath: Path by lazy { Path() }
    private var smoothedGpuMs: Double = 0.0
    private var fpsWindowStart = TimeSource.Monotonic.markNow()
    private var fpsFrameCount: Int = 0
    private var measuredFps: Int = 0
    private var hudInitialized: Boolean = false

    init {
        // Compose 1.13 requires Skia graphics registration before Path/ImageBitmap creation outside a window.
        registerSkikoComposeImplementation()
    }

    override val hudText: String get() = hudState.value
    val hasFrame: Boolean get() = currentBitmap != null
    val backendName: String get() = ensureGpu()?.backendName ?: "Unavailable"
    val overlayRebuildCount: Long get() = overlayCache.rebuildCount

    fun stats(): GpuViewportStats = ensureGpu()?.stats() ?: GpuViewportStats()

    fun resetStats() {
        ensureGpu()?.resetStats()
        overlayCache.rebuildCount = 0L
    }

    private fun ensureGpu(): NativeGpuContext? {
        if (!gpuInitialized) {
            gpuInitialized = true
            gpu = NativeGpuContext.create()
            gpu?.let { hudState.value = it.backendName }
        }
        return gpu
    }

    fun updateBrushCursor(cursor: SculptCursorState?) {
        if (brushCursor == cursor) return
        brushCursor = cursor
        cursorTick.longValue = cursorTick.longValue + 1L
    }

    fun render(scene: CPointer<DmScene>, request: NativeViewportRenderRequest, asyncReadback: Boolean = false): ImageBitmap? {
        val ctx = ensureGpu() ?: return null
        val w = request.width.coerceAtLeast(1)
        val h = request.height.coerceAtLeast(1)
        val neededBytes = w * h * BYTES_PER_PIXEL
        ensureRing(w, h)
        val slot = requireNotNull(ring[ringCursor])

        val showOutline = !request.sceneOverlays.inSubEdit && request.style.shading != ShadingMode.Wireframe
        resources.beginFrame()
        val draws = request.meshes.map { mesh ->
            resources.markMeshActive(mesh.id)
            val slots = mesh.materialTextures.map { pbr ->
                GpuMaterialSlotSpec(
                    baseTexKey = syncTexture(ctx, pbr.baseColor),
                    aormTexKey = syncTexture(ctx, pbr.aorm),
                    emissiveTexKey = syncTexture(ctx, pbr.emissive),
                    normalTexKey = if (request.style.showMaterialBumps) syncTexture(ctx, pbr.normal) else 0L,
                    openPbrTexKey = syncTexture(ctx, pbr.openPbr),
                    udimCols = pbr.udimCols.coerceAtLeast(1),
                    udimRows = pbr.udimRows.coerceAtLeast(1),
                )
            }
            GpuMeshDrawSpec(
                meshId = mesh.id,
                selected = showOutline && mesh.selected,
                opacity = mesh.opacity,
                slots = slots,
            )
        }
        resources.evictUnused(onRemoveTexture = ctx::removeTexture, onRemoveMesh = ctx::removeMesh)

        val spec = buildFrameSpec(request, w, h)
        val overlays = request.explicitOverlays ?: NativeOverlayBatch.build(scene, request, overlayCache)
        val renderStart = TimeSource.Monotonic.markNow()
        val written = ctx.renderFrameToTarget(scene, spec, draws, overlays, slot.target, pipelined = asyncReadback)
        if (written < 0) {
            reportKernelError("Viewport render failed")
            return null
        }
        lastReportedError = null
        if (written < neededBytes) return if (asyncReadback && written == 0) currentBitmap else null
        val gpuMs = renderStart.elapsedNow().toDouble(DurationUnit.MILLISECONDS)
        return publishSlot(slot, ctx.backendName, gpuMs)
    }

    /** Drains any in-flight pipelined staging slot into the next free Skia ring slot. */
    fun flushPending(): ImageBitmap? {
        val ctx = gpu ?: return null
        val slot = ring[ringCursor] ?: return null
        val neededBytes = ringWidth * ringHeight * BYTES_PER_PIXEL
        val written = if (neededBytes > 0) ctx.flushReadbackToTarget(slot.target) else 0
        if (written < 0) reportKernelError("Viewport flush failed")
        return if (neededBytes > 0 && written >= neededBytes) publishSlot(slot, ctx.backendName, gpuMs = null) else null
    }

    private fun reportKernelError(fallback: String) {
        val detail = NativeSceneActor.readLastError().ifBlank { fallback }
        if (detail != lastReportedError) {
            lastReportedError = detail
            onKernelError?.invoke(detail)
        }
    }

    private fun publishSlot(slot: RingSlot, backend: String, gpuMs: Double?): ImageBitmap {
        ringCursor = (ringCursor + 1) % RING_SIZE
        slot.bitmap.notifyPixelsChanged()
        currentBitmap = slot.composeBitmap
        val nextHud = if (gpuMs != null) recordFrameTiming(backend, gpuMs) else null
        Snapshot.withMutableSnapshot {
            if (nextHud != null) hudState.value = nextHud
            frameTick.longValue = frameTick.longValue + 1L
        }
        return slot.composeBitmap
    }

    @Composable
    override fun Present(fallbackBitmap: ImageBitmap?, cameraProvider: () -> OrbitCamera, modifier: Modifier) {
        Canvas(modifier) {
            frameTick.longValue
            cursorTick.longValue
            val bmp = currentBitmap ?: fallbackBitmap
            val dstW = size.width.toInt().coerceAtLeast(1)
            val dstH = size.height.toInt().coerceAtLeast(1)
            if (bmp != null) {
                if (bmp.width == dstW && bmp.height == dstH) {
                    drawImage(bmp)
                } else {
                    drawImage(bmp, dstOffset = IntOffset.Zero, dstSize = IntSize(dstW, dstH))
                }
            }
            brushCursor?.let { drawBrushRing3d(it, cameraProvider(), dstW, dstH) }
        }
    }

    private fun ensureRing(w: Int, h: Int) {
        if (ringWidth == w && ringHeight == h && ring[0] != null) return
        closeRing()
        val byteLen = w * h * BYTES_PER_PIXEL
        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        for (i in 0 until RING_SIZE) {
            val bmp = Bitmap()
            bmp.allocPixels(info)
            val pixmap = bmp.peekPixels() ?: error("Skia Bitmap peekPixels returned null for ${w}x$h")
            check(pixmap.rowBytes == w * BYTES_PER_PIXEL) {
                "Unexpected Skia rowBytes ${pixmap.rowBytes} for ${w}x$h BGRA_8888"
            }
            val ptr = interpretCPointer<COpaque>(pixmap.addr)
                ?: error("Skia Bitmap pixmap addr is null for ${w}x$h")
            pixmap.close()
            ring[i] = RingSlot(bmp, bmp.asComposeImageBitmap(), NativePixelTarget(ptr, byteLen))
        }
        ringWidth = w
        ringHeight = h
        ringCursor = 0
    }

    private fun closeRing() {
        currentBitmap = null
        for (i in 0 until RING_SIZE) {
            ring[i]?.bitmap?.close()
            ring[i] = null
        }
        ringWidth = 0
        ringHeight = 0
        ringCursor = 0
    }

    private fun recordFrameTiming(backend: String, gpuMs: Double): String? {
        smoothedGpuMs = if (smoothedGpuMs <= 0.0) gpuMs else smoothedGpuMs * EMA_KEEP + gpuMs * EMA_NEW
        fpsFrameCount++
        val elapsedMs = fpsWindowStart.elapsedNow().toDouble(DurationUnit.MILLISECONDS)
        val windowRolled = elapsedMs >= FPS_WINDOW_MS
        if (windowRolled) {
            measuredFps = ((fpsFrameCount * MS_PER_SEC) / elapsedMs).roundToInt()
            fpsFrameCount = 0
            fpsWindowStart = TimeSource.Monotonic.markNow()
        }
        if (!windowRolled && hudInitialized) return null
        hudInitialized = true
        val tenths = (smoothedGpuMs * TENTHS_SCALE).roundToInt()
        val msLabel = "${tenths / TENTHS_DIV}.${tenths % TENTHS_DIV} ms GPU"
        return if (measuredFps > 0) "$measuredFps FPS · $msLabel · $backend" else "$msLabel · $backend"
    }

    private fun syncTexture(ctx: NativeGpuContext, tex: Texture2D?): Long {
        if (tex == null || tex.width <= 0 || tex.height <= 0) return 0L
        return resources.resolveTextureKey(tex) { key, _, sameSize ->
            val (rev, dirtyRects) = tex.consumeRevisionAndDirtyRects()
            val uploaded = if (sameSize && dirtyRects != null && dirtyRects.size >= RECT_STRIDE) {
                var ok = true
                var idx = 0
                while (idx + RECT_H_IDX < dirtyRects.size) {
                    val rect = GpuTextureRect(
                        fullWidth = tex.width,
                        fullHeight = tex.height,
                        x = dirtyRects[idx],
                        y = dirtyRects[idx + 1],
                        rw = dirtyRects[idx + 2],
                        rh = dirtyRects[idx + RECT_H_IDX],
                    )
                    if (!ctx.uploadTextureRectBgra(key, rect, tex.pixels, rev)) {
                        ok = false
                        break
                    }
                    idx += RECT_STRIDE
                }
                ok
            } else {
                ctx.uploadTextureBgra(key, tex.width, tex.height, tex.pixels, rev)
            }
            rev.takeIf { uploaded }
        }
    }

    private fun buildFrameSpec(req: NativeViewportRenderRequest, w: Int, h: Int): GpuFrameSpec {
        val cam = req.camera
        val aspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
        val vp = cam.viewProjectionMatrix(aspect)
        val eye = cam.eye
        val facing = cam.facing()
        val right = cam.right()
        val up = cam.up()
        val grid = GroundGrid(cam, w, h)
        val colors = Ditto3dTheme.colors
        val win = colors.window
        val accent = colors.accent
        val line = colors.textSecondary
        val axisX = colors.axisX
        val axisZ = colors.axisZ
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
                fadeRadius = grid.fadeRadius,
                halfSize = floatArrayOf(grid.halfW, grid.halfH),
                centerXz = floatArrayOf(grid.centerX, grid.centerZ),
            ),
            palette = GpuPaletteFrame(
                topColor = floatArrayOf(win.red, win.green, win.blue, 1f),
                bottomColor = floatArrayOf(win.red, win.green, win.blue, 1f),
                outlineColor = floatArrayOf(accent.red, accent.green, accent.blue, 1f),
                gridLineColor = floatArrayOf(line.red, line.green, line.blue, 1f),
                gridAxisXColor = floatArrayOf(axisX.red, axisX.green, axisX.blue, 1f),
                gridAxisZColor = floatArrayOf(axisZ.red, axisZ.green, axisZ.blue, 1f),
            ),
            flags = GpuRenderFlags(
                shadingMode = packShadingAndDisplacement(req.style.shading.ordinal, req.style.heightDisplacementScale),
                channelSolo = req.style.channelSolo.ordinal,
                showGrid = req.style.showGrid,
                bloom = req.style.bloom,
            ),
        )
    }

    private class RingBasis(val center: Vec3, val t: Vec3, val b: Vec3, val vp: FloatArray, val w: Float, val h: Float)

    private fun DrawScope.drawBrushRing3d(cursor: SculptCursorState, cam: OrbitCamera, w: Int, h: Int) {
        val n = cursor.normal.normalized().let { if (it.length() > NORM_EPS) it else Vec3.UNIT_Y }
        val ref = if (abs(n.y) < UP_LIMIT) Vec3.UNIT_Y else Vec3.UNIT_X
        val t = ref.cross(n).normalized()
        val b = n.cross(t).normalized()
        val ringColor = when {
            cursor.inverted -> INVERT_RING_COLOR
            cursor.stroking -> STROKE_RING_COLOR
            else -> IDLE_RING_COLOR
        }
        val vp = cam.viewProjectionMatrix(w.toFloat() / h.toFloat().coerceAtLeast(1f))
        val basis = RingBasis(cursor.center, t, b, vp, w.toFloat(), h.toFloat())
        drawProjectedCircle(basis, cursor.radius, ringColor, OUTER_STROKE_PX)
        val inner = cursor.innerRatio.coerceIn(0f, 1f)
        if (inner in INNER_MIN..INNER_MAX) {
            drawProjectedCircle(basis, cursor.radius * inner, ringColor.copy(alpha = INNER_ALPHA), INNER_STROKE_PX)
        }
    }

    private fun DrawScope.drawProjectedCircle(basis: RingBasis, radius: Float, color: Color, strokeWidth: Float) {
        ringPath.reset()
        var started = false
        val m = basis.vp
        for (i in 0..RING_SEGMENTS) {
            val ca = RING_COS[i] * radius
            val sa = RING_SIN[i] * radius
            val wx = basis.center.x + basis.t.x * ca + basis.b.x * sa
            val wy = basis.center.y + basis.t.y * ca + basis.b.y * sa
            val wz = basis.center.z + basis.t.z * ca + basis.b.z * sa
            val cw = m[3] * wx + m[7] * wy + m[11] * wz + m[15]
            if (cw <= CLIP_W_EPS) continue
            val invW = 1f / cw
            val px = ((m[0] * wx + m[4] * wy + m[8] * wz + m[12]) * invW * HALF + HALF) * basis.w
            val py = (HALF - (m[1] * wx + m[5] * wy + m[9] * wz + m[13]) * invW * HALF) * basis.h
            if (!started) {
                ringPath.moveTo(px, py)
                started = true
            } else {
                ringPath.lineTo(px, py)
            }
        }
        if (started) {
            drawPath(ringPath, color = color, style = Stroke(width = strokeWidth))
        }
    }

    override fun close() {
        closeRing()
        overlayCache.invalidate()
        gpu?.close()
        gpu = null
        resources.clear()
    }

    private companion object {
        const val BYTES_PER_PIXEL = 4
        const val RING_SIZE = 3
        const val RECT_STRIDE = 4
        const val RECT_H_IDX = 3
        const val EMA_KEEP = 0.85
        const val EMA_NEW = 0.15
        const val FPS_WINDOW_MS = 500.0
        const val MS_PER_SEC = 1000.0
        const val TENTHS_SCALE = 10.0
        const val TENTHS_DIV = 10
        const val RING_SEGMENTS = 40
        const val HALF = 0.5f
        const val CLIP_W_EPS = 1e-4f
        const val NORM_EPS = 1e-5f
        const val UP_LIMIT = 0.99f
        const val OUTER_STROKE_PX = 1.6f
        const val INNER_STROKE_PX = 1.1f
        const val INNER_MIN = 0.02f
        const val INNER_MAX = 0.98f
        const val INNER_ALPHA = 0.55f
        val IDLE_RING_COLOR = Color(0xCCBCB1F1)
        val STROKE_RING_COLOR = Color(0xFFE0D7FF)
        val INVERT_RING_COLOR = Color(0xCCF2B8B5)
        val RING_COS = FloatArray(RING_SEGMENTS + 1) { i -> cos((2.0 * PI * i) / RING_SEGMENTS).toFloat() }
        val RING_SIN = FloatArray(RING_SEGMENTS + 1) { i -> sin((2.0 * PI * i) / RING_SEGMENTS).toFloat() }
    }
}
