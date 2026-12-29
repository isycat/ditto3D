package com.isycat.ditto3d.viewport

import com.isycat.compose.ditto.GridLook

/** The "Grid opacity" of the preferences, which the ground of a graph follows too. Whoever holds the preferences sets [opacity]. */
object GraphGround {
    var opacity: () -> Float = { GridLook.OPACITY }
}
