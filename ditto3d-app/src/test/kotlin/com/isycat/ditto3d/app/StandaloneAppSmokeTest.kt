package com.isycat.ditto3d.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.viewport.DirectGlViewport
import com.isycat.ditto3d.viewport.DirectViewportBridge
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import toolkit.ui.OffScreen
import toolkit.ui.host.SceneWindow
import java.awt.Rectangle
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StandaloneAppSmokeTest {
    @Test
    fun programConfigAndHeadlessSmokePass() {
        val program = buildDitto3dProgram()
        assertEquals("ditto3d", program.id)
        assertEquals("ditto3D", program.name)

        val smokeOut = HeadlessCli.runSmoke()
        assertTrue(smokeOut.startsWith("DITTO3D SMOKE OK"))
    }

    @Test
    fun headlessCaptureProducesValidPng() {
        val tmpPng = Files.createTempFile("ditto3d-app-capture-", ".png")
        try {
            val report = HeadlessCli.runCapture(
                HeadlessCliOptions(
                    captureFile = tmpPng,
                    width = 320,
                    height = 240,
                ),
            )
            assertTrue(report.vertexCount >= 8)
            assertTrue(report.triangleCount >= 12)
            assertTrue(Files.size(tmpPng) > 512L)
        } finally {
            Files.deleteIfExists(tmpPng)
        }
    }

    @Test
    fun sceneWindowActivatesDirectZeroReadbackGlAndSkips3dOnHover() {
        if (System.getProperty("os.name").orEmpty().lowercase().contains("linux")) {
            OffScreen.start()
        } else {
            OffScreen.install()
        }
        DittoScene.open().use { scene ->
            val id = scene.primitives.createCube(2.0f)
            scene.edit.subdivideCatmullClark(id, levels = 4)
            val srv = scene.surface.syncSurfaceRenderView(id)
            val lock = ReentrantLock()
            var cam by mutableStateOf(OrbitCamera(distance = 4.2f))
            val bridge = DirectViewportBridge().apply {
                configureDirectGl(lock) { w, h ->
                    ViewportRenderRequest(
                        width = w,
                        height = h,
                        camera = cam,
                        meshes = listOf(RenderMeshInput(id, srv, selected = true)),
                        showGrid = true,
                    )
                }
            }
            var win: SceneWindow? = null
            try {
                SwingUtilities.invokeAndWait {
                    win = SceneWindow("direct-gl-test") {
                        Ditto3dTheme {
                            DirectGlViewport(
                                bridge = bridge,
                                fallbackBitmap = null,
                                cameraProvider = { cam },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }.also { it.show(Rectangle(0, 0, LIVE_W, LIVE_H)) }
                }
                val activeWin = requireNotNull(win)
                verifyDirectGlRenderedAndHoverSkips3d(activeWin, bridge) { cam = cam.orbit(ORBIT_STEP_RAD, 0f) }
            } finally {
                win?.let { w -> SwingUtilities.invokeAndWait { w.close() } }
            }
        }
    }

    private fun verifyDirectGlRenderedAndHoverSkips3d(activeWin: SceneWindow, bridge: DirectViewportBridge, stepCamera: () -> Unit) {
        val firstPic = captureOnEdt(activeWin)
        System.getenv("DITTO3D_DIRECT_GL_CAPTURE")?.takeIf { it.isNotBlank() }?.let { out ->
            javax.imageio.ImageIO.write(firstPic, "png", java.io.File(out))
        }
        assertTrue(bridge.isDirectGlAvailable(), "DirectGlTextureHost must activate on live SceneWindow OpenGL context")
        assertTrue(bridge.hasFrame, "DirectGlViewport must report a rendered frame")
        val centerRgb = firstPic.getRGB(firstPic.width / 2, firstPic.height / 2)
        val cornerRgb = firstPic.getRGB(CORNER_PX, CORNER_PX)
        assertTrue(
            centerRgb != cornerRgb,
            "Direct GL viewport must render shaded 3D geometry in center (not flat backdrop): " +
                "center=0x${centerRgb.toUInt().toString(HEX_RADIX)}, corner=0x${cornerRgb.toUInt().toString(HEX_RADIX)}, " +
                "size=${firstPic.width}x${firstPic.height}, hud=${bridge.hudText}, renders=${bridge.directRenderCount}",
        )

        val rendersBeforeHover = bridge.directRenderCount
        repeat(HOVER_STEPS) { i ->
            SwingUtilities.invokeAndWait {
                bridge.updateBrushCursor(SculptCursorState(Vec3(0f, (i - HOVER_HALF) * HOVER_DY, 1f), Vec3.UNIT_Z, 0.25f))
            }
        }
        captureOnEdt(activeWin)
        assertEquals(rendersBeforeHover, bridge.directRenderCount, "Hovering brush cursor must execute 0 extra 3D GPU renders")

        repeat(ORBIT_STEPS) {
            SwingUtilities.invokeAndWait {
                stepCamera()
                bridge.invalidateScene()
            }
            captureOnEdt(activeWin)
        }
        val orbitRenders = bridge.directRenderCount - rendersBeforeHover
        assertTrue(orbitRenders >= ORBIT_STEPS.toLong(), "Each orbit step should render on the direct GPU texture")
    }

    private fun captureOnEdt(win: SceneWindow): java.awt.image.BufferedImage {
        var future: java.util.concurrent.CompletableFuture<java.awt.image.BufferedImage>? = null
        SwingUtilities.invokeAndWait { future = win.capture() }
        return requireNotNull(future).get(CAPTURE_TIMEOUT_SEC, TimeUnit.SECONDS)
    }

    private companion object {
        const val LIVE_W = 640
        const val LIVE_H = 400
        const val CORNER_PX = 4
        const val HOVER_STEPS = 10
        const val HOVER_HALF = 5
        const val HOVER_DY = 0.02f
        const val ORBIT_STEPS = 12
        const val ORBIT_STEP_RAD = 0.05f
        const val CAPTURE_TIMEOUT_SEC = 10L
        const val HEX_RADIX = 16
        const val NANOS_PER_MS = 1_000_000.0
    }
}
