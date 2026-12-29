package com.isycat.ditto3d.program

import com.isycat.ditto3d.editor.WindowlessScene
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.IRect
import org.jetbrains.skia.Image
import toolkit.files.FilePath
import toolkit.files.systemFiles
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PYRAMID = "v 0 0 0\nv 1 0 0\nv 0 1 0\nv 0 0 1\nf 1 3 2\nf 1 4 3\nf 1 2 4\nf 2 3 4\n"
private const val SQUARE = "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nvt 0 0\nvt 1 0\nvt 1 1\nvt 0 1\nf 1/1 2/2 3/3 4/4\n"
private const val TWO_OBJECTS = """#usda 1.0
( metersPerUnit = 1 upAxis = "Y" )
def Mesh "left" { point3f[] points = [(0, 0, 0), (1, 0, 0), (1, 0, 1)]
    int[] faceVertexCounts = [3]
    int[] faceVertexIndices = [0, 2, 1] }
def Mesh "right" { point3f[] points = [(3, 0, 0), (4, 0, 0), (4, 0, 1), (3, 0, 1)]
    int[] faceVertexCounts = [4]
    int[] faceVertexIndices = [0, 3, 2, 1] }
"""

/** What ditto3D does from a command line. */
class WindowlessCommandsTest {
    private val directory: FilePath = runBlocking { systemFiles.temporaryDirectory("ditto3d-commands") }
    private val said = ArrayList<String>()

    @AfterTest
    fun cleanUp() = runBlocking {
        for (entry in systemFiles.entries(directory)) systemFiles.delete(entry.path)
        systemFiles.delete(directory)
    }

    private fun file(name: String): String = directory.resolve(name).text
    private fun write(name: String, content: String) = runBlocking {
        systemFiles.write(directory.resolve(name), content.encodeToByteArray())
    }

    private fun read(name: String): ByteArray = runBlocking { systemFiles.read(directory.resolve(name)) }
    private fun exists(name: String): Boolean = runBlocking { systemFiles.kind(directory.resolve(name)) != null }
    private fun run(vararg args: String): Int? = WindowlessCommands.handleIfRequested(arrayOf(*args), said::add)

    private fun assertRuns(vararg args: String) {
        assertEquals(0, run(*args), said.joinToString())
        assertEquals(emptyList(), said.toList())
    }

    @Test
    fun aModelBecomesAProjectAndTheProjectEveryOtherFormat() {
        write("pyramid.obj", PYRAMID)
        assertRuns("--convert", file("pyramid.obj"), file("pyramid.ditto3d"))
        for (format in WindowlessScene.WRITES - "ditto3d") {
            assertRuns("--convert", file("pyramid.ditto3d"), file("out.$format"))
            assertRuns("--convert", file("out.$format"), file("back-$format.stl"))
        }
        // An STL has 50 bytes for each triangle after a head of 84.
        for (format in WindowlessScene.WRITES - "ditto3d") assertEquals(84 + 4 * 50, read("back-$format.stl").size, format)
    }

    @Test
    fun oneOfSeveralObjectsIsWrittenByItsName() {
        write("two.usda", TWO_OBJECTS)
        assertRuns("--convert", file("two.usda"), file("two.ditto3d"))
        assertRuns("--convert", file("two.ditto3d"), file("right.stl"), "--object", "right")
        assertEquals(84 + 2 * 50, read("right.stl").size)

        assertEquals(1, run("--convert", file("two.ditto3d"), file("which.stl")))
        assertContains(said.removeLast(), "left, right")
        assertEquals(1, run("--convert", file("two.ditto3d"), file("which.stl"), "--object", "middle"))
        assertContains(said.removeLast(), "middle")
        assertTrue(!exists("which.stl"))
    }

    @Test
    fun theTexturesOfAGlbAreWebpUnlessAskedOtherwise() {
        write("square.obj", SQUARE)
        val colors = Bitmap().apply { allocN32Pixels(64, 64) }
        for (y in 0 until 64) for (x in 0 until 64) colors.erase(Color.makeRGB(x * 4, y * 4, 128), IRect.makeXYWH(x, y, 1, 1))
        val picture = checkNotNull(Image.makeFromBitmap(colors).encodeToData(EncodedImageFormat.PNG)).bytes
        runBlocking { systemFiles.write(directory.resolve("square_BaseColor.png"), picture) }
        assertRuns("--convert", file("square.obj"), file("webp.glb"))
        for (format in listOf("png", "jpg")) assertRuns("--convert", file("square.obj"), file("$format.glb"), "--textures", format)
        val types = mapOf("webp" to setOf("webp"), "png" to setOf("png"), "jpg" to setOf("jpeg", "png"))
        for ((name, expected) in types) assertEquals(expected, pictureTypes("$name.glb"), name)

        // What it reads from a WebP is what it reads from a PNG.
        for (name in listOf("webp", "png")) assertRuns("--convert", file("$name.glb"), file("again-$name.glb"), "--textures", "png")
        assertContentEquals(read("again-png.glb"), read("again-webp.glb"))
        assertRuns("--convert", file("jpg.glb"), file("again-jpg.glb"))
    }

    private fun pictureTypes(name: String): Set<String> =
        Regex("image/([a-z]+)").findAll(read(name).decodeToString()).map { it.groupValues[1] }.toSet()

    @Test
    fun aPictureShowsTheModelFromTheChosenSide() {
        write("pyramid.obj", PYRAMID)
        assertRuns("--convert", file("pyramid.obj"), file("pyramid.ditto3d"))
        assertRuns("--render", file("pyramid.ditto3d"), file("front.png"), "160x96", "--view", "front")
        assertRuns("--render", file("pyramid.ditto3d"), file("back.png"), "160x96", "--view", "back")
        assertRuns("--render", file("pyramid.ditto3d"), file("tall.png"), "64x192")
        // The right angle is at the bottom left in front, and at the bottom right from behind.
        val (front, back) = listOf("front.png", "back.png").map(::shownModel)
        for (shown in listOf(front, back)) assertEquals(160 to 96, shown.width to shown.height)
        assertEquals(true to false, front.isLitAt(65, 40) to front.isLitAt(95, 40))
        assertEquals(false to true, back.isLitAt(65, 40) to back.isLitAt(95, 40))
        assertTrue(shownModel("tall.png").lit > 64 * 192 / 50)
    }

    private class ShownModel(val width: Int, val height: Int, private val colors: IntArray) {
        private val ground = colors[0]
        val lit = colors.count { it != ground }
        fun isLitAt(x: Int, y: Int) = colors[y * width + x] != ground
    }

    /** What a picture shows, once it is sure that all of the model is inside. */
    private fun shownModel(name: String): ShownModel {
        val image = Image.makeFromEncoded(read(name))
        val bitmap = Bitmap.makeFromImage(image)
        val (width, height) = bitmap.width to bitmap.height
        val shown = ShownModel(width, height, IntArray(width * height) { bitmap.getColor(it % width, it / width) })
        bitmap.close()
        image.close()
        for (x in 0 until shown.width) assertTrue(!shown.isLitAt(x, 0) && !shown.isLitAt(x, shown.height - 1), name)
        for (y in 0 until shown.height) assertTrue(!shown.isLitAt(0, y) && !shown.isLitAt(shown.width - 1, y), name)
        return shown
    }

    @Test
    fun aWrongCommandSaysHowItIsUsed() {
        val wrong = listOf(
            listOf("--convert", "a.obj"),
            listOf("--convert", "a.obj", "b.glb", "c.glb"),
            listOf("--convert", "a.obj", "b.glb", "--object"),
            listOf("--convert", "a.obj", "b.glb", "--unknown"),
            listOf("--convert", "a.obj", "b.ditto3d", "--object", "a"),
            listOf("--convert", "a.obj", "b.glb", "--textures", "tga"),
            listOf("--convert", "a.obj", "b.fbx", "--textures", "png"),
            listOf("--render", "a.obj", "b.jpg"),
            listOf("--render", "a.obj", "b.png", "0"),
            listOf("--render", "a.obj", "b.png", "100x100x100"),
            listOf("--render", "a.obj", "b.png", "--view", "inside"),
        )
        for (args in wrong) {
            assertEquals(2, run(*args.toTypedArray()), "$args")
            assertContains(said.removeLast(), args.first())
        }
        assertNull(run("scene.ditto3d"))
        assertNull(run())
    }

    @Test
    fun whatCannotBeOpenedOrWrittenIsNamed() {
        write("notes.txt", "Hello")
        write("broken.ditto3d", "Hello")
        write("old.glb", "Kept")
        val failures = mapOf(
            listOf("--convert", file("missing.obj"), file("a.glb")) to "missing.obj",
            listOf("--convert", file("notes.txt"), file("a.glb")) to "notes.txt",
            listOf("--convert", file("missing.obj"), file("a.txt")) to "a.txt",
            listOf("--convert", file("broken.ditto3d"), file("old.glb")) to "",
        )
        for ((args, name) in failures) {
            assertEquals(1, run(*args.toTypedArray()), "$args")
            assertContains(said.removeLast(), name)
        }
        assertContentEquals("Kept".encodeToByteArray(), read("old.glb"))
    }
}
