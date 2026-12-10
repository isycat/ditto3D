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
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Draw-phase-only viewport frame bridge: delivers freshly rendered GPU [ImageBitmap] frames
 * straight to [DirectGlViewport]'s `DrawModifierNode` so orbiting, sculpting, and painting
 * trigger **zero** Compose recompositions of the surrounding workspace panels or action bar.
 */
class DirectViewportBridge {
    private val latest = AtomicReference<ImageBitmap?>(null)
    internal val frameTick = mutableLongStateOf(0L)

    val currentFrame: ImageBitmap? get() = latest.get()

    fun publishFrame(frame: ImageBitmap) {
        latest.set(frame)
        frameTick.longValue = frameTick.longValue + 1L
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
        val bmp = bridge?.currentFrame ?: fallbackBitmap ?: return
        val dstW = size.width.roundToInt().coerceAtLeast(1)
        val dstH = size.height.roundToInt().coerceAtLeast(1)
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
}
