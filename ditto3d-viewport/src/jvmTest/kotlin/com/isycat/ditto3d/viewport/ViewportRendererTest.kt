package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.beginPaintStroke
import com.isycat.ditto3d.kernel.endPaintStroke
import com.isycat.ditto3d.kernel.packDirtyBaseAorm
import com.isycat.ditto3d.kernel.paint3dMaterialDab
import com.isycat.ditto3d.kernel.redoPaint
import com.isycat.ditto3d.kernel.undoPaint
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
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

    @Test
    fun gpuIncrementalDirtyRectPaintUndoRedoUpdatesExactPixels() {
        val size = 256
        val count = size * size
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.2f, subdivisions = 3)
            scene.uv.smartProject(sphereId, angleLimitRad = 0.95f, margin = 0.02f)
            val surface = scene.surface.syncSurfaceRenderView(sphereId)
            val baseTex = Texture2D(size, size, IntArray(count))
            val aormTex = Texture2D(size, size, IntArray(count))
            val req = ViewportRenderRequest(
                width = 160,
                height = 160,
                camera = OrbitCamera(yawRad = 0f, pitchRad = 0f, distance = 3.2f),
                meshes = listOf(
                    RenderMeshInput(
                        sphereId,
                        surface,
                        selected = false,
                        materialTextures = listOf(PbrTextureSet(baseColor = baseTex, aorm = aormTex)),
                    ),
                ),
                shading = ShadingMode.StudioPbr,
                showGrid = false,
            )
            runDirtyRectPaintUndoRedoSuite(scene, sphereId, req, baseTex, aormTex)
        }
    }

    private fun runDirtyRectPaintUndoRedoSuite(
        scene: DittoScene,
        sphereId: Long,
        req: ViewportRenderRequest,
        baseTex: Texture2D,
        aormTex: Texture2D,
    ) {
        val size = baseTex.width
        val count = size * size
        Arena.ofConfined().use { arena ->
            val staging = TestPackStaging(
                base = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                aorm = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                rect = arena.allocate(ValueLayout.JAVA_INT, 4L),
                baseTex = baseTex,
                aormTex = aormTex,
            )
            scene.studio.createMaterialStack(size, size).use { stack ->
                GpuViewportRenderer().use { gpu ->
                    verifyDirtyRectPaintUndoRedo(gpu, stack, sphereId, req, staging)
                }
            }
        }
    }

    private class TestPackStaging(
        val base: MemorySegment,
        val aorm: MemorySegment,
        val rect: MemorySegment,
        val baseTex: Texture2D,
        val aormTex: Texture2D,
    )

    private fun verifyDirtyRectPaintUndoRedo(
        gpu: GpuViewportRenderer,
        stack: com.isycat.ditto3d.kernel.DittoSceneMaterialStack,
        sphereId: Long,
        req: ViewportRenderRequest,
        s: TestPackStaging,
    ) {
        val size = s.baseTex.width
        val count = size * size
        stack.addFillLayer(0.72f, 0.72f, 0.75f, metallic = 0f, roughness = 0.48f)
        val paintLayerId = stack.addPaintLayer()
        val fullRect = assertNotNull(stack.packDirtyBaseAorm(s.base, s.aorm, count, fullRepack = true, s.rect))
        applyPackedRect(s, fullRect, isFull = true)
        assertCenterNeutralGrey(gpu.renderToImageBitmap(req), "initial fill")

        assertTrue(stack.beginPaintStroke(paintLayerId))
        val dab = PaintDab3dParams(paintLayerId, 0f, 0f, 1.2f, 1, 0.95f, 0.06f, 0.06f, 1f, 0f, 0.4f, 0.5f, 0.35f, 1f)
        assertTrue(stack.paint3dMaterialDab(sphereId, MaterialDab3dParams(dab = dab)) > 0)
        assertTrue(stack.endPaintStroke())
        val dabRect = assertNotNull(stack.packDirtyBaseAorm(s.base, s.aorm, count, fullRepack = false, s.rect))
        assertTrue(dabRect[2] < size || dabRect[3] < size, "Expected partial dirty rect, got ${dabRect.toList()}")
        applyPackedRect(s, dabRect, isFull = false)
        assertFrontCenterRedAndSideGrey(gpu.renderToImageBitmap(req))

        assertTrue(stack.undoPaint())
        applyPackedRect(s, assertNotNull(stack.packDirtyBaseAorm(s.base, s.aorm, count, fullRepack = false, s.rect)), isFull = false)
        assertCenterNeutralGrey(gpu.renderToImageBitmap(req), "after paint undo")

        assertTrue(stack.redoPaint())
        applyPackedRect(s, assertNotNull(stack.packDirtyBaseAorm(s.base, s.aorm, count, fullRepack = false, s.rect)), isFull = false)
        assertFrontCenterRedAndSideGrey(gpu.renderToImageBitmap(req))
    }

    private fun applyPackedRect(s: TestPackStaging, rect: IntArray, isFull: Boolean) {
        copyRectToTexture(s.base, s.baseTex, rect, isFull)
        copyRectToTexture(s.aorm, s.aormTex, rect, isFull)
    }

    private fun copyRectToTexture(srcSeg: MemorySegment, tex: Texture2D, rect: IntArray, isFull: Boolean) {
        val dx = rect[0]
        val dy = rect[1]
        val dw = rect[2]
        val dh = rect[3]
        for (row in 0 until dh) {
            val start = (dy + row) * tex.width + dx
            MemorySegment.copy(srcSeg, ValueLayout.JAVA_INT, start.toLong() * 4L, tex.pixels, start, dw)
        }
        if (isFull) tex.bumpRevision() else tex.markDirtyRect(dx, dy, dw, dh)
    }

    private fun assertCenterNeutralGrey(frame: androidx.compose.ui.graphics.ImageBitmap, phase: String) {
        val buf = IntArray(frame.width * frame.height)
        frame.readPixels(buf)
        val centerPx = buf[(frame.height / 2) * frame.width + (frame.width / 2)]
        val r = (centerPx ushr 16) and 0xFF
        val g = (centerPx ushr 8) and 0xFF
        val b = centerPx and 0xFF
        assertTrue(
            kotlin.math.abs(r - b) < 35 && r > 70,
            "Center of sphere must be neutral grey on $phase, got RGB=($r,$g,$b)",
        )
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
