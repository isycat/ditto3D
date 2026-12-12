package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.projectToPixel
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
 * Draw-phase-only viewport frame bridge backed by a zero-allocation triple-buffered ring:
 * - GPU thread writes into a guaranteed free ring slot (never the drawing or published slot)
 * - Coalesces UI invalidations onto a single EDT tick (zero per-frame coroutine launches)
 * - Coordinates resize/close disposal via [clearUnderLock] so Skia never reads a closed bitmap
 * - Draws live 3D tangent-plane brush cursors in the Compose draw pass with zero GPU re-renders
 */
class DirectViewportBridge {
    private class PresentedFrame(val slotIndex: Int, val bitmap: ImageBitmap)

    private val latest = AtomicReference<PresentedFrame?>(null)
    private val tickQueued = AtomicBoolean(false)
    private val cursorTickQueued = AtomicBoolean(false)
    internal val presentLock = ReentrantLock()
    internal val drawingSlot = AtomicInteger(-1)
    internal val publishedSlot = AtomicInteger(-1)
    internal val frameTick = mutableLongStateOf(0L)
    internal val cursorTick = mutableLongStateOf(0L)

    @Volatile
    internal var brushCursor: SculptCursorState? = null

    val currentFrame: ImageBitmap? get() = latest.get()?.bitmap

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
    Box(modifier.then(DirectGlViewportElement(bridge, fallbackBitmap, cameraProvider)))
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

    fun update(nextBridge: DirectViewportBridge?, nextFallback: ImageBitmap?, nextCamera: (() -> OrbitCamera)?) {
        bridge = nextBridge
        fallbackBitmap = nextFallback
        cameraProvider = nextCamera
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        // Reading snapshot states strictly inside draw() subscribes ONLY this draw scope — zero recomposition!
        bridge?.frameTick?.longValue
        bridge?.cursorTick?.longValue
        val dstW = size.width.roundToInt().coerceAtLeast(1)
        val dstH = size.height.roundToInt().coerceAtLeast(1)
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
        val activeBridge = bridge
        if (activeBridge != null) {
            activeBridge.drawLatest(fallbackBitmap, drawBmp)
            val cursor = activeBridge.brushCursor
            val cam = cameraProvider?.invoke()
            if (cursor != null && cam != null) {
                drawBrushRing3d(cursor, cam, dstW, dstH)
            }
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
        val basis = RingBasis(cursor.center, t, b, cam, w, h)
        drawProjectedCircle(basis, cursor.radius, ringColor, OUTER_STROKE_PX)
        drawProjectedCircle(basis, cursor.radius * INNER_RING_RATIO, ringColor.copy(alpha = INNER_ALPHA), INNER_STROKE_PX)
        cam.projectToPixel(cursor.center, w, h)?.let { (cx, cy) ->
            drawCircle(ringColor.copy(alpha = DOT_ALPHA), radius = DOT_RADIUS_PX, center = Offset(cx, cy))
        }
    }

    private class RingBasis(val center: Vec3, val t: Vec3, val b: Vec3, val cam: OrbitCamera, val w: Int, val h: Int)

    private fun DrawScope.drawProjectedCircle(basis: RingBasis, radius: Float, color: Color, strokeWidth: Float) {
        ringPath.reset()
        var started = false
        for (i in 0..RING_SEGMENTS) {
            val angle = (i.toDouble() / RING_SEGMENTS) * TWO_PI
            val ca = (cos(angle) * radius).toFloat()
            val sa = (sin(angle) * radius).toFloat()
            val pt = Vec3(
                basis.center.x + basis.t.x * ca + basis.b.x * sa,
                basis.center.y + basis.t.y * ca + basis.b.y * sa,
                basis.center.z + basis.t.z * ca + basis.b.z * sa,
            )
            val px = basis.cam.projectToPixel(pt, basis.w, basis.h) ?: continue
            if (!started) {
                ringPath.moveTo(px.first, px.second)
                started = true
            } else {
                ringPath.lineTo(px.first, px.second)
            }
        }
        if (started) {
            drawPath(ringPath, color = color, style = Stroke(width = strokeWidth))
        }
    }

    private companion object {
        const val RING_SEGMENTS = 40
        const val TWO_PI = PI * 2.0
        const val NORM_EPS = 1e-4f
        const val UP_LIMIT = 0.95f
        const val INNER_RING_RATIO = 0.42f
        const val INNER_ALPHA = 0.45f
        const val DOT_ALPHA = 0.85f
        const val OUTER_STROKE_PX = 1.6f
        const val INNER_STROKE_PX = 1.1f
        const val DOT_RADIUS_PX = 2.2f
        val IDLE_RING_COLOR = Color(0xD8BEB6FF)
        val STROKE_RING_COLOR = Color(0xF0E6E0FF)
        val INVERT_RING_COLOR = Color(0xE8FF8A7A)
    }
}
