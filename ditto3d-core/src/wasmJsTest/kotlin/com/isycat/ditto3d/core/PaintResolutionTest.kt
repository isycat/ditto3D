package com.isycat.ditto3d.core

import kotlin.test.Test
import kotlin.test.assertEquals

class PaintResolutionTest {
    @Test
    fun newWebScenesUseTheBrowserPaintBudget() {
        assertEquals(1024, SceneDocumentState().paintBrush.textureResolution)
        assertEquals(2048, PaintBrushState(textureResolution = 2048).textureResolution)
    }
}
