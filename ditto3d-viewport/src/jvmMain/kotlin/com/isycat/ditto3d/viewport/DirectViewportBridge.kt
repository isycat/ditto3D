package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import javax.swing.SwingUtilities
import kotlin.concurrent.withLock
import kotlin.math.roundToInt

/**
 * Draw-phase-only viewport frame bridge backed by a zero-allocation triple-buffered ring:
 * - GPU thread writes into a guaranteed free ring slot (never the drawing or published slot)
 * - Coalesces UI invalidations onto a single EDT tick (zero per-frame coroutine launches)
 * - Coordinates resize/close disposal via [clearUnderLock] so Skia never reads a closed bitmap
 */
class DirectViewportBridge {
    private class PresentedFrame(val slotIndex: Int, val bitmap: ImageBitmap)

    private val latest = AtomicReference<PresentedFrame?>(null)
    private val tickQueued = AtomicBoolean(false)
    internal val presentLock = ReentrantLock()
    internal val drawingSlot = AtomicInteger(-1)
    internal val publishedSlot = AtomicInteger(-1)
    internal val frameTick = mutableLongStateOf(0L)

    val currentFrame: ImageBitmap? get() = latest.get()?.bitmap

    fun publishFrame(frame: ImageBitmap, slotIndex: Int = -1) {
        publishedSlot.set(slotIndex)
        latest.set(PresentedFrame(slotIndex, frame))
        scheduleUiTick()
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
 * strictly inside [DrawModifierNode.draw] so frame updates invalidate ONLY the draw pass.
 */
@Composable
fun DirectGlViewport(bridge: DirectViewportBridge?, fallbackBitmap: ImageBitmap?, modifier: Modifier = Modifier) {
    Box(modifier.then(DirectGlViewportElement(bridge, fallbackBitmap)))
}

private data class DirectGlViewportElement(val bridge: DirectViewportBridge?, val fallbackBitmap: ImageBitmap?) :
    ModifierNodeElement<DirectGlViewportNode>() {
    override fun create(): DirectGlViewportNode = DirectGlViewportNode(bridge, fallbackBitmap)
    override fun update(node: DirectGlViewportNode) = node.update(bridge, fallbackBitmap)
}

private class DirectGlViewportNode(private var bridge: DirectViewportBridge?, private var fallbackBitmap: ImageBitmap?) :
    Modifier.Node(),
    DrawModifierNode {
    fun update(nextBridge: DirectViewportBridge?, nextFallback: ImageBitmap?) {
        bridge = nextBridge
        fallbackBitmap = nextFallback
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        // Reading snapshot state inside draw() subscribes ONLY this draw scope — zero recomposition!
        bridge?.frameTick?.longValue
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
        } else if (fallbackBitmap != null) {
            drawBmp(fallbackBitmap!!)
        }
    }
}
