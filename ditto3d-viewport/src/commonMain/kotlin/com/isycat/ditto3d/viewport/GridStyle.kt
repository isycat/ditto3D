package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.Color

/**
 * How the ground grid is drawn. The alpha of its colors is how strong the lines are: [line] says it for every fifth line,
 * and the renderer draws those between fainter. At 0 there is no grid. [pixelsPerDp] is the scale of the screen.
 */
data class GridStyle(val line: Color, val axisX: Color, val axisZ: Color, val pixelsPerDp: Float = 1f)
