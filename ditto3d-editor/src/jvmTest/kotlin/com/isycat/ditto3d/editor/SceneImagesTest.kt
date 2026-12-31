package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.ViewPreset
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val WIDTH = 32
private const val HEIGHT = 16
private const val RED = 0xFFFF0000.toInt()
private const val GREEN = 0xFF00FF00.toInt()
private const val CLOSE = 1e-4f

/** Pictures from files become flat meshes in the scene that show them. */
class SceneImagesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val documents = ArrayList<Ditto3dDocument>()
    private val folder: File = createTempDirectory("images").toFile()

    private fun file(name: String): FilePath {
        val image = BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH) image.setRGB(x, y, if (y < HEIGHT / 2) RED else GREEN)
        return FilePath.of(File(folder, name).also { ImageIO.write(image, "png", it) }.path)
    }

    private fun scene(cube: Boolean, test: suspend (Ditto3dDocument) -> Unit) = runBlocking {
        try {
            test((if (cube) documentWithCube(scope) else emptyDocument(scope)).also(documents::add))
        } finally {
            documents.forEach { it.close() }
            scope.cancel()
            folder.deleteRecursively()
        }
    }

    private suspend fun Ditto3dDocument.drop(vararg names: String) = recorded { assertTrue(dropped(names.map(::file))) }

    private fun Ditto3dDocument.named(name: String): SceneObjectInfo = state.objectsById.values.single { it.name == name }

    private fun Ditto3dDocument.shownOn(name: String): Texture2D = assertNotNull(texturesByMesh.getValue(named(name).id).single().baseColor)

    private fun assertClose(wanted: Vec3, found: Vec3) = assertTrue((wanted - found).length() < CLOSE, "$found is not $wanted")

    @Test
    fun aDroppedImageStandsAtItsOwnProportions() = scene(cube = false) { doc ->
        doc.drop("wolf.png")
        val wolf = doc.named("wolf")
        assertClose(Vec3(-1f, 0f, 0f), wolf.bounds.min)
        assertClose(Vec3(1f, 1f, 0f), wolf.bounds.max)
        assertEquals(setOf(wolf.id), doc.state.selectedIds)
        assertEquals(WIDTH to HEIGHT, doc.shownOn("wolf").let { it.width to it.height })
    }

    @Test
    fun severalStandInARowBesideTheModel() = scene(cube = true) { doc ->
        doc.camera = doc.camera.snapTo(ViewPreset.Right)
        doc.drop("front.png", "side.png")
        val (front, side) = doc.named("front").bounds to doc.named("side").bounds
        // Seen from the right, where Z runs to the left.
        assertTrue(front.min.z > side.max.z)
        assertTrue(front.max.z < doc.named("Cube").bounds.min.z)
        assertEquals(doc.named("Cube").bounds.min.y, front.min.y, CLOSE)
    }

    @Test
    fun undoneAndRedoneItShowsAgain() = scene(cube = true) { doc ->
        doc.drop("wolf.png")
        doc.undo.undo()
        await { doc.state.order.size == 1 }
        doc.undo.redo()
        await { doc.state.order.size == 2 }
        assertEquals(RED, doc.shownOn("wolf").pixels.first())
    }

    @Test
    fun theProjectKeepsItAndGlbShowsIt() = scene(cube = false) { doc ->
        doc.drop("wolf.png")
        val copy = emptyDocument(scope).also(documents::add)
        assertTrue(copy.loadProjectBytes(doc.projectBytes()))
        assertContentEquals(doc.shownOn("wolf").pixels, copy.shownOn("wolf").pixels)
        assertClose(doc.named("wolf").bounds.max, copy.named("wolf").bounds.max)

        val glb = doc.paint.exportPaintedGlb(doc.named("wolf").id)
        val back = emptyDocument(scope).also(documents::add)
        assertTrue(back.loadSceneFile("glb", "Back", glb.asSource()))
        val shown = assertNotNull(back.texturesByMesh.values.single().single().baseColor)
        // The first rows of a picture are its top, before and after.
        assertEquals(RED, shown.pixels[shown.width * (shown.height / 4) + shown.width / 2])
        assertEquals(GREEN, shown.pixels[shown.width * (shown.height * 3 / 4) + shown.width / 2])
    }

    @Test
    fun sculptingGoesOnWithTheModel() = scene(cube = true) { doc ->
        doc.setSceneToolMode(ModelToolMode.Sculpt)
        doc.drop("wolf.png")
        assertEquals(doc.named("Cube").id, doc.state.activeObjectId)
    }

    @Test
    fun whatCannotBeReadIsTold() = scene(cube = false) { doc ->
        val broken = File(folder, "broken.png").also { it.writeText("no picture") }
        doc.recorded { doc.dropped(listOf(FilePath.of(broken.path), file("wolf.png"))) }
        assertEquals("wolf", doc.state.objectsById.values.single().name)
        val said = assertNotNull(doc.announcement)
        assertEquals(Announcement.Kind.Notice, said.kind)
        assertTrue("broken.png" in said.text && "wolf" !in said.text)
    }

    @Test
    fun fromAboveItLiesOnTheGround() {
        val box = BoundingBox(Vec3(-1f, 0f, -1f), Vec3(1f, 2f, 1f))
        val sheet = imageSheets(listOf(1f), listOf(box), OrbitCamera().snapTo(ViewPreset.Top)).single()
        assertClose(Vec3(2.1f, 0f, 0f), sheet.center)
        assertClose(Vec3(0f, 0f, -1f), sheet.up)
        assertClose(Vec3(1f, 0f, 0f), sheet.right)
    }

    @Test
    fun aSmallerCopyAveragesItsPixels() {
        val small = Texture2D(4, 2, IntArray(8) { if (it % 2 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }).scaledDown(2, 1)
        assertEquals(2 to 1, small.width to small.height)
        assertTrue(small.pixels.all { it == 0xFF7F7F7F.toInt() })
        assertFalse(small.pixels.isEmpty())
    }
}
