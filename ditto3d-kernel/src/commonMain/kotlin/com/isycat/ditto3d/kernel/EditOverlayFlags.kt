package com.isycat.ditto3d.kernel

object EditOverlayFlags {
    const val EDGE_SELECTED_BIT = 1
    const val EDGE_SEAM_BIT = 2
    const val EDGE_SHARP_BIT = 4
    const val EDGE_BOUNDARY_BIT = 8
    const val EDGE_UV_CUT_BIT = 16

    /** In the UV view, the end of an edge that is a selected vertex when the edge itself is not selected. */
    const val EDGE_START_SELECTED_BIT = 32
    const val EDGE_END_SELECTED_BIT = 64
}
