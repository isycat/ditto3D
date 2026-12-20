package com.isycat.ditto3d.app

import com.isycat.dittomat.DittoMatData
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Ditto3dDocumentIconsAndThumbnailsTest {
    @Test
    fun ditto3dIconsWritesLightFoldedPageDocumentIcons() {
        val dir = Files.createTempDirectory("ditto3d-doc-icons")
        try {
            Ditto3dIcons.main(arrayOf(dir.toString()))
            val ico = dir.resolve("ditto3d-doc.ico")
            val icns = dir.resolve("ditto3d-doc.icns")
            val png = dir.resolve("ditto3d-doc.png")
            assertTrue(Files.isRegularFile(ico) && Files.size(ico) > 1000)
            assertTrue(Files.isRegularFile(icns) && Files.readAllBytes(icns).take(4).map { it.toInt().toChar() }.joinToString("") == "icns")
            assertTrue(Files.isRegularFile(png) && Files.size(png) > 1000)
            val img = ImageIO.read(png.toFile())
            assertEquals(512, img.width)
            assertEquals(0, img.getRGB(4, 4) ushr 24, "outside page stays transparent")
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun headlessCliParsesThumbnailAndRendersMaterialShaderBall() {
        val parsed = HeadlessCliOptions.parse(arrayOf("--thumbnail", "rock.dittomat", "out.png", "192"))
        val req = assertNotNull(parsed.thumbnail)
        assertEquals(192, req.size)

        val dir = Files.createTempDirectory("ditto3d-mat-thumb")
        try {
            val matFile = dir.resolve("preset.dittomat")
            Files.writeString(matFile, DittoMatData.defaultPresets().first().toJson())
            val outPng = dir.resolve("preset-thumb.png")
            HeadlessCli.runThumbnail(ThumbnailRequest(matFile, outPng, 192))
            assertTrue(Files.isRegularFile(outPng) && Files.size(outPng) > 1000)
            val img = ImageIO.read(outPng.toFile())
            assertEquals(192, img.width)
            assertEquals(192, img.height)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun ditto3dAppFilesEnablesThumbnailsForSceneAndMaterial() {
        assertEquals(listOf("ditto3d", "dittomat"), Ditto3dAppFiles.fileTypes.map { it.extension })
        assertTrue(Ditto3dAppFiles.fileTypes.all { it.thumbnail })
    }
}
