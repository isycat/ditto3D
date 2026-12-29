package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.BesidePanels
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.PanelPlaces

/**
 * How far the panels reach into the view from its side in each corner, at the height where the view cube and the eye stand
 * there: nought where they leave that corner free, as they do where they are docked at the other end of the side.
 */
@Stable
class PanelCorners {
    var topLeft by mutableStateOf(0.dp)
        internal set
    var topRight by mutableStateOf(0.dp)
        internal set
    var bottomLeft by mutableStateOf(0.dp)
        internal set
    var bottomRight by mutableStateOf(0.dp)
        internal set

    /** At the bottom right, where the eye stands alone. */
    var eye by mutableStateOf(0.dp)
        internal set
}

/** Keeps [corners] as the panels of [places] stand now. It fills the view beside their area, and draws nothing. */
@Composable
fun FollowPanels(places: PanelPlaces, corners: PanelCorners) {
    val view = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(Modifier.fillMaxSize().onPlaced { view[0] = it }) {
        val within = { view[0] }
        val eyeAndCube = CUBE_FOOT + CUBE_SIZE - FLOATING_PANEL_GAP
        Reach(places, Edge.Left, low = false, CUBE_TOP, CUBE_TOP_REACH, within) { corners.topLeft = it }
        Reach(places, Edge.Right, low = false, CUBE_TOP, CUBE_TOP_REACH, within) { corners.topRight = it }
        Reach(places, Edge.Left, low = true, CUBE_FOOT, CUBE_SIZE, within) { corners.bottomLeft = it }
        Reach(places, Edge.Right, low = true, FLOATING_PANEL_GAP, eyeAndCube, within) { corners.bottomRight = it }
        Reach(places, Edge.Right, low = true, FLOATING_PANEL_GAP, EYE_SIZE, within) { corners.eye = it }
    }
}

/** Says how far the panels at [side] reach in where they come to something [high], [from] the top of the [view] or, [low], from its foot. */
@Composable
private fun Reach(
    places: PanelPlaces,
    side: Edge,
    low: Boolean,
    from: Dp,
    high: Dp,
    view: () -> LayoutCoordinates?,
    onReach: (Dp) -> Unit,
) {
    val density = LocalDensity.current
    BesidePanels(places, side, low, margins = if (low) PaddingValues(bottom = from) else PaddingValues(top = from)) {
        Spacer(
            Modifier.size(1.dp, high).onGloballyPositioned { thing ->
                val within = view()?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                val stands = within.localBoundingBoxOf(thing, clipBounds = false)
                val reach = if (side == Edge.Left) stands.left else within.size.width - stands.right
                onReach(with(density) { reach.coerceAtLeast(0f).toDp() })
            },
        )
    }
}
