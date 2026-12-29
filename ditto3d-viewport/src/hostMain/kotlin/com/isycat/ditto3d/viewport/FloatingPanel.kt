package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.FloatingContent
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.floating

/** How far what floats over the view stands from the window's edge. */
val FLOATING_PANEL_GAP = 16.dp

/** How far things that float stand from each other. */
val FLOATING_GAP = 8.dp

private val TOP_PILL_HEIGHT = 34.dp

/**
 * Where the view is free of panels and pills: under [headsUpTop], and between [start] and [end] from its sides. The eye
 * of the view menu stands [eyeEnd] from the right side, and the view cube where [cube] says.
 */
data class ViewportHudInsets(
    val headsUpTop: Dp = 12.dp,
    val start: Dp = FLOATING_PANEL_GAP,
    val end: Dp = FLOATING_PANEL_GAP,
    val eyeEnd: Dp = FLOATING_PANEL_GAP,
    val cube: CubePlace? = null,
) {
    /** Where a bar at the foot of the view may end, clear of the panels and of an eye beside them. */
    val footEnd: Dp get() = if (eyeEnd > FLOATING_PANEL_GAP) eyeEnd + EYE_SIZE + FLOATING_GAP else end
}

/**
 * The panels end this far above the window's edge, over the status text and the view menu. Those at the right go down to
 * [FLOATING_PANEL_GAP] when they need it, and the eye moves beside them.
 */
val PANELS_CLEAR_OF_FOOT = 72.dp

/** Whether the view cube stands beside the bar at the top of the view, or [underBar] where that leaves it no room. */
@Stable
class CubePlace {
    var underBar by mutableStateOf(false)
}

private val CUBE_UNDER_BAR = 44.dp

/** Moves the cube, and what stands under it, below the bar while [cube] says so. Read as it is placed, after the bar was measured. */
fun Modifier.withCube(cube: CubePlace?): Modifier =
    if (cube == null) this else offset { IntOffset(0, if (cube.underBar) CUBE_UNDER_BAR.roundToPx() else 0) }

private val EYE_SIZE = 36.dp

/** Puts the eye beside the panels on the centre line of the view cube. */
private val EYE_UNDER_CUBE = 19.dp

/** Lets the panels at the right take the eye's room when they are too tall without it. */
fun PanelPlaces.withEyeRoom(): PanelPlaces = apply { eyeRoom = PANELS_CLEAR_OF_FOOT - FLOATING_PANEL_GAP }

/** How far the eye stands from the window's right edge, where the view is free from [end]: in the corner, or beside the panels that took its room. */
fun PanelPlaces.eyeEnd(end: Dp): Dp = if (eyeBeside) end + EYE_UNDER_CUBE else FLOATING_PANEL_GAP

/** Where the view is free at [side], from the window's edge: beside the panels docked there, or a one-off tool above them. */
fun PanelPlaces.clearOf(side: Edge, panels: Set<String>, oneOffOpen: Boolean = false): Dp {
    val taken = docked(side, panels) || (side == Edge.Right && oneOffOpen)
    return if (taken) FLOATING_PANEL_GAP + width(side) + FLOATING_GAP else FLOATING_PANEL_GAP
}

/** A bar at the top of the view, on the shared ground of everything that floats. */
@Composable
fun DittoFloatingTopPill(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier
            .floating(Floating.Bar)
            .height(TOP_PILL_HEIGHT)
            .keepsPointer()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) { FloatingContent { content() } }
}
