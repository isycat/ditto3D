package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.UvOverlayView
import java.lang.foreign.ValueLayout

fun UvOverlayView.toSnapshot(): UvOverlaySnapshot = UvOverlaySnapshot(
    uvEdgePairs.toArray(ValueLayout.JAVA_FLOAT),
    uvEdgeFlags.toArray(ValueLayout.JAVA_BYTE),
    edgeCount,
)
