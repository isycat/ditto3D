package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.painting.ChannelBlend
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedMask
import com.isycat.ditto3d.core.painting.ImportedPainting
import com.isycat.ditto3d.core.painting.ImportedTextureSet
import com.isycat.ditto3d.core.painting.InvalidPainting
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingPicture
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val SHOWN = 51
private const val HIDDEN = 200
private const val LONG_ENOUGH = 300L

/** Hidden layers of an import get their paint after it shows, and nothing may see them without it. */
class HiddenPaintTest {
    /** A plain picture that can't be loaded before [ready]. */
    private class SlowPicture(private val value: Int, private val ready: CompletableDeferred<Unit>) : PaintingPicture {
        override val width = PAINTING_SIZE
        override val height = PAINTING_SIZE
        override val components = 1

        override suspend fun load(): PaintingPixels {
            ready.await()
            return PaintingPixels(width, height, components, PictureDepth.Bits8, ByteArray(width * height) { value.toByte() })
        }
    }

    private class Import(val doc: Ditto3dDocument, val ready: CompletableDeferred<Unit>, val isClosed: () -> Boolean) {
        val set: PaintSet = checkNotNull(doc.activePaintSet)

        suspend fun layer(name: String) = doc.paint.readLayers(set).single { it.name == name }
        suspend fun roughness() = doc.paint.readStack(set).second.roughness(9, 9)
        suspend fun show(name: String) = doc.paint.editLayer(set, LayerEdit.Props(layer(name).copy(visible = true)), "Show")
    }

    private fun hidden(ready: CompletableDeferred<Unit>, mask: ImportedMask? = null, visible: Boolean = false) = ImportedLayer(
        "Hidden",
        LayerContent.Pixels(mapOf(Standard.Roughness to SlowPicture(HIDDEN, ready))),
        visible = visible,
        channels = mapOf(Standard.Roughness to ChannelBlend()),
        mask = mask,
    )

    private fun opened(layer: (CompletableDeferred<Unit>) -> ImportedLayer = ::hidden, check: suspend Import.() -> Unit) =
        withDocument { doc ->
            val ready = CompletableDeferred<Unit>()
            var closed = false
            val layers = listOf(fill("Below", roughness = SHOWN / 255f), layer(ready))
            val set = ImportedTextureSet("Skin", PAINTING_SIZE, PAINTING_SIZE, layers = layers)
            doc.addPainting("Made up", ImportedPainting(PLANE, listOf(set)) { closed = true })
            val import = Import(doc, ready) { closed }
            assertEquals(SHOWN, import.roughness())
            assertFalse(closed)
            import.check()
        }

    @Test
    fun showingALayerWaitsForItsPaint() = opened {
        show("Hidden")
        delay(LONG_ENOUGH)
        assertFalse(layer("Hidden").visible)
        assertEquals(Announcement.Kind.Running, doc.announcement?.kind)
        ready.complete(Unit)
        doc.awaitIdle()
        assertTrue(isClosed())
        assertEquals(HIDDEN, roughness())
        doc.history.undo()
        doc.awaitIdle()
        assertEquals(SHOWN, roughness())
        doc.history.redo()
        doc.awaitIdle()
        assertEquals(HIDDEN, roughness())
    }

    @Test
    fun aHiddenGroupHidesWhatIsInIt() {
        val masked = { ready: CompletableDeferred<Unit> ->
            val layer = hidden(ready, ImportedMask(MaskContent.Pixels(SlowPicture(255, ready)), invert = true), visible = true)
            ImportedLayer("Group", LayerContent.Group(listOf(layer, hidden(ready, visible = true).copyNamed("Upper"))), visible = false)
        }
        opened(masked) {
            show("Group")
            ready.complete(Unit)
            doc.awaitIdle()
            assertEquals(HIDDEN, roughness())
            doc.paint.editLayer(set, LayerEdit.Props(layer("Upper").copy(visible = false)), "Hide")
            doc.awaitIdle()
            assertEquals(SHOWN, roughness())
        }
    }

    private fun ImportedLayer.copyNamed(name: String) = ImportedLayer(name, content, visible, channels = channels)

    @Test
    fun savingWaitsForAllPaint() = opened {
        val saving = doc.context.scope.async { doc.projectBytes() }
        delay(LONG_ENOUGH)
        assertFalse(saving.isCompleted)
        ready.complete(Unit)
        val copy = emptyDocument(doc.context.scope)
        try {
            assertTrue(copy.loadProjectBytes(saving.await()))
            val reopened = Import(copy, ready, isClosed)
            reopened.show("Hidden")
            copy.awaitIdle()
            assertEquals(HIDDEN, reopened.roughness())
        } finally {
            copy.close()
        }
    }

    @Test
    fun anExportHoldsWhatWasShownBeforeIt() = opened {
        show("Hidden")
        val exporting = doc.context.scope.async {
            doc.paint.finishEdits()
            roughness()
        }
        delay(LONG_ENOUGH)
        assertFalse(exporting.isCompleted)
        ready.complete(Unit)
        assertEquals(HIDDEN, exporting.await())
    }

    @Test
    fun aCopyHasThePaintToo() = opened {
        doc.addLook()
        delay(LONG_ENOUGH)
        ready.complete(Unit)
        doc.awaitIdle()
        val copy = Import(doc, ready, isClosed)
        assertTrue(copy.set != set)
        copy.show("Hidden")
        doc.awaitIdle()
        assertEquals(HIDDEN, copy.roughness())
    }

    @Test
    fun aDamagedLayerIsLeftOutAndNamed() = opened {
        ready.completeExceptionally(InvalidPainting("Damaged"))
        doc.awaitIdle()
        assertTrue(isClosed())
        assertEquals(listOf("Below"), doc.paint.readLayers(set).map { it.name })
        assertTrue("Hidden" in assertNotNull(doc.announcement).text)
        doc.projectBytes()
    }

    @Test
    fun nothingIsSavedOnceTheSceneIsClosed() = opened {
        doc.paint.hiddenPaint.close()
        doc.awaitIdle()
        assertTrue(isClosed())
        assertFailsWith<CancellationException> { doc.projectBytes() }
    }
}
