package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.decodePng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val EDGE = 32
private const val RED = 0xFFFF0000.toInt()
private const val GREEN = 0xFF00FF00.toInt()
private const val TILTED = 0xFFCC80E6.toInt()

/** Textures that came with a model are in the project, so the model looks the same wherever the project is opened. */
class SavedTexturesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val documents = ArrayList<Ditto3dDocument>()

    private fun picture(name: String, argb: Int): Texture2D {
        val image = BufferedImage(EDGE, EDGE, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, EDGE, EDGE, IntArray(EDGE * EDGE) { argb }, 0, EDGE)
        val bytes = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        return assertNotNull(Texture2D.decodePng(PictureFile(name, bytes)))
    }

    private fun document() = emptyDocument(scope).also(documents::add)

    private suspend fun reopened(from: Ditto3dDocument) = document().also { assertTrue(it.loadProjectBytes(from.projectBytes())) }

    private fun scene(sameUvs: Boolean, textures: List<PbrTextureSet>, test: suspend (Ditto3dDocument, Long) -> Unit) = runBlocking {
        try {
            val doc = document()
            val id = doc.sceneFiles.readSceneFile("fbx", twoMaterialBoxes(sameUvs)).meshes.single().id
            doc.texturesByMesh = mapOf(id to textures)
            doc.state =
                doc.state.withAddedObject(doc.primitives.objectInfo(id, "Boxes").copy(paintSlots = doc.sceneFiles.materialNames(id)))
            test(doc, id)
        } finally {
            documents.forEach { it.close() }
            scope.cancel()
        }
    }

    private fun Ditto3dDocument.shown(): List<PbrTextureSet> = texturesByMesh.getValue(state.order.single())

    private fun assertSameTextures(wanted: List<PbrTextureSet>, shown: List<PbrTextureSet>) {
        fun PbrTextureSet.all() = listOf(baseColor, aorm, emissive, normal, openPbr)
        assertEquals(wanted.size, shown.size)
        for ((before, after) in wanted.flatMap { it.all() }.zip(shown.flatMap { it.all() })) {
            assertEquals(before?.file?.name, after?.file?.name)
            assertContentEquals(before?.pixels, after?.pixels)
        }
    }

    private val redSet = listOf(PbrTextureSet(baseColor = picture("red.png", RED)))
    private val twoSets = run {
        val normal = picture("shared_normal.png", TILTED)
        listOf(RED, GREEN).map { PbrTextureSet(baseColor = picture("color$it.png", it), normal = normal) }
    }

    @Test
    fun anUnpaintedModelKeepsItsTexturesThroughTwoSaves() = scene(sameUvs = false, twoSets) { doc, _ ->
        val copy = reopened(doc)
        assertSameTextures(twoSets, copy.shown())
        val (first, second) = copy.shown()
        assertSame(first.normal, second.normal, "A picture that two materials share is in the file once")
        assertSameTextures(twoSets, reopened(copy).shown())
    }

    @Test
    fun materialsThatOverlapKeepTheirTexturesOnceThereAreLayers() = scene(sameUvs = true, twoSets) { doc, id ->
        for (set in doc.shownPaintSets(id)) doc.paint.readStack(set)
        val copy = reopened(doc)
        assertEquals(listOf(0, 1), copy.paint.setsOf(copy.state.order.single()).mapNotNull { it.slot }.sorted())
        assertSameTextures(twoSets, copy.shown())
    }

    @Test
    fun aModelWithChangedLayersShowsThose() = scene(sameUvs = false, redSet) { doc, id ->
        val (_, before) = doc.paint.readStack(doc.paintSet(id))
        doc.paint.attachTexture(doc.paintSet(id), before)
        val copy = reopened(doc)
        assertNotNull(copy.paint.stacks[copy.paintSet(copy.state.order.single())])
        assertNull(copy.shown().first().baseColor?.file)
        assertContentEquals(before.baseColor?.pixels, copy.shown().first().baseColor?.pixels)
    }

    @Test
    fun layersThatNobodyChangedDoNotReplaceThePictures() = scene(sameUvs = false, redSet) { doc, id ->
        doc.paint.readStack(doc.paintSet(id))
        val copy = reopened(doc)
        assertNotNull(copy.paint.stacks[copy.paintSet(copy.state.order.single())])
        assertSameTextures(redSet, copy.shown())
    }
}
