package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import javax.swing.SwingUtilities
import kotlin.concurrent.withLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draw-phase-only viewport frame bridge supporting two paths:
 * 1. **Direct zero-readback GPU texture** inside `SceneWindow`'s shared [GlContext] (Windows/Linux):
 *    renders straight into a VRAM `GL_TEXTURE_2D` adopted by Skia with zero `glReadPixels`, zero
 *    CPU copy, zero Skia bitmap re-upload, and zero frames of presentation latency.
 * 2. **Triple-buffered async PBO ring fallback** for macOS Metal, headless tests, and software surfaces.
 *
 * In both paths, live 3D tangent-plane brush cursors draw strictly in Compose's draw pass with
 * zero 3D re-renders and zero Compose recompositions.
 */
class DirectViewportBridge : ViewportPresentation {
    override val hudText: String get() = fpsHudText.value

    @Composable
    override fun Present(fallbackBitmap: ImageBitmap?, cameraProvider: () -> OrbitCamera, modifier: Modifier) {
        DirectGlViewport(this, fallbackBitmap, cameraProvider, modifier)
    }

    private class PresentedFrame(val slotIndex: Int, val bitmap: ImageBitmap)

    private val latest = AtomicReference<PresentedFrame?>(null)
    private val tickQueued = AtomicBoolean(false)
    private val cursorTickQueued = AtomicBoolean(false)
    internal val presentLock = ReentrantLock()
    internal val drawingSlot = AtomicInteger(-1)
    internal val publishedSlot = AtomicInteger(-1)
    internal val frameTick = mutableLongStateOf(0L)
    internal val cursorTick = mutableLongStateOf(0L)
    internal val fpsHudText = mutableStateOf("")

    @Volatile internal var gpuRendererName: String = "GPU"

    @Volatile internal var lastVulkanGpuMs: Double = 0.0
    internal val sceneVersion = AtomicLong(0L)
    internal val directRenderedCount = AtomicLong(0L)
    private val directGlActive = AtomicBoolean(false)

    @Volatile
    internal var directRequestProvider: ((Int, Int) -> ViewportRenderRequest?)? = null

    @Volatile
    internal var directSyncLock: ReentrantLock? = null

    @Volatile
    internal var brushCursor: SculptCursorState? = null

    val currentFrame: ImageBitmap? get() = latest.get()?.bitmap

    val hasFrame: Boolean get() = latest.get() != null || directRenderedCount.get() > 0L

    val currentSceneVersion: Long get() = sceneVersion.get()

    val directRenderCount: Long get() = directRenderedCount.get()

    fun configureDirectGl(syncLock: ReentrantLock, requestProvider: (Int, Int) -> ViewportRenderRequest?) {
        directSyncLock = syncLock
        directRequestProvider = requestProvider
    }

    /** True once [DirectGlViewportNode] has verified a live OpenGL 3.3+ `SceneWindow` surface. */
    fun isDirectGlAvailable(): Boolean = directRequestProvider != null && directGlActive.get()

    internal fun setDirectGlActive(active: Boolean) {
        directGlActive.set(active)
    }

    fun bumpSceneVersion() {
        sceneVersion.incrementAndGet()
    }

    /**
     * Marks the 3D scene dirty and invalidates ONLY [DirectGlViewportNode.draw] so the next
     * `SceneWindow` frame renders directly into the VRAM-resident GPU texture on the same VSync.
     */
    fun invalidateScene() {
        sceneVersion.incrementAndGet()
        scheduleUiTick()
    }

    fun publishFrame(frame: ImageBitmap, slotIndex: Int = -1) {
        publishedSlot.set(slotIndex)
        latest.set(PresentedFrame(slotIndex, frame))
        scheduleUiTick()
    }

    /**
     * Updates the live 3D brush ring cursor without triggering Compose recomposition or a 3D GPU re-render:
     * invalidates ONLY [DirectGlViewportNode.draw] for 144/240 Hz zero-lag cursor tracking.
     */
    fun updateBrushCursor(cursor: SculptCursorState?) {
        if (brushCursor == cursor) return
        brushCursor = cursor
        if (SwingUtilities.isEventDispatchThread()) {
            cursorTick.longValue = cursorTick.longValue + 1L
        } else if (cursorTickQueued.compareAndSet(false, true)) {
            SwingUtilities.invokeLater {
                cursorTickQueued.set(false)
                cursorTick.longValue = cursorTick.longValue + 1L
            }
        }
    }

    internal fun clearUnderLock(onCleared: () -> Unit) {
        presentLock.withLock {
            latest.set(null)
            publishedSlot.set(-1)
            onCleared()
        }
    }

    internal fun drawLatest(fallback: ImageBitmap?, draw: (ImageBitmap) -> Unit) {
        presentLock.withLock {
            val presented = latest.get()
            if (presented != null) {
                drawingSlot.set(presented.slotIndex)
                try {
                    draw(presented.bitmap)
                } finally {
                    drawingSlot.set(-1)
                }
            } else if (fallback != null) {
                draw(fallback)
            }
        }
    }

    internal fun scheduleDeferredRedraw() {
        if (tickQueued.compareAndSet(false, true)) {
            SwingUtilities.invokeLater {
                tickQueued.set(false)
                frameTick.longValue = frameTick.longValue + 1L
            }
        }
    }

    private fun scheduleUiTick() {
        if (SwingUtilities.isEventDispatchThread()) {
            frameTick.longValue = frameTick.longValue + 1L
        } else if (tickQueued.compareAndSet(false, true)) {
            SwingUtilities.invokeLater {
                tickQueued.set(false)
                frameTick.longValue = frameTick.longValue + 1L
            }
        }
    }
}

/**
 * Zero-recomposition 3D viewport presentation surface: reads [DirectViewportBridge.frameTick]
 * and [DirectViewportBridge.cursorTick] strictly inside [DrawModifierNode.draw] so frame and
 * brush-cursor updates invalidate ONLY the draw pass.
 */
@Composable
fun DirectGlViewport(
    bridge: DirectViewportBridge?,
    fallbackBitmap: ImageBitmap?,
    cameraProvider: (() -> OrbitCamera)? = null,
    modifier: Modifier = Modifier,
) {
    // Isolate the viewport in its own Skia RenderNode so 144/240 Hz hover & orbit invalidations
    // never re-record floating panels, toolbars, or chrome.
    Box(modifier.graphicsLayer().then(DirectGlViewportElement(bridge, fallbackBitmap, cameraProvider)))
}

private data class DirectGlViewportElement(
    val bridge: DirectViewportBridge?,
    val fallbackBitmap: ImageBitmap?,
    val cameraProvider: (() -> OrbitCamera)?,
) : ModifierNodeElement<DirectGlViewportNode>() {
    override fun create(): DirectGlViewportNode = DirectGlViewportNode(bridge, fallbackBitmap, cameraProvider)
    override fun update(node: DirectGlViewportNode) = node.update(bridge, fallbackBitmap, cameraProvider)
}

private class DirectGlViewportNode(
    private var bridge: DirectViewportBridge?,
    private var fallbackBitmap: ImageBitmap?,
    private var cameraProvider: (() -> OrbitCamera)?,
) : Modifier.Node(),
    DrawModifierNode {
    private val ringPath = Path()
    private var directHost: DirectGlTextureHost? = null
    private var cachedVpCamera: OrbitCamera? = null
    private var cachedVpAspect: Float = Float.NaN
    private var cachedVpMatrix: FloatArray? = null
    private val frameStampsNs = LongArray(FPS_WINDOW_FRAMES)
    private var frameStampHead: Int = 0
    private var frameStampCount: Int = 0
    private var lastFpsPublishNs: Long = 0L
    private var smoothedDrawMs: Double = 0.0

    fun update(nextBridge: DirectViewportBridge?, nextFallback: ImageBitmap?, nextCamera: (() -> OrbitCamera)?) {
        if (bridge !== nextBridge) {
            directHost?.scheduleRelease()
            directHost = null
        }
        bridge = nextBridge
        fallbackBitmap = nextFallback
        cameraProvider = nextCamera
    }

    override fun onDetach() {
        directHost?.scheduleRelease()
        directHost = null
    }

    override fun ContentDrawScope.draw() {
        val drawStartNs = System.nanoTime()
        drawContent()
        // Reading snapshot states strictly inside draw() subscribes ONLY this draw scope — zero recomposition!
        bridge?.frameTick?.longValue
        bridge?.cursorTick?.longValue
        val dstW = size.width.roundToInt().coerceAtLeast(1)
        val dstH = size.height.roundToInt().coerceAtLeast(1)
        val activeBridge = bridge
        val drewDirect = activeBridge != null && drawDirectGpuTexture(activeBridge, dstW, dstH)
        if (!drewDirect) {
            drawBitmapFallback(activeBridge, dstW, dstH)
        }
        if (activeBridge != null) {
            val cursor = activeBridge.brushCursor
            val cam = cameraProvider?.invoke()
            if (cursor != null && cam != null) {
                drawBrushRing3d(cursor, cam, dstW, dstH)
            }
            recordFrameTiming(activeBridge, drawStartNs, System.nanoTime(), drewDirect)
        }
    }

    private fun recordFrameTiming(activeBridge: DirectViewportBridge, startNs: Long, endNs: Long, drewDirect: Boolean) {
        val drawMs = (endNs - startNs) / NANOS_PER_MS
        smoothedDrawMs = if (frameStampCount == 0) drawMs else smoothedDrawMs * FPS_EMA_KEEP + drawMs * FPS_EMA_NEW
        frameStampsNs[frameStampHead] = endNs
        frameStampHead = (frameStampHead + 1) % FPS_WINDOW_FRAMES
        if (frameStampCount < FPS_WINDOW_FRAMES) frameStampCount++
        if (endNs - lastFpsPublishNs < FPS_PUBLISH_INTERVAL_NS && activeBridge.fpsHudText.value.isNotEmpty()) return
        lastFpsPublishNs = endNs
        val cutoffNs = endNs - FPS_HORIZON_NS
        var recentCount = 0
        var oldestRecentNs = endNs
        for (i in 0 until frameStampCount) {
            val t = frameStampsNs[i]
            if (t >= cutoffNs) {
                recentCount++
                if (t < oldestRecentNs) oldestRecentNs = t
            }
        }
        val spanSec = ((endNs - oldestRecentNs).coerceAtLeast(1L)) / NANOS_PER_SEC
        val fps = if (recentCount >= 2 && spanSec > MIN_SPAN_SEC) {
            ((recentCount - 1) / spanSec).roundToInt()
        } else {
            0
        }
        val gpuLabel = activeBridge.gpuRendererName
        val winMsText = "%.1f".format(java.util.Locale.US, smoothedDrawMs)
        val gpuMs = if (drewDirect) directHost?.lastGpuMs ?: 0.0 else activeBridge.lastVulkanGpuMs
        val gpuPart = if (gpuMs > 0.0) " · ${"%.1f".format(java.util.Locale.US, gpuMs)} ms GPU" else ""
        activeBridge.fpsHudText.value = "$fps FPS · $winMsText ms win$gpuPart · $gpuLabel"
    }

    private fun DrawScope.drawDirectGpuTexture(activeBridge: DirectViewportBridge, w: Int, h: Int): Boolean {
        val provider = activeBridge.directRequestProvider ?: return false
        val host = directHost ?: DirectGlTextureHost().also { directHost = it }
        val gpuImage = host.presentOrCached(
            canvas = drawContext.canvas.skiaCanvas,
            query = DirectPresentQuery(
                width = w,
                height = h,
                sceneVersion = activeBridge.sceneVersion.get(),
                requestProvider = provider,
                syncLock = activeBridge.directSyncLock,
            ),
        )
        if (gpuImage == null) {
            activeBridge.setDirectGlActive(false)
            return false
        }
        activeBridge.setDirectGlActive(true)
        activeBridge.gpuRendererName = host.gpuRendererLabel
        activeBridge.directRenderedCount.set(host.renderCount)
        if (host.lastFrameDeferred) {
            activeBridge.scheduleDeferredRedraw()
        }
        drawContext.canvas.skiaCanvas.drawImage(gpuImage, 0f, 0f)
        return true
    }

    private fun DrawScope.drawBitmapFallback(activeBridge: DirectViewportBridge?, dstW: Int, dstH: Int) {
        val drawBmp: (ImageBitmap) -> Unit = { bmp ->
            if (bmp.width == dstW && bmp.height == dstH) {
                drawImage(bmp)
            } else {
                drawImage(
                    image = bmp,
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(dstW, dstH),
                )
            }
        }
        if (activeBridge != null) {
            activeBridge.drawLatest(fallbackBitmap, drawBmp)
        } else if (fallbackBitmap != null) {
            drawBmp(fallbackBitmap!!)
        }
    }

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
        val aspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
        val vp = if (cachedVpCamera == cam && cachedVpAspect == aspect && cachedVpMatrix != null) {
            cachedVpMatrix!!
        } else {
            cam.viewProjectionMatrix(aspect).also {
                cachedVpCamera = cam
                cachedVpAspect = aspect
                cachedVpMatrix = it
            }
        }
        val basis = RingBasis(cursor.center, t, b, vp, w.toFloat(), h.toFloat())
        drawProjectedCircle(basis, cursor.radius, ringColor, OUTER_STROKE_PX)
        val inner = cursor.innerRatio.coerceIn(0f, 1f)
        if (inner in INNER_RING_MIN_RATIO..INNER_RING_MAX_RATIO) {
            drawProjectedCircle(basis, cursor.radius * inner, ringColor.copy(alpha = INNER_ALPHA), INNER_STROKE_PX)
        }
        projectScalar(basis, cursor.center.x, cursor.center.y, cursor.center.z) { cx, cy ->
            drawCircle(ringColor.copy(alpha = DOT_ALPHA), radius = DOT_RADIUS_PX, center = Offset(cx, cy))
        }
    }

    private class RingBasis(val center: Vec3, val t: Vec3, val b: Vec3, val vp: FloatArray, val w: Float, val h: Float)

    private inline fun projectScalar(basis: RingBasis, wx: Float, wy: Float, wz: Float, onPoint: (Float, Float) -> Unit) {
        val m = basis.vp
        val cw = m[3] * wx + m[7] * wy + m[11] * wz + m[15]
        if (cw <= CLIP_W_EPS) return
        val invW = 1f / cw
        val ndcX = (m[0] * wx + m[4] * wy + m[8] * wz + m[12]) * invW
        val ndcY = (m[1] * wx + m[5] * wy + m[9] * wz + m[13]) * invW
        onPoint((ndcX * HALF + HALF) * basis.w, (HALF - ndcY * HALF) * basis.h)
    }

    private fun DrawScope.drawProjectedCircle(basis: RingBasis, radius: Float, color: Color, strokeWidth: Float) {
        ringPath.reset()
        var started = false
        val cx = basis.center.x
        val cy = basis.center.y
        val cz = basis.center.z
        val tx = basis.t.x
        val ty = basis.t.y
        val tz = basis.t.z
        val bx = basis.b.x
        val by = basis.b.y
        val bz = basis.b.z
        for (i in 0..RING_SEGMENTS) {
            val ca = RING_COS[i] * radius
            val sa = RING_SIN[i] * radius
            projectScalar(basis, cx + tx * ca + bx * sa, cy + ty * ca + by * sa, cz + tz * ca + bz * sa) { px, py ->
                if (!started) {
                    ringPath.moveTo(px, py)
                    started = true
                } else {
                    ringPath.lineTo(px, py)
                }
            }
        }
        if (started) {
            drawPath(ringPath, color = color, style = Stroke(width = strokeWidth))
        }
    }

    private companion object {
        const val RING_SEGMENTS = 40
        const val TWO_PI = PI * 2.0
        const val HALF = 0.5f
        const val CLIP_W_EPS = 1e-4f
        const val NORM_EPS = 1e-4f
        const val UP_LIMIT = 0.95f
        const val INNER_RING_MIN_RATIO = 0.02f
        const val INNER_RING_MAX_RATIO = 0.98f
        const val INNER_ALPHA = 0.45f
        const val DOT_ALPHA = 0.85f
        const val OUTER_STROKE_PX = 1.6f
        const val INNER_STROKE_PX = 1.1f
        const val DOT_RADIUS_PX = 2.2f
        const val FPS_WINDOW_FRAMES = 256
        const val FPS_HORIZON_NS = 500_000_000L
        const val FPS_PUBLISH_INTERVAL_NS = 250_000_000L
        const val NANOS_PER_MS = 1_000_000.0
        const val NANOS_PER_SEC = 1_000_000_000.0
        const val MIN_SPAN_SEC = 0.001
        const val FPS_EMA_KEEP = 0.85
        const val FPS_EMA_NEW = 0.15
        val RING_COS = FloatArray(RING_SEGMENTS + 1) { cos((it.toDouble() / RING_SEGMENTS) * TWO_PI).toFloat() }
        val RING_SIN = FloatArray(RING_SEGMENTS + 1) { sin((it.toDouble() / RING_SEGMENTS) * TWO_PI).toFloat() }
        val IDLE_RING_COLOR = Color(0xD8BEB6FF)
        val STROKE_RING_COLOR = Color(0xF0E6E0FF)
        val INVERT_RING_COLOR = Color(0xE8FF8A7A)
    }
}
