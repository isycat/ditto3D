@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_cube
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_icosphere
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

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
            assertTrue(Regex("""\d+\.\d ms GPU · \d+\.\d ms copy""") in bridge.hudText, bridge.hudText)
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

    @Test
    fun nativePipelinedFrameIsShownWithoutDrawingTheNextOne() {
        val scene = assertNotNull(dm_scene_create())
        val bridge = NativeViewportBridge()
        try {
            val sphereId = dm_mesh_create_icosphere(scene, 1.0f, 3u).toLong()
            val req = NativeViewportRenderRequest(
                width = 160,
                height = 120,
                camera = OrbitCamera(yawRad = 0.1f, pitchRad = 0.35f, distance = 3.2f),
                meshes = listOf(NativeMeshDrawRequest(id = sphereId)),
            )
            assertNull(bridge.presentReadyFrame(), "Nothing was drawn yet")
            assertNull(bridge.render(scene, req, asyncReadback = true), "The first pipelined frame is still in flight")
            bridge.resetStats()
            val started = TimeSource.Monotonic.markNow()
            var shown = bridge.presentReadyFrame()
            while (shown == null && started.elapsedNow().inWholeMilliseconds < HARVEST_TIMEOUT_MS) {
                shown = bridge.presentReadyFrame()
            }
            assertNotNull(shown, "The in-flight frame must arrive without another draw")
            val st = bridge.stats()
            assertEquals(1L, st.framesReadBack)
            assertEquals(0L, st.framesSubmitted, "Showing a finished frame draws nothing")
            assertNull(bridge.presentReadyFrame(), "A frame is shown once")
            assertNull(bridge.flushPending(), "Nothing is left in flight")
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    @Test
    fun nativePipelinedOrbitSkipsOverlayRebuildsHashingAndFlushesCleanly() {
        val scene = assertNotNull(dm_scene_create())
        val bridge = NativeViewportBridge()
        try {
            val sphereId = dm_mesh_create_icosphere(scene, 1.0f, 3u).toLong()
            assertTrue(sphereId > 0L)
            fun makeReq(yaw: Float) = NativeViewportRenderRequest(
                width = 160,
                height = 120,
                camera = OrbitCamera(yawRad = yaw, pitchRad = 0.35f, distance = 3.2f),
                meshes = listOf(NativeMeshDrawRequest(id = sphereId, selected = true)),
                style = NativeViewportShading(wireframe = 1f),
                sceneOverlays = NativeViewportOverlays(editContext = EditContext.Vertex, inSubEdit = true),
            )
            assertNotNull(bridge.render(scene, makeReq(0.1f), asyncReadback = false))
            bridge.resetStats()
            for (i in 1..6) {
                bridge.render(scene, makeReq(0.1f + i * 0.12f), asyncReadback = true)
            }
            assertNotNull(bridge.flushPending())
            val st = bridge.stats()
            assertEquals(0L, bridge.overlayRebuildCount, "Native orbit must trigger 0 overlay rebuilds")
            assertEquals(0L, st.overlayHashBytes, "Cached native overlay must hash 0 bytes")
            assertEquals(0L, st.overlayUploadBytes, "Cached native overlay must upload 0 bytes")
            assertEquals(0L, st.vboBytesUploaded, "Native orbit must upload 0 VBO bytes")
            assertEquals(0L, st.iboUploads, "Native orbit must perform 0 IBO uploads")
            assertTrue(st.framesReadBack >= 1L, "Native pipelined orbit + flush must read back frames")
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    @Test
    fun theWireframeIsMadeOnlyWhereItShows() {
        val scene = assertNotNull(dm_scene_create())
        val bridge = NativeViewportBridge()
        try {
            val sphereId = dm_mesh_create_icosphere(scene, 1.0f, 3u).toLong()
            fun draw(share: Float) = assertNotNull(
                bridge.render(
                    scene,
                    NativeViewportRenderRequest(
                        width = 160,
                        height = 120,
                        camera = OrbitCamera(distance = 3.2f),
                        meshes = listOf(NativeMeshDrawRequest(id = sphereId)),
                        style = NativeViewportShading(wireframe = share),
                    ),
                    asyncReadback = false,
                ),
            )
            draw(0f)
            assertEquals(0L, bridge.overlayRebuildCount, "No edges are made at 0%")
            assertEquals(0L, bridge.stats().overlayUploadBytes)
            draw(0.5f)
            assertEquals(1L, bridge.overlayRebuildCount)
            draw(0.5f)
            assertEquals(1L, bridge.overlayRebuildCount)
            draw(1f)
            assertEquals(2L, bridge.overlayRebuildCount, "Another strength is another colour")
            draw(0f)
            assertEquals(2L, bridge.overlayRebuildCount)
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    private companion object {
        const val HARVEST_TIMEOUT_MS = 5_000L
    }
}
