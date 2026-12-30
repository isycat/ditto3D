package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.PanelPlaces

/** How far what floats over the view stands from the window's edge. */
val FLOATING_PANEL_GAP = 16.dp

/** How far things that float stand from each other. */
val FLOATING_GAP = 8.dp

/**
 * Where the view is free of panels and pills: under [headsUpTop], and between [start] and [end] from its sides. The eye
 * of the view menu stands [eyeEnd] from the right side, and [cube] says at which of its places the view cube stands, or that there is none. A
 * [button] of that width stands at the top right as well. [corners] says in which corners the panels come to them.
 */
data class ViewportHudInsets(
    val headsUpTop: Dp = 12.dp,
    val start: Dp = FLOATING_PANEL_GAP,
    val end: Dp = FLOATING_PANEL_GAP,
    val eyeEnd: Dp = FLOATING_PANEL_GAP,
    val cube: CubeStand? = null,
    val button: Dp = 0.dp,
    val corners: PanelCorners = PanelCorners(),
) {
    /** Where a bar at the foot of the view may end, clear of the panels and of an eye beside them. */
    val footEnd: Dp get() = if (eyeEnd > FLOATING_PANEL_GAP) eyeEnd + EYE_SIZE + FLOATING_GAP else end
}

/**
 * The panels end this far above the window's edge, over the status text and the view menu. Those at the right go down to
 * [FLOATING_PANEL_GAP] when they need it, and the eye moves beside them.
 */
val PANELS_CLEAR_OF_FOOT = 72.dp

internal val EYE_SIZE = 36.dp

/** Puts the eye beside the panels on the centre line of the view cube. */
private val EYE_UNDER_CUBE = (CUBE_SIZE - EYE_SIZE) / 2

/** Lets the panels at the right take the eye's room when they are too tall without it. */
fun PanelPlaces.withEyeRoom(): PanelPlaces = apply { eyeRoom = PANELS_CLEAR_OF_FOOT - FLOATING_PANEL_GAP }

/** How far from the window's side something stands that is beside panels which [reach] in from there, or in the corner where none do. */
internal fun besidePanels(reach: Dp): Dp = if (reach > 0.dp) reach + FLOATING_GAP else FLOATING_PANEL_GAP

/** How far the eye stands from the window's right edge: in the corner or beside the panels there, and under a [cube] there on its centre line. */
fun PanelCorners.eyeEnd(cube: CubePlace?): Dp = when {
    cube == CubePlace.BottomRight -> besidePanels(bottomRight) + EYE_UNDER_CUBE
    eye > 0.dp -> besidePanels(eye) + EYE_UNDER_CUBE
    else -> FLOATING_PANEL_GAP
}

/** Where the view is free at [side], from the window's edge: beside the panels docked there, or a one-off tool above them. */
fun PanelPlaces.clearOf(side: Edge, panels: Set<String>, oneOffOpen: Boolean = false): Dp {
    val taken = docked(side, panels) || (side == Edge.Right && oneOffOpen)
    return if (taken) FLOATING_PANEL_GAP + width(side) + FLOATING_GAP else FLOATING_PANEL_GAP
}
