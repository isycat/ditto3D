package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.decodePng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration

private const val EDGE = 512
private const val ORANGE = 0xFFF08010.toInt()
private const val BLACK = 0xFF000000.toInt()

/** The layers of a model hold its pictures in another size and with other edges, so undoing must bring back the pictures themselves. */
class UndoneImportedTexturesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val documents = ArrayList<Ditto3dDocument>()

    /** Thin stripes, which don't survive in a smaller texture. */
    private val picture: Texture2D = run {
        val image = BufferedImage(EDGE, EDGE, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until EDGE) for (x in 0 until EDGE) image.setRGB(x, y, if ((x + y) % 3 == 0) BLACK else ORANGE)
        val bytes = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        assertNotNull(Texture2D.decodePng(PictureFile("pumpkin.png", bytes)))
    }

    private fun scene(test: suspend (Ditto3dDocument, PaintSet) -> Unit) = runBlocking {
        try {
            val doc = documentWithCube(scope).also(documents::add)
            val id = assertNotNull(doc.state.activeObjectId)
            // A copy of the cube that has no layers yet.
            val bare = doc.primitives.cube(2f)
            doc.state = doc.state.withRemovedObject(id).withAddedObject(doc.primitives.objectInfo(bare, "Pumpkin"))
            doc.primitives.smartProject(bare, ScenePaintLayers.SMART_ANGLE_RAD, ScenePaintLayers.SMART_MARGIN)
            doc.texturesByMesh = mapOf(bare to listOf(PbrTextureSet(baseColor = picture)))
            test(doc, doc.paintSet(bare))
        } finally {
            documents.forEach { it.close() }
            scope.cancel()
        }
    }

    private fun Ditto3dDocument.shownColor(): Texture2D? = texturesByMesh.getValue(state.order.single()).single().baseColor

    private suspend fun Ditto3dDocument.uvsOf(id: Long): List<Float> = platform.readUvOverlay(id).edgePairs.toList()

    private suspend fun Ditto3dDocument.stroke(set: PaintSet, cancelled: Boolean = false) {
        history.beginGesture(EditScope.paint(set)) { paint.endPaintStroke(set) }
        paint.beginPaintStroke(set)
        paint.attachTexture(set, paint.paintRibbon(set, listOf(Vec3(0f, 1f, 0f)), triIndex = -1, recordUndo = false))
        history.endGesture("Stroke", cancelled) { paint.endPaintStroke(set) }
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.undoOne() {
        history.undo()
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.redoOne() {
        history.redo()
        awaitIdle()
    }

    @Test
    fun undoingTheFirstStrokeShowsThePicturesOfTheModel() = scene { doc, set ->
        val uvs = doc.uvsOf(set.mesh)
        doc.stroke(set)
        doc.stroke(set)
        assertNotSame(picture, doc.shownColor())
        doc.undoOne()
        assertNotSame(picture, doc.shownColor(), "One stroke is left")
        val one = assertNotNull(doc.shownColor()).pixels.copyOf()
        doc.undoOne()
        assertSame(picture, doc.shownColor())
        assertEquals(uvs, doc.uvsOf(set.mesh))
        doc.redoOne()
        assertTrue(one.contentEquals(assertNotNull(doc.shownColor()).pixels), "The stroke is there again")
        doc.undoOne()
        assertSame(picture, doc.shownColor())
        doc.stroke(set)
        assertNotSame(picture, doc.shownColor())
        doc.undoOne()
        assertSame(picture, doc.shownColor())
    }

    @Test
    fun layersAreAsDetailedAsThePictures() = scene { doc, set ->
        val edge = 4096
        val fine = Texture2D(edge, edge, IntArray(edge * edge) { if (it % 3 == 0) BLACK else ORANGE }, file = picture.file)
        doc.texturesByMesh = mapOf(set.mesh to listOf(PbrTextureSet(baseColor = fine)))
        doc.paint.ensureLayers(set)
        assertEquals(edge, doc.paint.stacks.getValue(set).width)
    }

    @Test
    fun aCancelledStrokeLeavesThePictures() = scene { doc, set ->
        doc.stroke(set, cancelled = true)
        assertFalse(doc.history.canUndo)
        assertSame(picture, doc.shownColor())
    }

    @Test
    fun undoingAnEditOfTheLayersShowsThePictures() = scene { doc, set ->
        doc.history.run("Fill", EditScope.paint(set)) { doc.paint.runEdit(set, LayerEdit.Fill(FillLayerConfig())) }
        assertNotSame(picture, doc.shownColor())
        doc.undoOne()
        assertSame(picture, doc.shownColor())
    }

    @Test
    fun undoingASliderWhileItsSmallCopyShowsLeavesThePictures() = scene { doc, set ->
        val layer = doc.paint.readLayers(set).first()
        doc.paint.liveEdits.slowEdit = Duration.ZERO
        for (opacity in listOf(0.2f, 0.5f)) doc.paint.updateLive(set, layer.id, LayerEdit.Props(layer.copy(opacity = opacity)))
        await { doc.shownColor()?.width == LiveEdits.EDGE }
        doc.undoOne()
        assertFalse(doc.history.canUndo)
        assertSame(picture, doc.shownColor())
    }

    /** The full textures of a slider come a moment after it rests, which can be while its undo still runs. */
    @Test
    fun undoingASliderAsItsFullTexturesComeLeavesThePictures() = scene { doc, set ->
        val layer = doc.paint.readLayers(set).first()
        doc.paint.liveEdits.slowEdit = Duration.ZERO
        for (pause in 100L..200L step 10L) {
            for (opacity in listOf(0.2f, 0.5f)) doc.paint.updateLive(set, layer.id, LayerEdit.Props(layer.copy(opacity = opacity)))
            await { doc.shownColor()?.width == LiveEdits.EDGE }
            delay(pause)
            while (doc.history.canUndo) doc.undoOne()
            assertSame(picture, doc.shownColor(), "Undone after $pause ms")
        }
    }

    @Test
    fun undoingANewUvLayoutShowsThePicturesWithTheOldUvs() = scene { doc, set ->
        doc.paint.ensureLayers(set)
        val uvs = doc.uvsOf(set.mesh)
        doc.history.run("Unwrap", EditScope.meshAndPaint(set.mesh)) {
            doc.primitives.smartProject(set.mesh, 0.2f, 0.1f)
            doc.syncPaintAfterUvChange(set.mesh)
        }
        assertNotSame(picture, doc.shownColor(), "The pictures don't fit the new UVs")
        doc.stroke(set)
        doc.undoOne()
        assertNotSame(picture, doc.shownColor(), "The UVs are still the new ones")
        doc.undoOne()
        assertSame(picture, doc.shownColor())
        assertEquals(uvs, doc.uvsOf(set.mesh))
    }

    @Test
    fun aFileSavedAfterUndoingHasThePictures() = scene { doc, set ->
        doc.stroke(set)
        doc.undoOne()
        val copy = emptyDocument(scope).also(documents::add)
        assertTrue(copy.loadProjectBytes(doc.projectBytes()))
        val shown = assertNotNull(copy.shownColor())
        assertEquals(picture.file?.name, shown.file?.name)
        assertTrue(picture.pixels.contentEquals(shown.pixels))
        // Painting in the opened file and undoing it does the same.
        val again = copy.paintSet(copy.state.order.single())
        copy.stroke(again)
        assertNull(copy.shownColor()?.file)
        copy.undoOne()
        assertSame(shown, copy.shownColor())
    }
}
