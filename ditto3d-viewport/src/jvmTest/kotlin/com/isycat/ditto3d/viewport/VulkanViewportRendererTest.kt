package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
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
}
