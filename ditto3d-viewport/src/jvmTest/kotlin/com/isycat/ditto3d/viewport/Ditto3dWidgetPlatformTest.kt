package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.Color
import toolkit.ui.widgetPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private const val EXPECTED_ACCENT = 0xFFBCB1F1

class Ditto3dWidgetPlatformTest {
    @Test
    fun `service loader selects Ditto3dWidgetPlatform ahead of toolkit-ui default`() {
        assertIs<Ditto3dWidgetPlatform>(widgetPlatform)
        assertEquals(Color(EXPECTED_ACCENT), Ditto3dTheme.colors.accent)
    }
}
