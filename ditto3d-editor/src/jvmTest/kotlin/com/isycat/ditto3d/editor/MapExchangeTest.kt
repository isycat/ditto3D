package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.GlbTextureFormat
import com.isycat.ditto3d.kernel.exportChannelPng
import com.isycat.ditto3d.kernel.exportPackedPresetPng
import com.isycat.ditto3d.kernel.glowStrength
import com.isycat.ditto3d.kernel.importMaterialX
import com.isycat.ditto3d.kernel.withoutGaps
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What other programs find in the exported maps. */
class MapExchangeTest {
    private fun withFill(block: (DittoSceneMaterialStack) -> Unit) = withFill { _, stack, _ -> block(stack) }

    private fun withFill(block: (DittoScene, DittoSceneMaterialStack, fill: Int) -> Unit) = DittoScene.open().use { scene ->
        scene.studio.createMaterialStack(32, 32).use { stack ->
            val fill = stack.addFillLayer(0.6f, 0.3f, 0.2f, metallic = 0.75f, roughness = 0.25f)
            stack.evaluateDirty()
            block(scene, stack, fill)
        }
    }

    private fun pixel(png: ByteArray): List<Int> {
        val image: BufferedImage = ImageIO.read(png.inputStream())
        return image.raster.getPixel(image.width / 2, image.height / 2, null as IntArray?).toList()
    }

    private fun assertPixel(expected: List<Int>, png: ByteArray, tolerance: Int = 1) {
        val actual = pixel(png)
        assertTrue(expected.zip(actual).all { (e, a) -> abs(e - a) <= tolerance }, "$expected is $actual")
    }

    private fun assertColor(expected: Long, actual: Int) {
        val same = (0..24 step 8).all { abs((expected shr it and 255) - (actual shr it and 255)) <= 4 }
        assertTrue(same, "${expected.toString(16)} is ${actual.toHexString()}")
    }

    @Test
    fun packedMapsFollowTheChannelOrderOfEachEngine() = withFill { stack ->
        // Unreal Engine: occlusion, roughness, metallic.
        assertPixel(listOf(255, 64, 191), stack.exportPackedPresetPng(PbrExportPreset.UnrealOrm.packCode))
        // Unity: metallic, occlusion, detail mask, smoothness.
        assertPixel(listOf(191, 255, 128, 191), stack.exportPackedPresetPng(PbrExportPreset.UnityMaskMap.packCode))
        // glTF: roughness in green, metalness in blue.
        assertPixel(listOf(255, 64, 191), stack.exportPackedPresetPng(PbrExportPreset.GltfMetallicRoughness.packCode))
    }

    @Test
    fun materialXReadsTheMapsBesideIt() = withFill { scene, stack, _ ->
        val cube = scene.primitives.createCube(2f)
        val files = generateSequence(0) { it + 1 }
            .map { materialXFile(scene.interchange.exportMaterialFile(cube, listOf(stack), "2_Tone-Crate", "maps", it)) }
            .takeWhile { it != null }
            .filterNotNull()
            .toList()
        assertEquals("2_Tone-Crate.mtlx", files.first().path)
        val xml = files.first().bytes.decodeToString()
        val textures = files.drop(1)
        for (name in listOf("base_color", "base_metalness", "specular_roughness", "geometry_normal", "ambient_occlusion", "height")) {
            val texture = textures.single { it.path.startsWith("maps/") && it.path.endsWith("_$name.png") }
            assertTrue("value=\"${texture.path}\"" in xml, xml)
        }
        assertFalse("emission_color" in xml, "The material does not glow")
        assertPixel(pixel(stack.exportChannelPng(0)), textures.first().bytes)

        val fill = readMaterialXFill(xml)
        assertEquals(listOf("base_color", "base_metalness", "specular_roughness", "geometry_normal"), fill.unreadTextures)
        val before = pixel(stack.exportChannelPng(0))
        assertTrue(stack.importMaterialX(fill.xml) > 0)
        stack.evaluateDirty()
        assertPixel(before, stack.exportChannelPng(0))
    }

    @Test
    fun aGlowAboveOneFitsItsMapWhoseNameTellsTheStrength() = withFill { scene, stack, _ ->
        val glowing = "<input name=\"emission_color\" type=\"color3\" value=\"1, 0.5, 0\" />" +
            "<input name=\"emission_luminance\" type=\"float\" value=\"4\" />"
        val cube = scene.primitives.createCube(2f)
        val document = checkNotNull(
            materialXFile(scene.interchange.exportMaterialFile(cube, listOf(stack), "Lamp", "", 0)),
        ).bytes.decodeToString()
        assertTrue(stack.importMaterialX(readMaterialXFill(document).xml.replace("</open_pbr_surface>", "$glowing</open_pbr_surface>")) > 0)
        stack.evaluateDirty()
        assertEquals(4f, stack.glowStrength(), 0.01f)
        assertPixel(listOf(255, 188, 0), stack.exportChannelPng(5))
        val names = PbrExportPreset.StandardPbr.paintMaps(1, 1, glowStrength = 4f).map { it.suffix }
        assertTrue("Emissive_x4.000.png" in names, "$names")

        // Alpha 204 is a strength of 4.
        val shown = PbrTextureSet(emissive = Texture2D(1, 2, intArrayOf(0xCCFFBC00.toInt(), 0xFFFFFFFF.toInt())), hasGlowStrength = true)
        val (name, map) = shown.webpMaps(NormalMapFormat.DirectX).single()
        assertEquals("Emissive_x4.000", name)
        assertEquals(listOf(0xFFFFBC00.toInt(), 0xFF898989.toInt()), map.pixels.toList())
    }

    @Test
    fun picturesForFilesShowTheNearestIslandInTheirGaps(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = documentWithCube(scope, resolution = 256)
        try {
            val set = PaintSet(checkNotNull(doc.state.activeObjectId))
            val numbered = IntArray(256 * 256) { it }
            val (filled, again) = doc.actor.runOnKernel { scene ->
                val stack = doc.paint.ensureStackSync(scene, set)
                val filled = stack.withoutGaps(numbered)
                filled to stack.withoutGaps(filled)
            }
            val islands = filled.indices.filter { filled[it] == it }.toSet()
            assertTrue(islands.size in 1 until numbered.size, "${islands.size} pixels are on islands")
            assertTrue(filled.all { it in islands })
            assertEquals(filled.toList(), again.toList())
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    @Test
    fun aPaintedMeshKeepsItsMaterialAsGlb(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = documentWithCube(scope, resolution = 256)
        try {
            val mesh = checkNotNull(doc.state.activeObjectId)
            val glb = doc.paint.exportPaintedGlb(mesh)
            val json = GlbContents(glb).json
            for (texture in listOf("baseColorTexture", "metallicRoughnessTexture", "normalTexture", "occlusionTexture")) {
                assertTrue(texture in json, json)
            }
            assertTrue(doc.actor.readSceneFile("glb", glb).meshes.single().id > 0)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    @Test
    fun picturesThatCameWithAModelLeaveAsTheyWere(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = emptyDocument(scope)
        try {
            val mesh = doc.primitives.cube(2f)
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(mesh, "Cube"))
            fun plain(argb: Long) = Texture2D(4, 4, IntArray(16) { argb.toInt() })
            val came = PbrTextureSet(baseColor = plain(0xFF80C040), emissive = plain(0xFF8040E0))
            doc.texturesByMesh = mapOf(mesh to listOf(came))
            val expected = mapOf(
                GlbTextureFormat.Webp to List(4) { "webp" },
                GlbTextureFormat.Png to List(4) { "png" },
                GlbTextureFormat.Jpeg to listOf("jpeg", "png", "png", "jpeg"),
            )
            for ((format, types) in expected) {
                val pictures = GlbContents(doc.paint.exportPaintedGlb(mesh, format)).pictures
                assertEquals(types, pictures.map { it.type }, "Base color, metallic-roughness, normal and emissive")
                assertColor(0xFF80C040, pictures.first().color)
                assertColor(0xFF8040E0, pictures.last().color)
            }
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    @Test
    fun tiledExportsHoldEveryChannelOfEveryTile() {
        val tiles = PbrExportPreset.StandardPbr.paintMaps(2, 1).map { it.suffix }
        val channels = listOf("BaseColor", "Metallic", "Roughness", "Height", "Normal", "AO", "Emissive")
        assertEquals(listOf("1001", "1002").flatMap { tile -> channels.map { "$it.$tile.png" } }, tiles)
    }
}
