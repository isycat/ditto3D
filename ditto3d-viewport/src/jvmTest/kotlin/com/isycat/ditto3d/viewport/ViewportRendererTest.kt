package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoScene
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

class ViewportRendererTest {
    @Test
    fun rendersZeroCopyCubeWithGridAndWritesValidPng() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(2f)
            val surface = scene.surface.syncSurfaceRenderView(cubeId)
            val view = scene.views.syncRenderView(cubeId)
            val overlay = scene.views.syncEditOverlay(cubeId)

            val renderer = ViewportRenderer()
            val pixels = renderer.render(
                targetWidth = 320,
                targetHeight = 240,
                camera = OrbitCamera(distance = 4.5f),
                meshes = listOf(RenderMeshInput(cubeId, surface, overlay, view, selected = true)),
                shading = ShadingMode.StudioPbr,
                showGrid = true,
                showWireframeOverlay = true,
                gizmoOrigin = Vec3.ZERO,
            )

            assertTrue(pixels.size == 320 * 240)
            val uniqueColors = pixels.toSet().size
            assertTrue(uniqueColors > 32, "Expected shaded cube + grid + background, found only $uniqueColors colors")

            val outFile = Files.createTempFile("ditto3d-viewport-test-", ".png").toFile()
            try {
                renderer.writePng(outFile)
                assertTrue(outFile.length() > 512L)
            } finally {
                outFile.delete()
            }
        }
    }
}
