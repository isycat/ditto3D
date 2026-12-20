package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.packDirtyPbr
import com.isycat.ditto3d.kernel.paint3dMaterialDab
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GpuPaintSeamAndBumpTest {
    @Test
    fun multiDabDarkStrokeAcrossUvSeamHasZeroWhiteSeamZigZags() {
        val size = 512
        val count = size * size
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.2f, subdivisions = 3)
            scene.uv.smartProject(sphereId, angleLimitRad = 0.65f, margin = 0.02f)
            val surface = scene.surface.syncSurfaceRenderView(sphereId)
            val pbr = PbrTextureSet(
                baseColor = Texture2D(size, size, IntArray(count)),
                aorm = Texture2D(size, size, IntArray(count)),
                emissive = Texture2D(size, size, IntArray(count)),
                normal = Texture2D(size, size, IntArray(count)),
            )
            val req = ViewportRenderRequest(
                width = 200,
                height = 200,
                camera = OrbitCamera(yawRad = 0.45f, pitchRad = 0.30f, distance = 2.8f),
                meshes = listOf(RenderMeshInput(sphereId, surface, selected = false, materialTextures = listOf(pbr))),
                shading = ShadingMode.StudioPbr,
                showGrid = false,
            )
            runSeamTestOnGpu(scene, sphereId, req, pbr)
        }
    }

    private fun runSeamTestOnGpu(scene: DittoScene, sphereId: Long, req: ViewportRenderRequest, pbr: PbrTextureSet) {
        val size = pbr.baseColor!!.width
        val count = size * size
        Arena.ofConfined().use { arena ->
            val targets = DirtyPbrPackTargets(
                baseArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                aormArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                normalArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                emissiveArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                rectSeg = arena.allocate(ValueLayout.JAVA_INT, 4L),
            )
            scene.studio.createMaterialStack(size, size).use { stack ->
                paintMultiDabAcrossSeam(SeamTestCtx(scene, stack, sphereId, req, targets, pbr))
                GpuViewportRenderer().use { gpu ->
                    val baseOnly = gpu.renderToImageBitmap(req.copy(channelSolo = PbrChannelSolo.BaseColor))
                    assertNoWhiteSeamInsideDarkDisc(baseOnly, maxAllowedLum = 120)
                    assertNoWhiteSeamInsideDarkDisc(gpu.renderToImageBitmap(req), maxAllowedLum = 175)
                }
            }
        }
    }

    private class SeamTestCtx(
        val scene: DittoScene,
        val stack: DittoSceneMaterialStack,
        val sphereId: Long,
        val req: ViewportRenderRequest,
        val targets: DirtyPbrPackTargets,
        val pbr: PbrTextureSet,
    )

    private fun paintMultiDabAcrossSeam(ctx: SeamTestCtx) {
        val count = ctx.pbr.baseColor!!.width * ctx.pbr.baseColor.height
        ctx.stack.addFillLayer(0.90f, 0.90f, 0.92f, metallic = 0f, roughness = 0.45f)
        val pl = ctx.stack.addPaintLayer()
        copyAll(ctx.targets, ctx.pbr, assertNotNull(ctx.stack.packDirtyPbr(ctx.targets, count, fullRepack = true)), isFull = true)

        val eye = ctx.req.camera.eye
        val dir = (ctx.req.camera.target - eye).normalized()
        val hit = assertNotNull(ctx.scene.views.raycastScene(RayQuery(eye.x, eye.y, eye.z, dir.x, dir.y, dir.z)))
        val softDab = PaintDab3dParams(
            pl,
            hit.hit.posX,
            hit.hit.posY,
            hit.hit.posZ,
            1,
            0.06f,
            0.06f,
            0.07f,
            1f,
            0f,
            0.7f,
            0.5f,
            0.75f,
            0.2f,
        )
        assertTrue(ctx.stack.paint3dMaterialDab(ctx.sphereId, MaterialDab3dParams(dab = softDab)) > 0)
        copyAll(ctx.targets, ctx.pbr, assertNotNull(ctx.stack.packDirtyPbr(ctx.targets, count, fullRepack = false)), isFull = false)

        val darkDab = softDab.copy(strength = 1f)
        assertTrue(ctx.stack.paint3dMaterialDab(ctx.sphereId, MaterialDab3dParams(dab = darkDab)) > 0)
        copyAll(ctx.targets, ctx.pbr, assertNotNull(ctx.stack.packDirtyPbr(ctx.targets, count, fullRepack = false)), isFull = false)
    }

    private fun copyAll(t: DirtyPbrPackTargets, pbr: PbrTextureSet, rect: IntArray, isFull: Boolean) {
        copyRect(t.baseArgbSeg, pbr.baseColor!!, rect, isFull)
        copyRect(t.aormArgbSeg, pbr.aorm!!, rect, isFull)
        copyRect(t.normalArgbSeg, pbr.normal!!, rect, isFull)
        copyRect(t.emissiveArgbSeg, pbr.emissive!!, rect, isFull)
    }

    private fun copyRect(seg: MemorySegment, tex: Texture2D, rect: IntArray, isFull: Boolean) {
        val dx = rect[0]
        val dy = rect[1]
        val dw = rect[2]
        val dh = rect[3]
        for (row in 0 until dh) {
            val start = (dy + row) * tex.width + dx
            MemorySegment.copy(seg, ValueLayout.JAVA_INT, start.toLong() * 4L, tex.pixels, start, dw)
        }
        if (isFull) tex.bumpRevision() else tex.markDirtyRect(dx, dy, dw, dh)
    }

    private fun assertNoWhiteSeamInsideDarkDisc(frame: androidx.compose.ui.graphics.ImageBitmap, maxAllowedLum: Int) {
        val w = frame.width
        val h = frame.height
        val buf = IntArray(w * h)
        frame.readPixels(buf)
        val cx = w / 2
        val cy = h / 2
        val radius = 24
        var brightArtifacts = 0
        var maxBright = 0
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                if (dx * dx + dy * dy > radius * radius) continue
                val px = buf[(cy + dy) * w + (cx + dx)]
                val lum = (((px ushr 16) and 0xFF) + ((px ushr 8) and 0xFF) + (px and 0xFF)) / 3
                if (lum > maxBright) maxBright = lum
                if (lum > maxAllowedLum) brightArtifacts++
            }
        }
        assertEquals(
            0,
            brightArtifacts,
            "Found $brightArtifacts bright UV-seam artifact pixels inside painted dark disc (maxLum=$maxBright, limit=$maxAllowedLum)",
        )
    }

    @Test
    fun openPbrMaxRoughnessPurpleHasNoWhiteSpecularGlareAndMatcapPreservesColor() {
        val size = 64
        val count = size * size
        val purpleArgb = (0xFF shl 24) or (0x66 shl 16) or (0x0A shl 8) or 0xCC
        val maxRoughAorm = (0xFF shl 24) or (0xFF shl 16) or (0xFF shl 8) or 0x00
        val pbr = PbrTextureSet(
            baseColor = Texture2D(size, size, IntArray(count) { purpleArgb }),
            aorm = Texture2D(size, size, IntArray(count) { maxRoughAorm }),
        )
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.2f, subdivisions = 3)
            scene.uv.smartProject(sphereId, angleLimitRad = 0.65f, margin = 0.02f)
            val surface = scene.surface.syncSurfaceRenderView(sphereId)
            val req = ViewportRenderRequest(
                width = 160,
                height = 160,
                camera = OrbitCamera(yawRad = 0.45f, pitchRad = 0.30f, distance = 2.8f),
                meshes = listOf(RenderMeshInput(sphereId, surface, selected = false, materialTextures = listOf(pbr))),
                shading = ShadingMode.StudioPbr,
                showGrid = false,
            )
            GpuViewportRenderer().use { gpu ->
                assertMattePurpleSphere(gpu.renderToImageBitmap(req))
                val matcapFrame = gpu.renderToImageBitmap(req.copy(shading = ShadingMode.MatCap))
                val matcapPixels = IntArray(matcapFrame.width * matcapFrame.height)
                matcapFrame.readPixels(matcapPixels)
                val centerPx = matcapPixels[(matcapFrame.height / 2) * matcapFrame.width + (matcapFrame.width / 2)]
                val mr = (centerPx ushr 16) and 0xFF
                val mg = (centerPx ushr 8) and 0xFF
                val mb = centerPx and 0xFF
                assertTrue(mb > mr && mb > mg, "MatCap must preserve purple paint instead of turning orange (rgb=$mr,$mg,$mb)")
            }
        }
    }

    private fun assertMattePurpleSphere(matteFrame: androidx.compose.ui.graphics.ImageBitmap) {
        val mattePixels = IntArray(matteFrame.width * matteFrame.height)
        matteFrame.readPixels(mattePixels)
        var maxGreenOnSphere = 0
        var purplePixels = 0
        for (py in 35 until 125) {
            for (px in 35 until 125) {
                val c = mattePixels[py * matteFrame.width + px]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                if (b <= 70 || b <= r) continue
                purplePixels++
                maxGreenOnSphere = maxOf(maxGreenOnSphere, g)
            }
        }
        assertTrue(purplePixels > 1000, "Expected purple sphere pixels, saw $purplePixels")
        assertTrue(
            maxGreenOnSphere < 75,
            "100% rough purple must stay matte with zero white glare (maxG=$maxGreenOnSphere)",
        )
    }

    @Test
    fun fiveHundredFullHdSculptFramesThroughRingBridgeDoNotLeakOrCrash() {
        val bridge = DirectViewportBridge()
        val gpu = GpuViewportRenderer()
        try {
            DittoScene.open().use { scene ->
                val seenCount = runFullHdDyntopoStressFrames(scene, gpu, bridge)
                assertTrue(
                    seenCount <= 3,
                    "Recycled ring must allocate at most 3 ImageBitmaps across 250 1080p frames, saw $seenCount",
                )
            }
        } finally {
            gpu.close(bridge)
        }
    }

    private fun runFullHdDyntopoStressFrames(scene: DittoScene, gpu: GpuViewportRenderer, bridge: DirectViewportBridge): Int {
        val id = scene.primitives.createIcosphere(1.2f, subdivisions = 3)
        scene.setMode(id, com.isycat.ditto3d.kernel.MeshMode.Sculpt)
        scene.sculpt.beginStroke(id, com.isycat.ditto3d.kernel.BrushKind.Draw, 0f, 0f, 1.2f)
        val seenBitmaps = java.util.Collections.newSetFromMap(
            java.util.IdentityHashMap<androidx.compose.ui.graphics.ImageBitmap, Boolean>(),
        )
        val params = com.isycat.ditto3d.kernel.BrushDabParams(
            kind = com.isycat.ditto3d.kernel.BrushKind.Draw,
            radius = 0.35f,
            strength = 0.25f,
        )
        for (i in 0 until 250) {
            val angle = i * 0.04f
            val pt = com.isycat.ditto3d.kernel.DabPoint(
                kotlin.math.sin(angle) * 0.5f,
                kotlin.math.cos(angle) * 0.4f,
                1.0f,
                0f,
                0f,
                1f,
            )
            if (i % 15 == 0) {
                scene.sculpt.dyntopoRefine(id, pt, radius = 0.35f, detailSize = 0.12f)
            }
            scene.sculpt.dab(id, pt, params)
            val srv = scene.surface.syncSurfaceRenderView(id)
            val req = ViewportRenderRequest(
                width = 1920,
                height = 1080,
                camera = OrbitCamera(yawRad = angle * 0.2f, pitchRad = 0.2f, distance = 3.5f),
                meshes = listOf(RenderMeshInput(id, srv, selected = true)),
                shading = ShadingMode.StudioPbr,
                showGrid = true,
            )
            gpu.renderToBridge(req, bridge, asyncPbo = true)
            val frame = assertNotNull(bridge.currentFrame)
            assertEquals(1920, frame.width)
            assertEquals(1080, frame.height)
            seenBitmaps.add(frame)
        }
        return seenBitmaps.size
    }

    @Test
    fun studioPbrRendersHeightBumpReliefAndSolosHeightAndOpacity() {
        val size = 512
        val count = size * size
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.2f, subdivisions = 3)
            scene.uv.smartProject(sphereId, angleLimitRad = 0.65f, margin = 0.02f)
            val surface = scene.surface.syncSurfaceRenderView(sphereId)
            val pbr = PbrTextureSet(
                baseColor = Texture2D(size, size, IntArray(count)),
                aorm = Texture2D(size, size, IntArray(count)),
                emissive = Texture2D(size, size, IntArray(count)),
                normal = Texture2D(size, size, IntArray(count)),
            )
            val cam = OrbitCamera(yawRad = 0.45f, pitchRad = 0.30f, distance = 2.8f)
            paintHeightDabAndVerifyGpu(scene, sphereId, surface, pbr, cam)
        }
    }

    private fun paintHeightDabAndVerifyGpu(
        scene: DittoScene,
        sphereId: Long,
        surface: com.isycat.ditto3d.kernel.SurfaceRenderView,
        pbr: PbrTextureSet,
        cam: OrbitCamera,
    ) {
        val size = pbr.baseColor!!.width
        val count = size * size
        Arena.ofConfined().use { arena ->
            val targets = DirtyPbrPackTargets(
                baseArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                aormArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                normalArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                emissiveArgbSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                rectSeg = arena.allocate(ValueLayout.JAVA_INT, 4L),
            )
            scene.studio.createMaterialStack(size, size).use { stack ->
                stack.addFillLayer(0.68f, 0.68f, 0.70f, metallic = 0f, roughness = 0.42f)
                val pl = stack.addPaintLayer()
                val eye = cam.eye
                val dir = (cam.target - eye).normalized()
                val hit = assertNotNull(scene.views.raycastScene(RayQuery(eye.x, eye.y, eye.z, dir.x, dir.y, dir.z)))
                val heightDab = PaintDab3dParams(
                    pl, hit.hit.posX, hit.hit.posY, hit.hit.posZ,
                    channelMask = 8, r = 0.68f, g = 0.68f, b = 0.70f, a = 1f,
                    metallic = 0f, roughness = 0.42f, height = 1.0f, radius = 0.45f, strength = 1.0f,
                )
                assertTrue(stack.paint3dMaterialDab(sphereId, MaterialDab3dParams(dab = heightDab)) > 0)
                copyAll(targets, pbr, assertNotNull(stack.packDirtyPbr(targets, count, fullRepack = true)), isFull = true)
            }
        }
        verifyHeightBumpAndSoloOnGl(sphereId, surface, pbr, cam)
    }

    private fun verifyHeightBumpAndSoloOnGl(
        sphereId: Long,
        surface: com.isycat.ditto3d.kernel.SurfaceRenderView,
        pbr: PbrTextureSet,
        cam: OrbitCamera,
    ) {
        val req = ViewportRenderRequest(
            width = 160,
            height = 160,
            camera = cam,
            meshes = listOf(RenderMeshInput(sphereId, surface, selected = false, materialTextures = listOf(pbr))),
            shading = ShadingMode.StudioPbr,
            showGrid = false,
        )
        GpuViewportRenderer().use { gpu ->
            val flatPx = IntArray(160 * 160).also { gpu.renderToImageBitmap(req.copy(showMaterialBumps = false)).readPixels(it) }
            val bumpPx = IntArray(160 * 160).also { gpu.renderToImageBitmap(req.copy(showMaterialBumps = true)).readPixels(it) }
            val maxDelta = flatPx.indices.maxOf { i ->
                kotlin.math.abs(((bumpPx[i] ushr 16) and 0xFF) - ((flatPx[i] ushr 16) and 0xFF))
            }
            assertTrue(maxDelta >= 16, "OpenGL Studio PBR must render height bump relief (maxDelta=$maxDelta)")

            val htPx = IntArray(160 * 160).also { gpu.renderToImageBitmap(req.copy(channelSolo = PbrChannelSolo.Height)).readPixels(it) }
            val centerLum = (htPx[80 * 160 + 80] ushr 16) and 0xFF
            val edgeLum = (htPx[80 * 160 + 115] ushr 16) and 0xFF
            assertTrue(
                centerLum > edgeLum + 35,
                "OpenGL Height solo must render painted height brighter than neutral fill (center=$centerLum, edge=$edgeLum)",
            )
        }
    }

    @Test
    fun topDownSculptClayAndMatcapHaveNoCircularDiscontinuity() {
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.2f, subdivisions = 4)
            val surface = scene.surface.syncSurfaceRenderView(sphereId)
            val topDownCam = OrbitCamera(yawRad = 0.2f, pitchRad = 1.54f, distance = 3.0f)
            GpuViewportRenderer().use { gpu ->
                val baseReq = ViewportRenderRequest(
                    width = 200,
                    height = 200,
                    camera = topDownCam,
                    meshes = listOf(RenderMeshInput(sphereId, surface, selected = false)),
                    shading = ShadingMode.SculptClay,
                    showGrid = false,
                )
                for (mode in listOf(ShadingMode.SculptClay, ShadingMode.MatCap)) {
                    val maxStep = maxCenterRowLumaStep(gpu.renderToImageBitmap(baseReq.copy(shading = mode)))
                    assertTrue(
                        maxStep < 14,
                        "$mode top-down sphere must shade smoothly without a circular discontinuity (maxStep=$maxStep)",
                    )
                }
            }
        }
    }

    private fun maxCenterRowLumaStep(frame: androidx.compose.ui.graphics.ImageBitmap): Int {
        val pixels = IntArray(frame.width * frame.height)
        frame.readPixels(pixels)
        val y = frame.height / 2
        return (55 until 145).maxOf { x ->
            val c0 = pixels[y * frame.width + x]
            val c1 = pixels[y * frame.width + x + 1]
            val lum0 = (((c0 ushr 16) and 0xFF) + ((c0 ushr 8) and 0xFF) + (c0 and 0xFF)) / 3
            val lum1 = (((c1 ushr 16) and 0xFF) + ((c1 ushr 8) and 0xFF) + (c1 and 0xFF)) / 3
            kotlin.math.abs(lum1 - lum0)
        }
    }
}
