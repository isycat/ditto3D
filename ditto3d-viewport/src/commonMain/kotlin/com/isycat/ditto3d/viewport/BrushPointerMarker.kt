package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3

private val MARKER_RADIUS = 2.5.dp
private val MARKER_EDGE = 1.dp

/** How far the pointer may be outside the ring, which follows it a frame or two behind. */
private val RING_REACH = 24.dp
private val MARKER_COLOR = Color(0xEEFFFFFF)
private val MARKER_EDGE_COLOR = Color(0xAA000000)
private const val CLIP_W_EPS = 1e-6f
private const val HALF = 0.5f

/**
 * A dot in the place of the hidden pointer wherever the brush's [ring] isn't there to show it: beside the model, over an
 * object that the brush can't work on, and when a drag has left the ring behind.
 */
@Composable
internal fun BrushPointerMarker(
    pointer: () -> Offset?,
    ring: () -> SculptCursorState?,
    cameraProvider: () -> OrbitCamera,
    modifier: Modifier = Modifier,
) {
    val hover = remember { MutableInteractionSource() }
    val isOver by hover.collectIsHoveredAsState()
    var size by remember { mutableStateOf(IntSize.Zero) }
    val reachPx = with(LocalDensity.current) { RING_REACH.toPx() }
    val latestPointer by rememberUpdatedState(pointer)
    val latestRing by rememberUpdatedState(ring)
    val latestCamera by rememberUpdatedState(cameraProvider)
    // Changes only while the dot shows, so that hovering the model draws nothing here.
    val place by remember(reachPx) {
        derivedStateOf {
            val at = if (isOver) latestPointer() else null
            at?.takeUnless { latestRing()?.isAround(it, latestCamera(), size, reachPx) == true }
        }
    }
    Canvas(modifier.onSizeChanged { size = it }.hoverable(hover).clipToBounds()) {
        val at = place ?: return@Canvas
        drawCircle(MARKER_EDGE_COLOR, radius = (MARKER_RADIUS + MARKER_EDGE).toPx(), center = at)
        drawCircle(MARKER_COLOR, radius = MARKER_RADIUS.toPx(), center = at)
    }
}

/** Whether the ring shows on the screen where the pointer is, give or take [reachPx]. */
internal fun SculptCursorState.isAround(pointer: Offset, camera: OrbitCamera, view: IntSize, reachPx: Float): Boolean {
    if (view.width <= 0 || view.height <= 0) return false
    val vp = camera.viewProjectionMatrix(view.width.toFloat() / view.height.toFloat())
    val at = projectWithVp(vp, center, view.width, view.height) ?: return false
    val side = projectWithVp(vp, center + camera.right() * radius, view.width, view.height) ?: return false
    val ringPx = (side - at).getDistance()
    return (pointer - at).getDistance() <= ringPx + reachPx
}

private fun projectWithVp(vp: FloatArray, p: Vec3, width: Int, height: Int): Offset? {
    val cw = vp[3] * p.x + vp[7] * p.y + vp[11] * p.z + vp[15]
    if (cw <= CLIP_W_EPS) return null
    val cx = (vp[0] * p.x + vp[4] * p.y + vp[8] * p.z + vp[12]) / cw
    val cy = (vp[1] * p.x + vp[5] * p.y + vp[9] * p.z + vp[13]) / cw
    return Offset((cx + 1f) * HALF * width, (1f - cy) * HALF * height)
}
