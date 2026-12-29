package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.painting.ChannelBlend
import com.isycat.ditto3d.core.painting.ColorMixing
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedMask
import com.isycat.ditto3d.core.painting.ImportedPainting
import com.isycat.ditto3d.core.painting.ImportedTextureSet
import com.isycat.ditto3d.core.painting.InvalidPainting
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingModel
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal const val PAINTING_SIZE = 256

/** Paintings made up here take the place of files. */
class PaintingImportTest {
    @Test
    fun aPictureShowsUprightAndUnchanged() {
        fun value(x: Int, y: Int, component: Int) = (x * 3 + y * (component + 1)) % 256
        imported(paint(picture(3, value = ::value), Standard.BaseColor)) { shown, _ ->
            for ((x, y) in listOf(0 to 0, 255 to 0, 17 to 200, 128 to 255)) {
                for (component in 0..2) assertEquals(value(x, y, component), shown.color(x, y, component), "$x $y $component")
            }
        }
    }

    @Test
    fun layersMixAsTheirPaintSays() {
        val half = picture(1) { x, _, _ -> if (x < PAINTING_SIZE / 2) 255 else 0 }
        val top = paint(picture(1) { _, _, _ -> 0 }, Standard.Roughness, coverage = half)
        imported(fill(roughness = 1f), top) { shown, _ ->
            assertEquals(listOf(0, 255), listOf(shown.roughness(3, 9), shown.roughness(250, 9)))
        }
    }

    @Test
    fun masksHideAndInvert() {
        val upper = picture(1) { _, y, _ -> if (y < PAINTING_SIZE / 2) 255 else 0 }
        val top = fill(roughness = 0f, mask = ImportedMask(MaskContent.Pixels(upper)))
        val inverted = fill(roughness = 0f, mask = ImportedMask(MaskContent.Pixels(upper), invert = true))
        val hidden = fill(roughness = 0f, mask = ImportedMask(MaskContent.Plain(white = false)))
        imported(fill(roughness = 1f), top) { shown, _ ->
            assertEquals(listOf(0, 255), listOf(shown.roughness(9, 3), shown.roughness(9, 250)))
        }
        imported(fill(roughness = 1f), inverted) { shown, _ ->
            assertEquals(listOf(255, 0), listOf(shown.roughness(9, 3), shown.roughness(9, 250)))
        }
        imported(fill(roughness = 1f), hidden) { shown, _ -> assertEquals(255, shown.roughness(9, 3)) }
    }

    @Test
    fun groupsKeepTheirOrderAndNames() {
        val inner = group("Inner", fill("Low", roughness = 1f), fill("High", roughness = 0.2f))
        val outer = group("Outer", inner, fill("Top", roughness = 0.4f))
        imported(fill("Below", roughness = 0.5f), outer, fill("Off", roughness = 0f, visible = false)) { shown, doc ->
            assertEquals(102, shown.roughness(1, 1))
            val layers = doc.paint.readLayers(doc.activePaintSet!!)
            assertEquals(setOf("Below", "Outer", "Inner", "Low", "High", "Top", "Off"), layers.map { it.name }.toSet())
            val byName = layers.associateBy { it.name }
            assertEquals(byName.getValue("Outer").id, byName.getValue("Inner").parentGroupId)
            assertEquals(byName.getValue("Inner").id, byName.getValue("High").parentGroupId)
            assertEquals(byName.getValue("Outer").id, byName.getValue("Top").parentGroupId)
            assertFalse(byName.getValue("Off").visible)
        }
    }

    @Test
    fun aChannelHasItsOwnBlendAndOpacity() {
        val channels = mapOf<PaintingChannel, ChannelBlend>(
            Standard.Roughness to ChannelBlend(PaintBlendMode.Multiply, 1f),
            Standard.Metallic to ChannelBlend(),
        )
        val content = LayerContent.Fill(FillLayerConfig(roughness = 0.5f, metallic = 1f))
        val top = ImportedLayer("Top", content, channels = channels, opacity = 0.5f)
        imported(fill(roughness = 0.5f), top) { shown, _ ->
            assertNear(64, shown.roughness(1, 1))
            assertNear(128, shown.metallic(1, 1))
        }
    }

    @Test
    fun aGlowCoversTheGlowBelowIt() {
        fun glow(value: Int) = paint(picture(3) { _, _, _ -> value }, Standard.Emissive)
        imported(glow(200), glow(100), group("Group", glow(50))) { textures, _ ->
            val shown = checkNotNull(textures.emissive).pixels
            val expected = shown.first()
            assertTrue(shown.all { it == expected })
            // The map holds linear light in sRGB, so 50 of 255 shows as 122.
            assertNear(122, expected ushr 8 and 0xFF)
        }
    }

    @Test
    fun normalsPaintedElsewhereThanTheHeightGetALayer() {
        val left = picture(1) { x, _, _ -> if (x < PAINTING_SIZE / 2) 255 else 0 }
        val right = picture(1) { x, _, _ -> if (x < PAINTING_SIZE / 2) 0 else 255 }
        val content = LayerContent.Pixels(
            mapOf(Standard.Height to picture(1) { _, _, _ -> 200 }, Standard.Normal to picture(3) { _, _, c -> if (c == 0) 200 else 180 }),
            channelCoverage = mapOf(Standard.Height to left, Standard.Normal to right),
        )
        val layer = ImportedLayer("Both", content, channels = mapOf(Standard.Height to ChannelBlend(), Standard.Normal to ChannelBlend()))
        imported(layer) { _, doc ->
            val layers = doc.paint.readLayers(doc.activePaintSet!!)
            assertEquals(listOf(1 shl 3, 1 shl 4), layers.map { it.channelMask }.sorted())
        }
    }

    @Test
    fun aTiledPictureStaysAFill() {
        // Tiling grows from the middle, so that the picture starts a quarter in.
        val stripes = picture(1, width = 64) { x, _, _ -> if (x < 32) 255 else 0 }
        val content = LayerContent.Fill(FillLayerConfig(tiling = 2f), mapOf(Standard.Roughness to stripes))
        imported(ImportedLayer("Stripes", content, channels = mapOf(Standard.Roughness to ChannelBlend()))) { shown, doc ->
            assertEquals(listOf(0, 255, 0, 255), listOf(20, 100, 150, 230).map { shown.roughness(it, 40) })
            val set = doc.activePaintSet!!
            assertEquals(2f, doc.paint.fillConfigs[set to doc.paint.readLayers(set).single().id]?.tiling)
        }
    }

    @Test
    fun customChannelsBelongToTheProject() {
        val wetness = PaintingChannel.Custom("Wetness")
        val layers = arrayOf(paint(picture(1) { _, _, _ -> 255 }, wetness), fill(roughness = 0.3f))
        imported(*layers) { _, doc ->
            assertEquals(listOf("Wetness"), doc.state.projectSettings.customChannels().map { it.name })
            val pixels = doc.paint.customChannelPreview(doc.activePaintSet!!, "Wetness")!!.pixels
            assertEquals(0xFF, pixels[77] and 0xFF)
        }
    }

    @Test
    fun layersThatLookDifferentShowBelowTheHiddenFinishedTextures() = withDocument { doc ->
        val merged = mapOf<PaintingChannel, PaintingPixels>(Standard.Roughness to picture(1) { _, _, _ -> 77 })
        val layers = listOf(fill("One", roughness = 0f), fill("Two", roughness = 1f))
        val set = ImportedTextureSet("Skin", PAINTING_SIZE, PAINTING_SIZE, merged, layers)
        val report = doc.addPainting("Made up", ImportedPainting(PLANE, listOf(set), colorMixing = ColorMixing.Srgb))
        assertTrue(report.looksDifferent)
        val mesh = doc.state.objectsById.values.first { it.isMesh }.id
        assertEquals(255, doc.texturesByMesh.getValue(mesh).single().roughness(5, 5))
        val place = PaintSet(mesh)
        assertEquals(setOf("One", "Two"), doc.paint.readLayers(place).filter { it.visible }.map { it.name }.toSet())
        doc.awaitIdle()
        val finished = doc.paint.readLayers(place).single { !it.visible }
        doc.paint.applyEdit(place, LayerEdit.Props(finished.copy(visible = true)))
        assertEquals(77, doc.paint.readStack(place).second.roughness(5, 5))

        val exact = doc.addPainting("Made up", ImportedPainting(PLANE, listOf(set)))
        assertFalse(exact.looksDifferent)
    }

    @Test
    fun finishedTexturesShowWhereTheLayersHoldTooLittle() = withDocument { doc ->
        val merged = mapOf<PaintingChannel, PaintingPixels>(Standard.Roughness to picture(1) { _, _, _ -> 77 })
        val layers = listOf(fill("Eyes", roughness = 1f))
        val set = ImportedTextureSet("Skin", PAINTING_SIZE, PAINTING_SIZE, merged, layers, layersShowLess = true)
        val report = doc.addPainting("Made up", ImportedPainting(PLANE, listOf(set)))
        assertEquals(setOf("Skin"), report.showingFinished)
        assertFalse(report.looksDifferent)
        val mesh = doc.state.objectsById.values.first { it.isMesh }.id
        assertEquals(77, doc.texturesByMesh.getValue(mesh).single().roughness(5, 5))
        assertEquals(2, doc.paint.readLayers(PaintSet(mesh)).count { it.visible })
    }

    @Test
    fun unpaintedPlacesHaveTheValuesOfTheOriginal() = withDocument { doc ->
        val left = picture(1) { x, _, _ -> if (x < PAINTING_SIZE / 2) 255 else 0 }
        val layers = listOf(fill("Half", roughness = 1f, mask = ImportedMask(MaskContent.Pixels(left))))
        val set = ImportedTextureSet(
            "Skin",
            PAINTING_SIZE,
            PAINTING_SIZE,
            layers = layers,
            unpainted = mapOf(Standard.Roughness to 0.2f, PaintingChannel.Custom("Wetness") to 1f),
        )
        doc.addPainting("Made up", ImportedPainting(PLANE, listOf(set)))
        val shown = doc.texturesByMesh.getValue(doc.state.objectsById.values.first { it.isMesh }.id).single()
        assertNear(255, shown.roughness(5, 5))
        assertNear(51, shown.roughness(PAINTING_SIZE - 5, 5))
        assertEquals(0xFF, doc.paint.customChannelPreview(doc.activePaintSet!!, "Wetness")!!.pixels[77] and 0xFF)
    }

    @Test
    fun everyMaterialAndLookGetsItsLayers() = withDocument { doc ->
        fun set(material: String, value: Int, look: String? = null) = ImportedTextureSet(
            material,
            PAINTING_SIZE,
            PAINTING_SIZE,
            mapOf(
                Standard.Roughness to picture(1) { _, _, _ ->
                    value
                },
            ),
            look = look,
        )
        val sets =
            listOf(
                set("Skin", 10),
                set("Horn", 20),
                set("Skin", 30, look = "Red"),
                ImportedTextureSet("Nowhere", PAINTING_SIZE, PAINTING_SIZE, layers = listOf(fill(roughness = 1f))),
            )
        val report = doc.addPainting("Made up", ImportedPainting(TWO_MATERIALS, sets))
        assertEquals(setOf("Nowhere"), report.withoutPlace)
        val info = doc.state.objectsById.values.first { it.isMesh }
        assertEquals(listOf(10, 20), doc.texturesByMesh.getValue(info.id).map { it.roughness(5, 5) })
        assertEquals("Red", info.looks.last().name)
        doc.chooseLook(info.looks.last().id)
        doc.awaitIdle()
        assertEquals(30, doc.texturesByMesh.getValue(info.id).first().roughness(5, 5))
    }

    @Test
    fun aModelWithOneMaterialShowsTheOtherSetsAsLooks() = withDocument { doc ->
        fun set(material: String, vararg layers: ImportedLayer) = ImportedTextureSet(
            material,
            PAINTING_SIZE,
            PAINTING_SIZE,
            mapOf(Standard.Metallic to picture(1) { _, _, _ -> 0 }),
            layers.toList(),
            heightReach = 0.01f,
        )
        val sets = listOf(set("Winter", fill(roughness = 0f)), set("Skin", fill(roughness = 1f)), set("Unused"))
        val report = doc.addPainting("Made up", ImportedPainting(ONE_MATERIAL, sets))
        assertEquals(emptySet(), report.withoutPlace)
        val info = doc.state.objectsById.values.first { it.isMesh }
        assertEquals(255, doc.texturesByMesh.getValue(info.id).single().roughness(5, 5))
        assertEquals(listOf("Winter"), info.looks.drop(1).map { it.name })
        doc.chooseLook(info.looks.last().id)
        doc.awaitIdle()
        assertEquals(0, doc.texturesByMesh.getValue(info.id).single().roughness(5, 5))
        for (look in 0..1) assertEquals(0.08f, doc.paint.heightStrength(PaintSet(info.id, look = look)), 1e-4f)
    }

    @Test
    fun anUnpaintedMaterialKeepsTheGlowOfTheModel() = withDocument { doc ->
        val glow = mapOf("EmissiveColor" to listOf(1.0, 1.0, 1.0))
        val boxes = twoMaterialBoxes(sameUvs = true, names = listOf("Skin", "Horn"), colours = listOf(emptyMap(), glow))
        fun set(roughness: Float, look: String? = null) =
            ImportedTextureSet("Skin", PAINTING_SIZE, PAINTING_SIZE, layers = listOf(fill(roughness = roughness)), look = look)
        doc.addPainting("Made up", ImportedPainting(PaintingModel("fbx", boxes), listOf(set(0.2f), set(0.4f, look = "Red"))))
        val info = doc.state.objectsById.values.first { it.isMesh }
        fun assertShown(roughness: Int, shown: List<PbrTextureSet> = doc.texturesByMesh.getValue(info.id)) {
            val (skin, horn) = shown
            assertEquals(roughness, skin.roughness(5, 5))
            assertEquals(0xFFFFFF, checkNotNull(horn.emissive).pixels.first() and 0xFFFFFF)
        }
        assertShown(roughness = 51)
        val copy = emptyDocument(this)
        try {
            assertTrue(copy.loadProjectBytes(doc.projectBytes()))
            val opened = copy.state.objectsById.values.first { it.isMesh }
            // What the look shows at once. The panel would draw missing textures later, but only when it finds them missing in time.
            copy.state = copy.state.withUpdatedObject(opened.id) { it.copy(look = info.looks.last().id) }
            assertShown(roughness = 102, copy.paint.restedTextures(copy.shownPaintSets(opened.id)))
        } finally {
            copy.close()
        }
        for ((look, roughness) in info.looks.map { it.id }.zip(listOf(51, 102)).reversed()) {
            doc.chooseLook(look)
            doc.awaitIdle()
            assertShown(roughness)
        }
    }

    @Test
    fun theHeightOfAPaintingLeavesTheShapeAlone() = withDocument { doc ->
        val set = ImportedTextureSet("Skin", PAINTING_SIZE, PAINTING_SIZE, layers = listOf(fill(roughness = 1f)))
        doc.addPainting("Made up", ImportedPainting(PLANE, listOf(set)))
        doc.awaitIdle()
        val copy = emptyDocument(this)
        try {
            assertTrue(copy.loadProjectBytes(doc.projectBytes()))
            assertEquals(0f, copy.state.projectSettings.shownHeightDepth)
            copy.setHeightMovesSurface(true)
            assertEquals(0.04f, copy.state.projectSettings.shownHeightDepth)
        } finally {
            copy.close()
        }
    }

    @Test
    fun aProjectWithoutItsModelIsRefused() = withDocument { doc ->
        val set = ImportedTextureSet("Skin", PAINTING_SIZE, PAINTING_SIZE, layers = listOf(fill(roughness = 1f)))
        assertFailsWith<InvalidPainting> { doc.addPainting("Made up", ImportedPainting(null, listOf(set))) }
        assertTrue(doc.state.objectsById.isEmpty())
    }
}

internal fun withDocument(test: suspend CoroutineScope.(Ditto3dDocument) -> Unit) = runBlocking {
    val doc = emptyDocument(this)
    try {
        test(doc)
        doc.awaitIdle()
    } finally {
        doc.close()
    }
}

/** Imports a painting with these layers from the bottom up, whose separate layers are what shows. */
private fun imported(vararg layers: ImportedLayer, check: suspend (PbrTextureSet, Ditto3dDocument) -> Unit) = withDocument { doc ->
    val set = ImportedTextureSet("Skin", PAINTING_SIZE, PAINTING_SIZE, layers = layers.toList())
    val report = doc.addPainting("Made up", ImportedPainting(PLANE, listOf(set)))
    assertEquals(emptyList(), report.notes)
    val mesh = doc.state.objectsById.values.first { it.isMesh }.id
    check(doc.texturesByMesh.getValue(mesh).single(), doc)
}

private fun picture(components: Int, width: Int = PAINTING_SIZE, height: Int = PAINTING_SIZE, value: (Int, Int, Int) -> Int) =
    PaintingPixels(
        width,
        height,
        components,
        PictureDepth.Bits8,
        ByteArray(width * height * components) { value(it / components % width, it / components / width, it % components).toByte() },
    )

private fun paint(picture: PaintingPixels, channel: PaintingChannel, coverage: PaintingPixels? = null) =
    ImportedLayer("Paint", LayerContent.Pixels(mapOf(channel to picture), coverage), channels = mapOf(channel to ChannelBlend()))

internal fun fill(name: String = "Fill", roughness: Float, visible: Boolean = true, mask: ImportedMask? = null) = ImportedLayer(
    name,
    LayerContent.Fill(FillLayerConfig(roughness = roughness)),
    visible = visible,
    channels = mapOf(Standard.Roughness to ChannelBlend()),
    mask = mask,
)

private fun group(name: String, vararg layers: ImportedLayer) = ImportedLayer(name, LayerContent.Group(layers.toList()))

private fun PbrTextureSet.color(x: Int, y: Int, component: Int) = checkNotNull(baseColor).let {
    it.pixels[y * it.width + x] ushr (16 - component * 8) and 0xFF
}
internal fun PbrTextureSet.roughness(x: Int, y: Int) = aorm!!.let { it.pixels[y * it.width + x] ushr 8 and 0xFF }
private fun PbrTextureSet.metallic(x: Int, y: Int) = aorm!!.let { it.pixels[y * it.width + x] and 0xFF }

private fun assertNear(expected: Int, actual: Int) = assertTrue(abs(expected - actual) <= 1, "$actual instead of $expected")

internal val PLANE = PaintingModel("obj", plane("f 1/1 2/2 3/3 4/4").encodeToByteArray())
private val ONE_MATERIAL = PaintingModel("obj", plane("usemtl Skin\nf 1/1 2/2 3/3 4/4").encodeToByteArray())
private val TWO_MATERIALS = PaintingModel("obj", plane("usemtl Skin\nf 1/1 2/2 3/3\nusemtl Horn\nf 1/1 3/3 4/4").encodeToByteArray())

private fun plane(faces: String) = """
    v 0 0 0
    v 1 0 0
    v 1 1 0
    v 0 1 0
    vt 0 0
    vt 1 0
    vt 1 1
    vt 0 1
""".trimIndent() + "\n$faces\n"
