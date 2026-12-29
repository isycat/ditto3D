package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val SIDE = 8
private const val RED = 0xFFFF0000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val ROUGH = 0xFF40C080.toInt()
private const val LEVEL_ROUGH = 0x8040C080.toInt()
private const val FOUR_TIMES_RED = 0xCCFF0000.toInt()
private const val BYTE = 0xFF
private const val JPEG_LOSS = 3

/** Models look the way their file describes their materials. */
class ImportedLooksTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val documents = ArrayList<Ditto3dDocument>()
    private val folder: File = createTempDirectory("looks").toFile()

    private fun picture(argb: Int, format: String = "png"): ByteArray {
        val kind = if (format == "png") BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
        val image = BufferedImage(SIDE, SIDE, kind)
        image.setRGB(0, 0, SIDE, SIDE, IntArray(SIDE * SIDE) { argb }, 0, SIDE)
        return ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()
    }

    private fun opened(extension: String, bytes: ByteArray, test: suspend (Ditto3dDocument, List<PbrTextureSet>) -> Unit) = runBlocking {
        try {
            val doc = document()
            assertTrue(doc.loadSceneFile(extension, "Model", bytes.asSource(), FilePath.of(File(folder, "wolf.$extension").path)))
            test(doc, doc.shown())
        } finally {
            documents.forEach { it.close() }
            scope.cancel()
            folder.deleteRecursively()
        }
    }

    private fun document() = emptyDocument(scope).also(documents::add)

    private fun Ditto3dDocument.shown() = texturesByMesh.getValue(state.order.single())

    private fun Texture2D?.colour(): Int = assertNotNull(this).pixels.distinct().single()

    private fun assertPlain(wanted: Int, texture: Texture2D?) {
        assertEquals(1, assertNotNull(texture).pixels.size)
        assertEquals(wanted.toUInt().toString(16), texture.colour().toUInt().toString(16))
    }

    @Test
    fun plainColoursOfAnFbxStayInTheProject() {
        val glowing = mapOf("DiffuseColor" to listOf(0.0, 0.0, 0.0), "EmissiveColor" to listOf(1.0, 1.0, 1.0))
        val half = mapOf("DiffuseColor" to listOf(1.0, 0.5, 0.0), "DiffuseFactor" to listOf(1.0))
        opened("fbx", twoMaterialBoxes(sameUvs = true, colours = listOf(half, glowing))) { doc, (first, second) ->
            assertPlain(0xFFFFBC00.toInt(), first.baseColor)
            assertNull(first.emissive)
            assertNull(first.aorm, "The file says nothing about it")
            assertPlain(0xFF000000.toInt(), second.baseColor)
            assertPlain(WHITE, second.emissive)
            val copy = document()
            assertTrue(copy.loadProjectBytes(doc.projectBytes()))
            assertPlain(0xFFFFBC00.toInt(), copy.shown().first().baseColor)
            assertPlain(WHITE, copy.shown().last().emissive)
        }
    }

    @Test
    fun picturesBesideAModelGoToTheSlotTheyBelongToAlone() {
        File(folder, "wolf_main_BaseColor.png").writeBytes(picture(RED))
        File(folder, "eye_blue.png").writeBytes(picture(WHITE))
        val dark = mapOf("DiffuseColor" to listOf(0.0, 0.0, 0.0))
        val names = listOf("MI_wolf", "MI_wolf_outline")
        opened("fbx", twoMaterialBoxes(sameUvs = true, names, listOf(dark, dark))) { _, (body, outline) ->
            assertEquals(RED, body.baseColor.colour())
            assertEquals(SIDE, body.baseColor?.width)
            assertPlain(0xFF000000.toInt(), outline.baseColor)
        }
    }

    @Test
    fun exportedTexturesBesideAModelAreItsSurfaceAndGlow() {
        val gray = { value: Int -> picture((BYTE shl 24) or value * 0x10101) }
        val pictures = mapOf(
            "base_color" to picture(RED),
            "base_metalness" to gray(0x20),
            "specular_roughness" to gray(0x40),
            "ambient_occlusion" to gray(0x60),
            "coat_roughness" to gray(0x70),
            "geometry_normal" to picture(ROUGH),
            "emission_color_x4.000" to picture(RED),
        )
        pictures.forEach { (name, bytes) -> File(folder, "wolf_$name.png").writeBytes(bytes) }
        opened("obj", "v 0 0 0\nv 1 0 0\nv 1 1 0\nvt 0 0\nvt 1 0\nvt 1 1\nusemtl wolf\nf 1/1 2/2 3/3".encodeToByteArray()) { doc, (wolf) ->
            assertEquals(RED, wolf.baseColor.colour())
            assertEquals(0x80604020.toInt(), wolf.aorm.colour())
            assertEquals(ROUGH, wolf.normal.colour())
            val copy = document()
            assertTrue(copy.loadProjectBytes(doc.projectBytes()))
            for (shown in listOf(wolf, copy.shown().first())) {
                assertTrue(shown.hasGlowStrength)
                assertEquals(FOUR_TIMES_RED, shown.emissive.colour())
                assertEquals(FOUR_TIMES_RED, assertNotNull(importedFillMaps(shown)).emissiveArgb.first())
            }
        }
    }

    @Test
    fun aGlowAboveOneInAGlbStaysAsBright() {
        val strong = """"extensions":{"KHR_materials_emissive_strength":{"emissiveStrength":4}}"""
        val pictured = """{"emissiveTexture":{"index":0},"emissiveFactor":[1,1,1],$strong}"""
        val plain = """{"emissiveFactor":[1,0,0],$strong}"""
        opened("glb", picturedGlb(pictured, plain, listOf(picture(RED)))) { _, slots ->
            for (slot in slots) {
                assertTrue(slot.hasGlowStrength)
                assertEquals(FOUR_TIMES_RED, slot.emissive.colour())
            }
        }
    }

    /** A GLB that ditto3D wrote: two material slots, the first on two UV tiles with channels of its own, the second glowing. */
    @Test
    fun aGlbOfItsOwnKeepsItsMaterials() {
        val file = checkNotNull(javaClass.getResourceAsStream("/two-materials.glb")).readBytes()
        opened("glb", file) { _, slots ->
            val (body, eyes, secondTile) = slots
            assertEquals(0xFFE67828.toInt(), assertNotNull(body.baseColor).pixels.first())
            assertEquals(0xFF286EDC.toInt(), assertNotNull(secondTile.baseColor).pixels.first())
            assertTrue(eyes.hasGlowStrength)
            assertTrue(0xCCFF8947.toInt() in assertNotNull(eyes.emissive).pixels)
            assertNull(body.emissive)
        }
    }

    @Test
    fun picturesInsideAGlbAreUsedWithTheirFactors() {
        File(folder, "wolf_main_BaseColor.png").writeBytes(picture(WHITE))
        val first = """{"pbrMetallicRoughness":{"baseColorTexture":{"index":0},"metallicRoughnessTexture":{"index":1}},
            "occlusionTexture":{"index":1},"emissiveTexture":{"index":2},"emissiveFactor":[1,1,1],"normalTexture":{"index":1}}"""
        val second = """{"pbrMetallicRoughness":{"baseColorTexture":{"index":0},"baseColorFactor":[0.5,1,1,1],
            "metallicRoughnessTexture":{"index":1},"roughnessFactor":0.5,"metallicFactor":0}}"""
        val pictures = listOf(picture(RED), picture(ROUGH), picture(RED, "jpg"))
        opened("glb", picturedGlb(first, second, pictures)) { _, (plain, changed) ->
            assertEquals(RED, plain.baseColor.colour())
            assertContentEquals(pictures[0], plain.baseColor?.file?.bytes, "The picture itself, not a copy")
            assertEquals(ROUGH, plain.normal.colour())
            assertEquals(LEVEL_ROUGH, plain.aorm.colour(), "Opacity is no height")
            assertSame(plain.normal?.file, plain.aorm?.file)
            val glow = plain.emissive.colour()
            assertTrue(abs((glow shr 16 and BYTE) - BYTE) <= JPEG_LOSS && (glow and BYTE) <= JPEG_LOSS, "A JPEG")
            assertEquals(0xFFBC0000.toInt(), changed.baseColor.colour(), "Half the light")
            assertEquals(0x80FF6000.toInt(), changed.aorm.colour(), "No occlusion, half as rough, no metal")
            assertNull(changed.emissive)
        }
    }

    @Test
    fun aMaterialWithoutPicturesOrColoursOfItsOwnKeepsTheOthersSharp() {
        val pictured = """{"pbrMetallicRoughness":{"metallicRoughnessTexture":{"index":0},"baseColorFactor":[1,0,0,1]}}"""
        opened("glb", picturedGlb(pictured, "{}", listOf(picture(ROUGH)))) { _, (first, second) ->
            assertPlain(RED, first.baseColor)
            assertEquals(SIDE, assertNotNull(importedFillMaps(first)).width)
            assertPlain(WHITE, second.baseColor)
            assertPlain(0x80FFFFFF.toInt(), second.aorm)
        }
    }
}
