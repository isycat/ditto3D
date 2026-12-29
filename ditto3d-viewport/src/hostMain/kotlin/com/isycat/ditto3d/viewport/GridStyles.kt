package com.isycat.ditto3d.viewport

import com.isycat.compose.ditto.DarkColors
import com.isycat.compose.ditto.GridLook
import com.isycat.compose.ditto.gridLine
import com.isycat.compose.ditto.gridX
import com.isycat.compose.ditto.gridZ

/** The ground grid as every ditto app draws it at an [opacity] from 0 to 1. The ground around it is always dark. */
fun gridStyle(opacity: Float, pixelsPerDp: Float) = GridStyle(
    line = DarkColors.gridLine.copy(alpha = GridLook.strong(opacity)),
    axisX = DarkColors.gridX.copy(alpha = GridLook.axis(opacity)),
    axisZ = DarkColors.gridZ.copy(alpha = GridLook.axis(opacity)),
    pixelsPerDp = pixelsPerDp,
)
