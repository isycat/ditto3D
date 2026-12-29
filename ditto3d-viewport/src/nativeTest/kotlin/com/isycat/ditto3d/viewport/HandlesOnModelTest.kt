@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)

package com.isycat.ditto3d.viewport

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import cnames.structs.DmScene
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.cinterop.dm_edit_begin_transform
import com.isycat.ditto3d.kernel.cinterop.dm_edit_update_transform
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_icosphere
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import kotlin.coroutines.ContinuationInterceptor
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.TimeSource

/** Draws the view as a window does, 60 times a second, while each picture of the model comes late from another thread. */
class HandlesOnModelTest {
    private class View(val camera: OrbitCamera, val at: Vec3 = Vec3.ZERO)

    @Test
    fun theyStayOnItWhileTheViewTurns() = whileMoving { t -> View(START.pan(0.5f, 0.3f).orbit(sin(t * 3f), sin(t * 2f) * 0.3f)) }

    @Test
    fun theyStayOnItWhileTheViewMoves() = whileMoving { t -> View(START.pan(sin(t * 5f) * 0.6f, sin(t * 7f) * 0.3f)) }

    @Test
    fun theyStayOnItWhileTheViewZooms() = whileMoving { t -> View(START.pan(0.5f, 0.3f).zoom(1f + sin(t * 5f) * 0.12f)) }

    @Test
    fun theyStayOnAnObjectThatIsDragged() = whileMoving { t -> View(START, Vec3(sin(t * 5f) * 0.4f, sin(t * 7f) * 0.3f, 0f)) }

    /** Shows [views] by the second, and measures in each picture of the window how far the handles are from the sphere's middle. */
    private fun whileMoving(views: (Float) -> View) {
        for (work in listOf(Duration.ZERO, 25.milliseconds)) {
            val apart = inWindow(work, views)
            println("$work a picture: ${apart.size} pictures, median ${apart.sorted()[apart.size / 2]} px, most ${apart.max()} px")
            assertTrue(apart.max() <= MOST_APART_PX, "With $work of work before each picture the handles were ${apart.max()} px off")
        }
    }

    private fun inWindow(work: Duration, views: (Float) -> View): List<Float> = runBlocking {
        val scene = assertNotNull(dm_scene_create())
        val bridge = NativeViewportBridge()
        val kernel = newSingleThreadContext("kernel")
        var view by mutableStateOf(views(0f))
        val sphere = dm_mesh_create_icosphere(scene, 1f, 5u).toLong()
        dm_edit_begin_transform(scene, sphere.toULong())
        val requests = Channel<View>(Channel.CONFLATED)
        val window = ImageComposeScene(WIDTH, HEIGHT, Density(1f), coroutineContext[ContinuationInterceptor]!!) {
            Ditto3dTheme {
                Ditto3dViewport(
                    frameBitmap = null,
                    cameraProvider = { view.camera },
                    interactions = NoInteractions,
                    directViewport = bridge,
                    gizmoMode = GizmoMode.Move,
                    gizmoOrigin = bridge.shownHandles ?: view.at,
                    small = true,
                )
            }
        }
        try {
            val drawing = CoroutineScope(kernel).launch {
                for (next in requests) {
                    delay(work)
                    bridge.draw(scene, sphere, next)
                }
            }
            measure(window, bridge) { seconds ->
                view = views(seconds)
                requests.trySend(view)
            }.also {
                requests.close()
                drawing.join()
            }
        } finally {
            window.close()
            withContext(kernel) {
                bridge.close()
                dm_scene_destroy(scene)
            }
            kernel.close()
        }
    }

    private fun NativeViewportBridge.draw(scene: CPointer<DmScene>, sphere: Long, view: View) {
        val moved = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, view.at.x, view.at.y, view.at.z, 1f)
        moved.usePinned { dm_edit_update_transform(scene, sphere.toULong(), it.addressOf(0)) }
        val style = NativeViewportShading(showGrid = false, channelSolo = PbrChannelSolo.Metallic)
        val meshes = listOf(NativeMeshDrawRequest(sphere))
        val request = NativeViewportRenderRequest(WIDTH, HEIGHT, view.camera, meshes, style, handles = view.at)
        render(scene, request, asyncReadback = true)
    }

    /** Draws [PICTURES] frames of the window that show the model, on time, and only then looks at them. */
    private suspend fun measure(window: ImageComposeScene, bridge: NativeViewportBridge, step: (Float) -> Unit): List<Float> {
        val pictures = ArrayList<Image>()
        val started = TimeSource.Monotonic.markNow()
        var frame = 0
        while (pictures.size < PICTURES) {
            check(frame < MOST_FRAMES) { "Only ${pictures.size} pictures showed the model" }
            step(frame / FRAMES_PER_SECOND)
            val picture = window.render(frame * FRAME_NS)
            if (bridge.shownCamera != null) pictures += picture else picture.close()
            frame++
            delay((frame * FRAME_NS).nanoseconds - started.elapsedNow())
        }
        return pictures.map { it.handlesToModel() }
    }

    /** From the middle of the sphere, which is black, to that of the handles' white cube. */
    private fun Image.handlesToModel(): Float {
        val pixels = IntArray(width * height).also { toComposeImageBitmap().readPixels(it) }
        val model = assertNotNull(pixels.middleOf { r, g, b -> r < BLACK && g < BLACK && b < BLACK }, "The sphere doesn't show")
        val cube = assertNotNull(pixels.middleOf { r, g, b -> r > WHITE && g > WHITE && b > WHITE }, "The handles don't show")
        return (cube - model).getDistance()
    }

    private inline fun IntArray.middleOf(isPart: (red: Int, green: Int, blue: Int) -> Boolean): Offset? {
        var left = WIDTH
        var right = -1
        var top = HEIGHT
        var bottom = -1
        for (at in indices) {
            val pixel = this[at]
            if (!isPart(pixel shr 16 and 0xFF, pixel shr 8 and 0xFF, pixel and 0xFF)) continue
            left = minOf(left, at % WIDTH)
            right = maxOf(right, at % WIDTH)
            top = minOf(top, at / WIDTH)
            bottom = at / WIDTH
        }
        return if (right < 0) null else Offset((left + right) / 2f, (top + bottom) / 2f)
    }

    private companion object {
        const val WIDTH = 480
        const val HEIGHT = 360
        const val PICTURES = 60
        const val MOST_FRAMES = 600
        const val FRAMES_PER_SECOND = 60f
        const val FRAME_NS = 16_666_667L
        const val MOST_APART_PX = 2f
        const val BLACK = 8
        const val WHITE = 190
        val START = OrbitCamera(distance = 4.2f, projection = ProjectionMode.Orthographic)
        val NoInteractions = ViewportInteractions({ _, _ -> }, { _, _ -> }, { _, _ -> }, {}, onTurn = { _, _ -> })
    }
}
