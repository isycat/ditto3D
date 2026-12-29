package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.isycat.compose.ditto.CubeLanding
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.CubeSpot
import com.isycat.compose.ditto.Turn
import com.isycat.compose.ditto.Upright
import com.isycat.compose.ditto.ViewCube
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.squareFacing

internal val CUBE_SIZE = 84.dp

/** The view cube stands a little higher than the panels, and into the gap beside them. */
internal val CUBE_TOP = 8.dp
private val CUBE_OVER_GAP = 5.dp
private val CUBE_UNDER_BAR = 44.dp

/** At the foot it stands over the tool bar, the status text and the eye, as far as the panels do. */
internal val CUBE_FOOT = PANELS_CLEAR_OF_FOOT - CUBE_TOP

/** How far down the cube and the button under it reach at the top, also where they stand under the bar. */
internal val CUBE_TOP_REACH = CUBE_UNDER_BAR + CUBE_SIZE + FLOATING_GAP + 32.dp

/** How far the cube reaches in from the panels. */
val CUBE_ROOM = CUBE_SIZE - CUBE_OVER_GAP

val CubePlace.atTop: Boolean get() = this == CubePlace.TopLeft || this == CubePlace.Top || this == CubePlace.TopRight
val CubePlace.atLeft: Boolean get() = this == CubePlace.TopLeft || this == CubePlace.BottomLeft
val CubePlace.atRight: Boolean get() = this == CubePlace.TopRight || this == CubePlace.BottomRight

/** Which corners at the top have the cube under the bar, as that leaves it no room beside it, and whether the [button] is. */
data class UnderBar(val topLeft: Boolean = false, val topRight: Boolean = false, val button: Boolean = false)

/** Where one view's cube stands, and what the bar at the top leaves no room for. */
@Stable
class CubeStand(internal val spot: CubeSpot) {
    val place: CubePlace get() = spot.place
    var underBar: UnderBar by mutableStateOf(UnderBar())
}

/** The stand of a view's cube, at the place that [layout] keeps for every window of its kind. */
@Composable
fun rememberCubeStand(layout: KeptLayout): CubeStand {
    val stand = remember(layout) { CubeStand(CubeSpot(layout.cube) { layout.cube = it }) }
    val kept = layout.cube
    SideEffect { if (!stand.spot.carried && stand.spot.place != kept) stand.spot.place = kept }
    return stand
}

/** Where the cube stands at [place] in a [window], clear of the panels, of the bar at the top and of what is at the foot. */
fun ViewportHudInsets.cubeAt(place: CubePlace, window: DpSize): DpRect {
    fun rightmost(end: Dp) = window.width - end + CUBE_OVER_GAP - CUBE_SIZE
    val left = when (place) {
        CubePlace.TopLeft -> besidePanels(corners.topLeft) - CUBE_OVER_GAP
        CubePlace.BottomLeft -> besidePanels(corners.bottomLeft) - CUBE_OVER_GAP
        CubePlace.TopRight -> rightmost(besidePanels(corners.topRight))
        CubePlace.BottomRight -> rightmost(besidePanels(corners.bottomRight))
        CubePlace.Top, CubePlace.Bottom ->
            ((window.width - CUBE_SIZE) / 2).coerceAtMost(rightmost(end)).coerceAtLeast(start - CUBE_OVER_GAP)
    }
    val under = cube?.underBar ?: UnderBar()
    val top = when {
        !place.atTop -> window.height - CUBE_FOOT - CUBE_SIZE
        place == CubePlace.Top || (if (place.atLeft) under.topLeft else under.topRight) -> CUBE_TOP + CUBE_UNDER_BAR
        else -> CUBE_TOP
    }
    return DpRect(left, top, left + CUBE_SIZE, top + CUBE_SIZE)
}

/**
 * Where the button [ViewportHudInsets.button] wide stands: at the top right beside the panels wherever the cube is, and under
 * the cube while that is there too.
 */
fun ViewportHudInsets.buttonAt(window: DpSize): DpRect? {
    val stand = cube?.takeIf { button > 0.dp } ?: return null
    val under = cubeAt(CubePlace.TopRight, window)
    val withCube = stand.place == CubePlace.TopRight
    val left = if (withCube) under.left + (CUBE_SIZE - button) / 2 else window.width - besidePanels(corners.topRight) - button
    val top = when {
        withCube -> under.bottom + FLOATING_GAP
        stand.underBar.button -> headsUpTop
        else -> FLOATING_PANEL_GAP
    }
    return DpRect(left, top, left + button, top + button)
}

/** How far from the window's top what is said in the middle of it stands: under the cube, where that is there. */
val ViewportHudInsets.messagesTop: Dp get() = messagesTop(headsUpTop, cube?.place)

fun messagesTop(headsUpTop: Dp, cube: CubePlace?): Dp =
    if (cube == CubePlace.Top) CUBE_TOP + CUBE_UNDER_BAR + CUBE_SIZE + FLOATING_GAP else headsUpTop

/** How far from the window's foot what stands [least] over it does, clear of a cube at [place]. */
fun ViewportHudInsets.aboveCube(place: CubePlace, least: Dp): Dp =
    if (cube?.place == place) maxOf(least, CUBE_FOOT + CUBE_SIZE + FLOATING_GAP) else least

/** Puts what it is on, in a window it fills, with its top left corner where [at] says. Read as it is placed, after the bar was measured. */
fun Modifier.standsAt(at: (window: DpSize) -> DpRect?): Modifier = layout { measurable, constraints ->
    val content = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(constraints.maxWidth, constraints.maxHeight) {
        val place = at(DpSize(constraints.maxWidth.toDp(), constraints.maxHeight.toDp())) ?: return@layout
        content.place(place.left.roundToPx(), place.top.roundToPx())
    }
}

/**
 * The view cube of a window, over the 3D view and where [insets] says. A press on it turns the view, and a drag takes it to
 * another place, over all else that floats. None where the window has no [ViewportHudInsets.cube].
 */
@Composable
fun MovableViewCube(camera: () -> OrbitCamera, onTurn: (facing: Vec3, right: Vec3) -> Unit, insets: ViewportHudInsets) {
    val spot = insets.cube?.spot ?: return
    val density = LocalDensity.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    val order = Modifier.zIndex(if (spot.carried) 1f else 0f)
    CubeLanding(spot, order.onSizeChanged { size = it }) { place ->
        val window = with(density) { DpSize(size.width.toDp(), size.height.toDp()) }
        insets.cubeAt(place, window).marginsIn(window)
    }
    Box(order.standsAt { insets.cubeAt(spot.place, it) }) {
        ViewCube(
            turn = { camera().asTurn() },
            onTurn = { onTurn(it.facing.asScene() * -1f, it.right.asScene()) },
            spot = spot,
            modifier = Modifier.keepsPointer(),
            upright = Upright.YUp,
            spins = true,
        )
    }
}

private fun DpRect.marginsIn(window: DpSize) = PaddingValues(
    start = left.coerceAtLeast(0.dp),
    top = top.coerceAtLeast(0.dp),
    end = (window.width - right).coerceAtLeast(0.dp),
    bottom = (window.height - bottom).coerceAtLeast(0.dp),
)

private fun OrbitCamera.asTurn() = Turn(facing = (squareFacing() * -1f).asShared(), right = right().asShared())

private fun Vec3.asShared() = com.isycat.compose.ditto.Vec3(x.toDouble(), y.toDouble(), z.toDouble())

private fun com.isycat.compose.ditto.Vec3.asScene() = Vec3(x.toFloat(), y.toFloat(), z.toFloat())
