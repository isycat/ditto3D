package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import com.isycat.ditto3d.viewport.VulkanViewportRenderer
import kotlin.test.assertNotNull

/** The frame for [request]; fails the test on a machine that can't draw one. */
internal fun VulkanViewportRenderer.frame(request: ViewportRenderRequest): ImageBitmap =
    assertNotNull(renderToImageBitmap(request), "no Vulkan or Metal device")
