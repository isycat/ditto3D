package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.paint3dMaterialDab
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

    @Test
    fun gpu3dPaintDabLandsAtExactFrontCenterOfRenderedSphere() {
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.2f, subdivisions = 3)
            scene.uv.smartProject(sphereId, angleLimitRad = 0.95f, margin = 0.02f)
            val surface = scene.surface.syncSurfaceRenderView(sphereId)
            val pbr = paintRedFrontDabTexture(scene, sphereId, size = 256)
            val req = ViewportRenderRequest(
                width = 160,
                height = 160,
                camera = OrbitCamera(yawRad = 0f, pitchRad = 0f, distance = 3.2f),
                meshes = listOf(RenderMeshInput(sphereId, surface, selected = false, materialTextures = listOf(pbr))),
                shading = ShadingMode.StudioPbr,
                showGrid = false,
            )
            GpuViewportRenderer().use { gpu ->
                assertFrontCenterRedAndSideGrey(gpu.renderToImageBitmap(req))
            }
        }
    }

    private fun paintRedFrontDabTexture(scene: DittoScene, sphereId: Long, size: Int): PbrTextureSet =
        scene.studio.createMaterialStack(size, size).use { stack ->
            stack.addFillLayer(0.72f, 0.72f, 0.75f, metallic = 0f, roughness = 0.48f)
            val paintLayerId = stack.addPaintLayer()
            val hits = stack.paint3dMaterialDab(
                sphereId,
                MaterialDab3dParams(
                    dab = PaintDab3dParams(
                        layerId = paintLayerId,
                        cx = 0f,
                        cy = 0f,
                        cz = 1.2f,
                        channelMask = 1,
                        r = 0.95f,
                        g = 0.06f,
                        b = 0.06f,
                        a = 1f,
                        metallic = 0f,
                        roughness = 0.4f,
                        height = 0.5f,
                        radius = 0.35f,
                        strength = 1f,
                    ),
                ),
            )
            assertTrue(hits > 0, "Expected 3D dab at front of sphere to hit pixels")
            stack.evaluateDirty()
            PbrTextureSet(
                baseColor = Texture2D(size, size, unpackFlippedRgba(stack.packChannelRgba8(0, srgb = true), size)),
                aorm = Texture2D(size, size, IntArray(size * size) { 0xFFFF7A00.toInt() }),
            )
        }

    private fun unpackFlippedRgba(rgba: ByteArray, size: Int): IntArray {
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val srcRow = (size - 1 - y) * size
            val dstRow = y * size
            for (x in 0 until size) {
                val o = (srcRow + x) * 4
                val r = rgba[o].toInt() and 0xFF
                val g = rgba[o + 1].toInt() and 0xFF
                val b = rgba[o + 2].toInt() and 0xFF
                pixels[dstRow + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return pixels
    }

    private fun assertFrontCenterRedAndSideGrey(frame: androidx.compose.ui.graphics.ImageBitmap) {
        val buf = IntArray(frame.width * frame.height)
        frame.readPixels(buf)
        val centerPx = buf[(frame.height / 2) * frame.width + (frame.width / 2)]
        val cr = (centerPx ushr 16) and 0xFF
        val cg = (centerPx ushr 8) and 0xFF
        val cb = centerPx and 0xFF
        assertTrue(
            cr > cg + 80 && cr > cb + 80,
            "Center of rendered sphere must be painted red at exact brush hit, got RGB=($cr,$cg,$cb)",
        )
        val sidePx = buf[(frame.height / 2) * frame.width + (frame.width / 2 - 42)]
        val sr = (sidePx ushr 16) and 0xFF
        val sg = (sidePx ushr 8) and 0xFF
        val sb = sidePx and 0xFF
        assertTrue(
            kotlin.math.abs(sr - sb) < 35,
            "Unpainted side of sphere must stay neutral grey, got RGB=($sr,$sg,$sb)",
        )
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
