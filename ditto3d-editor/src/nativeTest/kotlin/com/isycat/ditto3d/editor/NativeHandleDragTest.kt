@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package com.isycat.ditto3d.editor

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.ViewPreset
import com.isycat.ditto3d.core.projectToPixel
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.ViewportPressEvent
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Image
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The whole way of a drag, from the pointer through the kernel to the window: the handles stay on the object in every picture. */
class NativeHandleDragTest {
    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    @Test
    fun theHandlesStayOnAnObjectWhileItIsDraggedAndDropped() = dragged { doc, start, frame ->
        doc.interaction.onPrimaryRelease(wasDrag = true)
        repeat(SETTLE_FRAMES) { frame() }
        assertTrue((doc.objectCentre() - start).length() > MOVED, "The object was not dropped where it was dragged")
    }

    @Test
    fun theyGoBackWithAnObjectWhoseDragIsCalledOff() = dragged { doc, start, frame ->
        doc.interaction.gizmo.finishDrag(commit = false, cancelled = true)
        repeat(SETTLE_FRAMES) { frame() }
        assertTrue((doc.objectCentre() - start).length() < MOVED, "The object did not go back")
    }

    /** Drags the first object of a new scene by the middle of its handles and then does [end], and looks at each frame of the window. */
    private fun dragged(end: suspend (Ditto3dDocument, start: Vec3, suspend () -> Unit) -> Unit) = inWindow { doc, window ->
        val pictures = ArrayList<Image>()
        suspend fun frame() {
            pictures += window.render(pictures.size * FRAME_NS)
            delay(FRAME_MS)
        }
        repeat(SETTLE_FRAMES) { frame() }
        val start = doc.objectCentre()
        val (x, y) = checkNotNull(doc.shownCamera.projectToPixel(checkNotNull(doc.shownGizmoOrigin()), WIDTH, HEIGHT))
        doc.interaction.onPrimaryPress(ViewportPressEvent(x / WIDTH, y / HEIGHT))
        assertTrue(doc.interaction.isPrimaryToolDragActive(), "The press took hold of nothing")
        repeat(DRAG_FRAMES) { step ->
            val to = Offset(x + step * 3f, y - step * 2f)
            doc.interaction.onPrimaryDrag(ViewportDragEvent(to.x / WIDTH, to.y / HEIGHT, 3f, -2f, shift = false, ctrl = false))
            frame()
        }
        end(doc, start) { frame() }
        val still = assertNotNull(pictures[SETTLE_FRAMES - 1].pixels().bounds { it < BLACK }, "The object doesn't show")
        val apart = pictures.drop(SETTLE_FRAMES).map { it.pixels().handlesToModel(still.width / 2) }
        assertTrue(apart.max() <= MOST_APART_PX, "The handles were off by $apart px")
    }

    private fun inWindow(check: suspend (Ditto3dDocument, ImageComposeScene) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + coroutineContext[ContinuationInterceptor]!!)
        val extensions = HostExtensions.of(listOf(Ditto3dExtension()))
        val settings = HostSettings(null, Command.STANDARD + Command.LEFT_PANELS, emptyList(), null)
        val docs = HostDocuments(
            "ditto3D",
            extensions,
            Log(),
            NoDialogs,
            scope,
            null,
            settings,
            onQuit = {},
            platform = systemHost,
            newMakesDocument = true,
        )
        var window: ImageComposeScene? = null
        try {
            docs.new(extensions.files.filterIsInstance<Ditto3dDocumentType>().single())
            val doc = assertIs<Ditto3dDocument>(docs.front)
            repeat(LOAD_POLLS) { if (!doc.hasRenderedFrame) delay(LOAD_POLL_MS) }
            assertTrue(doc.hasRenderedFrame, "The new scene never appeared")
            window = ImageComposeScene(WIDTH, HEIGHT, Density(1f), coroutineContext[ContinuationInterceptor]!!) {
                EditorTheme { Ditto3dTheme { SharedViewportArea(doc, showHandles = true, ViewportHudInsets(), small = true) } }
            }
            window.render(0L)
            doc.view.setGizmoMode(GizmoMode.Move)
            // Seen like this, the object is a plain black disc with nothing around it.
            doc.view.setChannelSolo(PbrChannelSolo.Metallic)
            doc.view.toggleGrid()
            doc.view.setProjection(ProjectionMode.Orthographic)
            doc.view.updateCamera { it.snapTo(ViewPreset.Iso).copy(target = Vec3.ZERO, distance = 5f) }
            check(doc, window)
        } finally {
            window?.close()
            docs.documentContext.close()
            scope.cancel()
        }
    }

    private fun Ditto3dDocument.objectCentre() = checkNotNull(state.activeObject()).bounds.center

    private fun Image.pixels() = IntArray(width * height).also { toComposeImageBitmap().readPixels(it) }

    /**
     * From the middle of the object, a black disc of [radius], to that of the handles' white cube. The disc is placed by its
     * left and lower edge, because the number beside the handles covers its right one and the window may cut off its top.
     */
    private fun IntArray.handlesToModel(radius: Float): Float {
        val disc = assertNotNull(bounds { it < BLACK }, "The object doesn't show")
        val middle = Offset(disc.left + radius, disc.bottom - radius)
        val cube = assertNotNull(bounds(Rect(middle, CUBE_PX)) { it > WHITE }, "The handles aren't on the object")
        return (cube.center - middle).getDistance()
    }

    /** Around the pixels [within] a part of the picture whose colours all pass [isPart]. */
    private inline fun IntArray.bounds(within: Rect = Rect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat()), isPart: (Int) -> Boolean): Rect? {
        var found: Rect? = null
        for (y in within.top.toInt().coerceAtLeast(0) until within.bottom.toInt().coerceAtMost(HEIGHT)) {
            for (x in within.left.toInt().coerceAtLeast(0) until within.right.toInt().coerceAtMost(WIDTH)) {
                val pixel = this[y * WIDTH + x]
                if (!isPart(pixel shr 16 and 0xFF) || !isPart(pixel shr 8 and 0xFF) || !isPart(pixel and 0xFF)) continue
                val (px, py) = x.toFloat() to y.toFloat()
                found = found?.let { Rect(minOf(it.left, px), it.top, maxOf(it.right, px), py) } ?: Rect(px, py, px, py)
            }
        }
        return found
    }

    private companion object {
        const val WIDTH = 480
        const val HEIGHT = 360
        const val FRAME_NS = 16_666_667L
        const val FRAME_MS = 16L
        const val SETTLE_FRAMES = 20
        const val DRAG_FRAMES = 25
        const val LOAD_POLLS = 100
        const val LOAD_POLL_MS = 100L
        const val MOVED = 0.2f
        const val MOST_APART_PX = 2f
        const val CUBE_PX = 20f
        const val BLACK = 8
        const val WHITE = 190
    }
}
