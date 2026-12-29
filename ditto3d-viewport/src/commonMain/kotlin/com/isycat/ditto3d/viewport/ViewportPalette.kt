package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.Color

/**
 * The colors the renderer itself draws with (background, grid, gizmos, cursors). They are the
 * design standard's colors, written out because the shared parts have no iOS variant. A test holds them to it.
 */
object ViewportPalette {
    val window: Color = Color(0xFF111118)

    /** The soft light that Background shows behind the model, and what it fades to. */
    val glow: Color = Color(0xFF211F2D)

    /** Its middle in shares of the view, and its radius as a share of the way from there to the farthest corner. */
    const val GLOW_CENTER_X = 0.5f
    const val GLOW_CENTER_Y = 0.48f
    const val GLOW_REACH = 0.62f
    val glowGround: Color = Color(0xFF111017)
    val textSecondary: Color = Color(0xFFA9A7C1)
    val textMuted: Color = Color(0xFFA9A7C1)
    val accent: Color = Color(0xFFBCB1F1)

    /** Planes, lines and points that only help to build, as in every ditto app. */
    val constructing: Color = Color(0xFFDAAA3F)
    val axisX: Color = Color(0xFFE5534B)
    val axisY: Color = Color(0xFF57AB5A)
    val axisZ: Color = Color(0xFF6B9CF6)
    val error: Color = Color(0xFFF2B8B5)

    /** The ground grid at the opacity that it has until a person sets another. */
    val grid: GridStyle = GridStyle(
        line = textSecondary.copy(alpha = 0.2f),
        axisX = Color(0xFFE8A5A0).copy(alpha = 0.488f),
        axisZ = Color(0xFFA5C3F0).copy(alpha = 0.488f),
    )
}
