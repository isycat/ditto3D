@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_cube
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NativeViewportBridgeSmokeTest {
    @Test
    fun nativeViewportBridgeRendersCubeIntoSkiaRingSlotAndUvPreviewWorks() {
        val scene = assertNotNull(dm_scene_create())
        val bridge = NativeViewportBridge()
        try {
            val cubeId = dm_mesh_create_cube(scene, 2f).toLong()
            assertTrue(cubeId > 0L)
            val req = NativeViewportRenderRequest(
                width = 320,
                height = 200,
                camera = OrbitCamera(),
                meshes = listOf(NativeMeshDrawRequest(id = cubeId, selected = true)),
            )
            val frame = bridge.render(scene, req)
            assertNotNull(frame, "NativeViewportBridge.render must return a valid Skia ImageBitmap")
            assertTrue(bridge.hasFrame)
            // Render a second frame at a different size to exercise ring resize + reallocation.
            val frame2 = bridge.render(scene, req.copy(width = 640, height = 400))
            assertNotNull(frame2, "NativeViewportBridge.render must succeed after viewport resize")
            val uvBmp = UvCanvasRenderer.render(
                sizePx = 128,
                uvOverlay = UvOverlaySnapshot(floatArrayOf(0f, 0f, 1f, 1f), byteArrayOf(0), 1),
                backdrop = null,
            )
            assertNotNull(uvBmp)
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }
}
