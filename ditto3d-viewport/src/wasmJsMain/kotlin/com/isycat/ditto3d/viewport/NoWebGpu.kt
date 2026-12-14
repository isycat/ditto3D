package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.viewport.i18n.ViewportStrings
import toolkit.ui.Label

object NoWebGpu : ViewportPresentation {
    override val hudText = ""

    @Composable
    override fun Present(fallbackBitmap: ImageBitmap?, cameraProvider: () -> OrbitCamera, modifier: Modifier) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Label(ViewportStrings.webgpuUnavailable())
        }
    }
}
