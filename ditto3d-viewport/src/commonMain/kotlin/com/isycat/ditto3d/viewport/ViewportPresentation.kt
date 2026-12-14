package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.core.OrbitCamera

interface ViewportPresentation {
    val hudText: String

    @Composable
    fun Present(fallbackBitmap: ImageBitmap?, cameraProvider: () -> OrbitCamera, modifier: Modifier)
}
