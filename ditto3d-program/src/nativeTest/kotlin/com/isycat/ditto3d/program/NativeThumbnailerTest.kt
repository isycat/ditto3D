package com.isycat.ditto3d.program

import com.isycat.dittomat.DittoMatData
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Image
import toolkit.files.FilePath
import toolkit.files.programDirectory
import toolkit.files.systemFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The file manager's previews, which ditto3D renders without a window. */
class NativeThumbnailerTest {
    private val directory: FilePath = assertNotNull(programDirectory()).resolve("thumbnailer-test")

    @Test
    fun aMaterialShowsOnAShaderBall() {
        assertPreview("preset.dittomat", DittoMatData.defaultPresets().first().toJson())
    }

    @Test
    fun aMeshFillsThePreview() {
        assertPreview("triangle.obj", "v 0 0 0\nv 1 0 0\nv 0 1 0\nv 0 0 1\nf 1 2 3\nf 1 3 4\nf 1 4 2\nf 2 4 3\n")
    }

    @Test
    fun anythingElseIsNotAPreviewOrFails() {
        assertNull(NativeThumbnailer.handleIfRequested(arrayOf("scene.ditto3d")))
        assertEquals(1, NativeThumbnailer.handleIfRequested(arrayOf("--thumbnail", "missing.ditto3d")))
    }

    @Test
    fun scenesAndMaterialsHaveThumbnails() {
        assertEquals(listOf("ditto3d", "dittomat"), Ditto3dFiles.fileTypes.map { it.extension })
        assertTrue(Ditto3dFiles.fileTypes.all { it.thumbnail })
    }

    private fun assertPreview(name: String, content: String): Unit = runBlocking {
        val input = directory.resolve(name)
        val output = directory.resolve("$name.png")
        systemFiles.write(input, content.encodeToByteArray())
        try {
            assertEquals(0, NativeThumbnailer.handleIfRequested(arrayOf("--thumbnail", input.text, output.text, "192")))
            val image = Image.makeFromEncoded(systemFiles.read(output))
            assertEquals(192 to 192, image.width to image.height)
            image.close()
        } finally {
            systemFiles.delete(input)
            systemFiles.delete(output)
        }
    }
}
