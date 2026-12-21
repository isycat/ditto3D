package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SurfaceRenderView
import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class VulkanViewportRendererTest {
    @Test
    fun vulkanOrMetalRendersLitSphereAndTopDownSculptClaySmoothly() {
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.2f, subdivisions = 4)
            val surface = scene.surface.syncSurfaceRenderView(sphereId)
            VulkanViewportRenderer(scene).use { gpu ->
                assertTrue(gpu.isAvailable, "Expected dittomesh-gpu Vulkan or Metal backend to be available")
                assertTrue(
                    gpu.backendName.startsWith("Vulkan") || gpu.backendName.startsWith("Metal"),
                    "Expected Vulkan or Metal backend, got ${gpu.backendName}",
                )
                val topDown = OrbitCamera(yawRad = 0.2f, pitchRad = 1.54f, distance = 3.0f)
                val req = ViewportRenderRequest(
                    width = 160,
                    height = 160,
                    camera = topDown,
                    meshes = listOf(RenderMeshInput(sphereId, surface, selected = true)),
                    shading = ShadingMode.SculptClay,
                    showGrid = false,
                )
                val frame = assertNotNull(gpu.renderToImageBitmap(req), "Vulkan/Metal render returned null")
                val pixels = IntArray(frame.width * frame.height)
                frame.readPixels(pixels)
                val centerPx = pixels[(frame.height / 2) * frame.width + (frame.width / 2)]
                val centerLuma = (((centerPx ushr 16) and 0xFF) + ((centerPx ushr 8) and 0xFF) + (centerPx and 0xFF)) / 3
                assertTrue(centerLuma > 80, "Center sphere pixel should be lit clay, got luma=$centerLuma")

                val y = frame.height / 2
                val maxStep = (48 until 112).maxOf { x ->
                    val c0 = pixels[y * frame.width + x]
                    val c1 = pixels[y * frame.width + x + 1]
                    val l0 = (((c0 ushr 16) and 0xFF) + ((c0 ushr 8) and 0xFF) + (c0 and 0xFF)) / 3
                    val l1 = (((c1 ushr 16) and 0xFF) + ((c1 ushr 8) and 0xFF) + (c1 and 0xFF)) / 3
                    abs(l1 - l0)
                }
                assertTrue(maxStep < 14, "Top-down SculptClay must have zero circular discontinuity (maxStep=$maxStep)")
            }
        }
    }

    @Test
    fun vulkanBridgeRingReusesAtMostThreeBitmapsAndRendersEditOverlays() {
        val bridge = DirectViewportBridge()
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(1.8f)
            scene.setMode(cubeId, MeshMode.Edit)
            scene.edit.setSelected(cubeId, SelectionDomain.Face, 0, true)
            val srv = scene.surface.syncSurfaceRenderView(cubeId)
            val ov = scene.views.syncEditOverlay(cubeId)
            val rv = scene.views.syncRenderView(cubeId)
            val t2f = scene.surface.triToFace(cubeId)
            val mesh = RenderMeshInput(cubeId, srv, ov, rv, t2f.triToFace, t2f.count, selected = true)

            val gpu = VulkanViewportRenderer(scene)
            try {
                val seen = java.util.Collections.newSetFromMap(
                    java.util.IdentityHashMap<androidx.compose.ui.graphics.ImageBitmap, Boolean>(),
                )
                for (i in 0 until 20) {
                    val req = ViewportRenderRequest(
                        width = 240,
                        height = 180,
                        camera = OrbitCamera(yawRad = 0.5f + i * 0.05f, pitchRad = 0.4f, distance = 4.2f),
                        meshes = listOf(mesh),
                        shading = ShadingMode.StudioPbr,
                        showGrid = true,
                        showWireframeOverlay = true,
                        editContext = EditContext.Face,
                        inSubEdit = true,
                    )
                    assertTrue(gpu.renderToBridge(req, bridge), "Vulkan renderToBridge failed on frame $i")
                    val bmp = assertNotNull(bridge.currentFrame)
                    assertEquals(240, bmp.width)
                    assertEquals(180, bmp.height)
                    seen.add(bmp)
                }
                assertTrue(seen.size <= 3, "Recycled Vulkan ring must allocate <= 3 ImageBitmaps, saw ${seen.size}")
                assertTrue(
                    bridge.gpuRendererName.startsWith("Vulkan") || bridge.gpuRendererName.startsWith("Metal"),
                    "HUD renderer label must report Vulkan/Metal, got ${bridge.gpuRendererName}",
                )
            } finally {
                gpu.close(bridge)
            }
        }
    }

    @Test
    fun vulkanOpenPbrCoatFuzzSubsurfaceAndFallbackRenderDistinctResponses() {
        fun solidTex(argb: Int): Texture2D = Texture2D(4, 4, IntArray(16) { argb })
        fun argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
        fun metrics(frame: androidx.compose.ui.graphics.ImageBitmap): Triple<Double, Double, Double> {
            val w = frame.width
            val h = frame.height
            val pixels = IntArray(w * h)
            frame.readPixels(pixels)
            val cx = w / 2.0
            val cy = h / 2.0
            var maxLum = 0.0
            var rimSum = 0.0
            var rimN = 0
            var shadowR = 0.0
            var shadowN = 0
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val px = pixels[y * w + x]
                    val r = (px ushr 16) and 0xFF
                    val g = (px ushr 8) and 0xFF
                    val b = px and 0xFF
                    val lum = (r + g + b) / 3.0
                    if (lum > maxLum) maxLum = lum
                    val dist = kotlin.math.hypot(x - cx, y - cy)
                    if (dist in 52.0..63.0) {
                        rimSum += lum
                        rimN++
                    }
                    if (x < cx - 18 && y > cy + 10) {
                        shadowR += r
                        shadowN++
                    }
                }
            }
            return Triple(maxLum, rimSum / maxOf(1, rimN), shadowR / maxOf(1, shadowN))
        }

        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.15f, subdivisions = 4)
            scene.uv.smartProject(sphereId, angleLimitRad = 0.65f, margin = 0.02f)
            val surface = scene.surface.syncSurfaceRenderView(sphereId)
            val camera = OrbitCamera(yawRad = 0f, pitchRad = 0.27f, distance = 2.85f)
            val darkMatte = solidTex(argb(255, 36, 44, 62))
            val matteAorm = solidTex(argb(255, 255, 245, 0))
            val warmBase = solidTex(argb(255, 160, 74, 54))
            VulkanViewportRenderer(scene).use { gpu ->
                fun render(pbr: PbrTextureSet) = metrics(
                    assertNotNull(
                        gpu.renderToImageBitmap(
                            ViewportRenderRequest(
                                width = 160,
                                height = 160,
                                camera = camera,
                                meshes = listOf(RenderMeshInput(sphereId, surface, materialTextures = listOf(pbr))),
                                shading = ShadingMode.StudioPbr,
                                showGrid = false,
                            ),
                        ),
                    ),
                )
                val ordinary = render(PbrTextureSet(baseColor = darkMatte, aorm = matteAorm))
                val coated = render(PbrTextureSet(baseColor = darkMatte, aorm = matteAorm, openPbr = solidTex(argb(0, 255, 16, 0))))
                val fuzzed = render(PbrTextureSet(baseColor = darkMatte, aorm = matteAorm, openPbr = solidTex(argb(0, 0, 26, 255))))
                val warmPlain = render(PbrTextureSet(baseColor = warmBase, aorm = matteAorm))
                val warmSss = render(PbrTextureSet(baseColor = warmBase, aorm = matteAorm, openPbr = solidTex(argb(255, 0, 26, 0))))
                assertTrue(coated.first > ordinary.first + 40.0, "Coat highlight missing: ordinary=$ordinary coated=$coated")
                assertTrue(fuzzed.second > ordinary.second + 10.0, "Fuzz rim missing: ordinary=$ordinary fuzzed=$fuzzed")
                assertTrue(warmSss.third > warmPlain.third + 5.0, "Subsurface wrap missing: plain=$warmPlain sss=$warmSss")
            }
        }
    }

    @Test
    fun vulkanOrbitAndPipelinedDragAvoidOverlayRebuildsHashingAndFullVboUploads() {
        val bridge = DirectViewportBridge()
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(1.0f, subdivisions = 4)
            scene.setMode(sphereId, MeshMode.Edit)
            for (v in 0 until 4) scene.edit.setSelected(sphereId, SelectionDomain.Vertex, v, true)
            val srv = scene.surface.syncSurfaceRenderView(sphereId)
            val ov = scene.views.syncEditOverlay(sphereId)
            val rv = scene.views.syncRenderView(sphereId)
            val t2f = scene.surface.triToFace(sphereId)
            val mesh = RenderMeshInput(sphereId, srv, ov, rv, t2f.triToFace, t2f.count, selected = true)

            val gpu = VulkanViewportRenderer(scene)
            try {
                fun makeReq(yaw: Float) = ViewportRenderRequest(
                    width = 160,
                    height = 120,
                    camera = OrbitCamera(yawRad = yaw, pitchRad = 0.35f, distance = 3.2f),
                    meshes = listOf(mesh),
                    shading = ShadingMode.StudioPbr,
                    showGrid = true,
                    showWireframeOverlay = true,
                    editContext = EditContext.Vertex,
                    inSubEdit = true,
                )
                assertTrue(gpu.renderToBridge(makeReq(0.2f), bridge, asyncReadback = false))
                val initialVboBytes = gpu.stats().vboBytesUploaded
                assertTrue(initialVboBytes >= 2500L * 48L, "Expected full initial VBO upload, got $initialVboBytes")

                // 1. 8 pipelined orbit frames: 0 overlay rebuilds, 0 overlay CPU hash bytes, 0 VBO/IBO uploads!
                gpu.resetStats()
                for (i in 1..8) {
                    assertTrue(gpu.renderToBridge(makeReq(0.2f + i * 0.1f), bridge, asyncReadback = true))
                }
                gpu.flushPendingToBridge(bridge)
                val orbitStats = gpu.stats()
                assertEquals(0L, gpu.overlayRebuildCount, "Orbit must trigger 0 overlay rebuilds")
                assertEquals(0L, orbitStats.overlayHashBytes, "Cached overlay generation must hash 0 bytes")
                assertEquals(0L, orbitStats.overlayUploadBytes, "Cached overlay must upload 0 bytes")
                assertEquals(0L, orbitStats.vboBytesUploaded, "Orbit must upload 0 VBO bytes")
                assertEquals(0L, orbitStats.iboUploads, "Orbit must perform 0 IBO uploads")
                assertEquals(0L, orbitStats.meshBgCreates, "Orbit must create 0 new bind groups")
                assertTrue(orbitStats.framesReadBack >= 1L, "Pipelined orbit + flush must read back frames")

                // 2. Edit-mode drag of 4 verts: strictly partial VBO upload (< 20% of full) and 0 IBO uploads!
                gpu.resetStats()
                scene.edit.beginTransformDrag(sphereId)
                val mat = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0.05f, 0.08f, 0f, 1f)
                scene.edit.updateTransformDrag(sphereId, mat)
                val srv2 = scene.surface.syncSurfaceRenderView(sphereId)
                val rv2 = scene.views.syncRenderView(sphereId)
                val dragReq = makeReq(1.0f).copy(
                    meshes = listOf(mesh.copy(surfaceView = srv2, overlayRenderView = rv2)),
                )
                assertTrue(gpu.renderToBridge(dragReq, bridge, asyncReadback = false))
                val dragStats = gpu.stats()
                assertEquals(1L, dragStats.vboPartialUploads, "Edit drag must use partial VBO upload")
                assertEquals(0L, dragStats.vboFullUploads, "Edit drag must not trigger full VBO upload")
                assertEquals(0L, dragStats.iboUploads, "Edit drag must not re-upload IBO")
                assertTrue(
                    dragStats.vboBytesUploaded in 1L until (initialVboBytes / 5L),
                    "Expected partial VBO bytes < 20% of $initialVboBytes, got ${dragStats.vboBytesUploaded}",
                )
            } finally {
                gpu.close(bridge)
            }
        }
    }

    @Test
    fun vulkanBatchedMultiRectTextureUploadUpdatesCpuAndNativeTextures() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(1.8f)
            scene.uv.smartProject(cubeId, angleLimitRad = 0.95f, margin = 0.02f)
            val surface = scene.surface.syncSurfaceRenderView(cubeId)
            val cam = OrbitCamera(yawRad = 0.45f, pitchRad = 0.35f, distance = 3.2f)
            val size = 128
            val darkArgb = 0xFF141820.toInt()
            val brightRedArgb = 0xFFF02820.toInt()
            val rects = intArrayOf(0, 0, 64, 64, 64, 64, 64, 64, 0, 64, 64, 64, 64, 0, 64, 64)

            VulkanViewportRenderer(scene).use { gpu ->
                val cpuTex = Texture2D(size, size, IntArray(size * size) { darkArgb })
                val redBeforeCpu = renderCubeAvgRed(gpu, cubeId, surface, cam, cpuTex)
                cpuTex.pixels.fill(brightRedArgb)
                cpuTex.markDirtyRects(rects, 4)
                val redAfterCpu = renderCubeAvgRed(gpu, cubeId, surface, cam, cpuTex)
                assertTrue(redAfterCpu > redBeforeCpu + 20.0, "Batched CPU multi-rect upload must update rendered pixels")

                verifyNativeBatchedMultiRectUpload(gpu, cubeId, surface, cam, rects)
            }
        }
    }

    private fun renderCubeAvgRed(
        gpu: VulkanViewportRenderer,
        cubeId: Long,
        surface: SurfaceRenderView,
        cam: OrbitCamera,
        tex: Texture2D,
    ): Double {
        val req = ViewportRenderRequest(
            width = 96,
            height = 96,
            camera = cam,
            meshes = listOf(RenderMeshInput(cubeId, surface, materialTextures = listOf(PbrTextureSet(baseColor = tex)))),
            shading = ShadingMode.StudioPbr,
            showGrid = false,
        )
        val frame = assertNotNull(gpu.renderToImageBitmap(req))
        val px = IntArray(frame.width * frame.height)
        frame.readPixels(px)
        return px.map { (it ushr 16) and 0xFF }.average()
    }

    private fun verifyNativeBatchedMultiRectUpload(
        gpu: VulkanViewportRenderer,
        cubeId: Long,
        surface: SurfaceRenderView,
        cam: OrbitCamera,
        rects: IntArray,
    ) {
        val size = 128
        val darkArgb = 0xFF141820.toInt()
        val brightRedArgb = 0xFFF02820.toInt()
        Arena.ofConfined().use { arena ->
            val seg = arena.allocate(ValueLayout.JAVA_INT, (size * size).toLong())
            for (i in 0 until size * size) seg.setAtIndex(ValueLayout.JAVA_INT, i.toLong(), darkArgb)
            val nativeTex = nativeTexture2D(size, size, seg)
            val redBeforeNative = renderCubeAvgRed(gpu, cubeId, surface, cam, nativeTex)
            for (i in 0 until size * size) seg.setAtIndex(ValueLayout.JAVA_INT, i.toLong(), brightRedArgb)
            nativeTex.markDirtyRectsNative(rects, 4, isFullRect = false)
            val redAfterNative = renderCubeAvgRed(gpu, cubeId, surface, cam, nativeTex)
            assertTrue(redAfterNative > redBeforeNative + 20.0, "Batched native multi-rect upload must update rendered pixels")
        }
    }
}
