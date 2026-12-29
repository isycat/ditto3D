package com.isycat.ditto3d.viewport

import com.isycat.compose.ditto.DarkColors
import kotlin.test.Test
import kotlin.test.assertEquals

class ViewportPaletteTest {
    @Test
    fun theRendererDrawsWithTheStandardsColors() {
        assertEquals(DarkColors.surface, ViewportPalette.window)
        assertEquals(DarkColors.onSurfaceVariant, ViewportPalette.textSecondary)
        assertEquals(DarkColors.onSurfaceVariant, ViewportPalette.textMuted)
        assertEquals(DarkColors.primary, ViewportPalette.accent)
        assertEquals(DarkColors.axisX, ViewportPalette.axisX)
        assertEquals(DarkColors.axisY, ViewportPalette.axisY)
        assertEquals(DarkColors.axisZ, ViewportPalette.axisZ)
        assertEquals(DarkColors.error, ViewportPalette.error)
    }
}
