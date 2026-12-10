package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoScene
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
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

    @Test
    fun gpuPaintTextureUpdateNeverOverwritesBaseColorWithAormOrange() {
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.2f, subdivisions = 3)
            scene.uv.smartProject(sphereId)
            val surface = scene.surface.syncSurfaceRenderView(sphereId)
            val texW = 64
            val texH = 64
            val count = texW * texH
            val basePixels = IntArray(count) { 0xFFB8B8BF.toInt() }
            val aormPixels = IntArray(count) { 0xFFFF7A00.toInt() }
            val baseTex = Texture2D(texW, texH, basePixels)
            val aormTex = Texture2D(texW, texH, aormPixels)
            val pbr = PbrTextureSet(baseColor = baseTex, aorm = aormTex)
            val req = ViewportRenderRequest(
                width = 160,
                height = 120,
                camera = OrbitCamera(distance = 3.2f),
                meshes = listOf(RenderMeshInput(sphereId, surface, selected = false, materialTextures = listOf(pbr))),
                shading = ShadingMode.StudioPbr,
                showGrid = false,
            )

            GpuViewportRenderer().use { gpu ->
                val frame1 = gpu.renderToImageBitmap(req)
                assertNoAormOrangeLeak(frame1, "frame1 initial upload")

                // Simulate active Paint brush stroke bumping both baseColor and AORM revisions.
                for (i in 0 until count / 2) basePixels[i] = 0xFF6688FF.toInt()
                baseTex.bumpRevision()
                aormTex.bumpRevision()

                val frame2 = gpu.renderToImageBitmap(req)
                assertNoAormOrangeLeak(frame2, "frame2 paint dab revision bump")
            }
        }
    }

    private fun assertNoAormOrangeLeak(bitmap: androidx.compose.ui.graphics.ImageBitmap, phase: String) {
        val buf = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(buf)
        var orangeCount = 0
        var litSphereCount = 0
        for (px in buf) {
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            if (r > 70 || g > 70 || b > 70) litSphereCount++
            if (r > 180 && g in 50..165 && b < 45) orangeCount++
        }
        assertTrue(litSphereCount > 500, "Expected visible sphere pixels on $phase, got $litSphereCount")
        assertEquals(0, orangeCount, "AORM texture leaked onto BaseColor ($orangeCount orange pixels on $phase)")
    }
}
