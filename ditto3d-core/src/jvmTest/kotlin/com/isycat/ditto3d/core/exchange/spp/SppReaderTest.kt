package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedPainting
import com.isycat.ditto3d.core.painting.InvalidPainting
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingIssue
import com.isycat.ditto3d.core.painting.PaintingPixels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SppReaderTest : SppProjectTest() {
    @Test
    fun layersKeepTheirOrderNamesAndValues() = test {
        val first =
            layer(
                "Base",
                fill(uniform(base, 0.00873f, 0.00628f, 0.00499f), uniform(roughness, 0.5f, 0.5f, 0.5f), uniform(custom, 1f, 1f, 1f)),
            )
        val group = thing(
            "DataLayerGroup",
            "label" to text("Details"),
            "enabled" to flag(false),
            "subStack" to
                one(
                    stack(
                        listOf(layer("Inside", fill(uniform(height, 0.25f, 0.25f, 0.25f)), blending = listOf(blending(height, 4, 0.4f)))),
                    ),
                ),
            "perChannelBlending" to structures(listOf(blending(-1, 25, 1f))),
        )
        val painting = read(project(document(set("Body", id, listOf(first, group)))))
        val set = painting.sets.single()
        assertEquals(listOf("Base", "Details"), set.layers.map { it.name })
        val fill = assertIs<LayerContent.Fill>(set.layers[0].content)
        val color = listOf(fill.config.baseR, fill.config.baseG, fill.config.baseB)
        assertEquals(listOf(0.00873f, 0.00628f, 0.00499f), color)
        // In the finished texture of the other program they are these parts of 255.
        listOf(23, 18, 15).zip(color) { byte, value -> assertEquals(byte / 255f, linearToSrgb(value), 1 / 255f) }
        assertEquals(0.5f, fill.config.roughness)
        val wetness = PaintingChannel.Custom("Wetness")
        assertTrue(set.unpainted.isEmpty())
        // Without that fill, or where a mask leaves some of it out, the surface below shows.
        val alone = read(project(document(set("Body", id, listOf(group))))).sets.single()
        assertEquals(mapOf(Standard.Roughness to 0.298f, wetness to 1f), alone.unpainted)
        assertEquals(0.01f, alone.heightReach)
        assertEquals(setOf(Standard.BaseColor, Standard.Roughness, wetness), set.layers[0].channels.keys)
        assertEquals(1f, fill.maps.getValue(wetness).load().value(0, 0))
        val inside = assertIs<LayerContent.Group>(set.layers[1].content)
        assertTrue(inside.passThrough)
        assertEquals(false, set.layers[1].visible)
        val blend = inside.layers.single().channels.getValue(Standard.Height)
        assertEquals(PaintBlendMode.Multiply to 0.4f, blend.blend to blend.opacity)
        assertEquals(0.25f, assertIs<LayerContent.Fill>(inside.layers.single().content).config.height)
        assertTrue(painting.notes.isEmpty())
    }

    @Test
    fun theModelGetsItsPlaceAndSlotsBack() = test {
        val scene = scene("One" to 5, "Two" to 6, center = floatArrayOf(10f, 0f, 0f), radius = 2f)
        val painting = read(project(document(set("Skin", 6, listOf(layer("a"))), set("One", 0, listOf(layer("b")))), scene = scene))
        val lines = assertNotNull(painting.model).bytes.decodeToString().lines()
        assertEquals(listOf("usemtl One", "usemtl Skin"), lines.filter { it.startsWith("usemtl") })
        assertEquals(listOf(8f, -2f, 0f), lines.first { it.startsWith("v ") }.split(' ').drop(1).map { it.toFloat() })
        assertEquals("f 5/5/5 6/6/6 7/7/7", lines.filter { it.startsWith("f ") }[2])
    }

    @Test
    fun finishedChannelsStandUpright() = test {
        val pixels = size * size
        // The first row in the file is the lowest one.
        val color = ByteArray(pixels * 4) {
            if (it % 4 == 3) {
                -1
            } else if (it < size * 4) {
                100
            } else {
                50
            }
        }
        val heights = ByteWriter().also { out -> repeat(pixels) { out.u16(0xB800).u16(0x3C00) } }.toBytes()
        val rough = ByteArray(pixels * 2)
        val folder = "texture-cache/${id.toULong()}/77"
        val list = ByteWriter(bigEndian = true)
        listOf(base, height, roughness).forEach { list.raw(ByteArray(12)).i64(it) }
        val files = mapOf(
            "$folder/list" to list.toBytes(),
            "$folder/$base" to channelFile(35907, color),
            "$folder/$height" to channelFile(33327, heights),
            "$folder/$roughness" to channelFile(33323, rough),
            // Not in the list, so it is left from earlier.
            "$folder/$custom" to channelFile(33323, rough),
            "texture-cache/header" to ByteArray(4),
        )
        val merged = read(project(document(set("Body", id, emptyList())), files)).sets.single().merged
        assertEquals(setOf<PaintingChannel>(Standard.BaseColor, Standard.Height, Standard.Roughness), merged.keys)
        val colors = merged.getValue(Standard.BaseColor).load()
        assertEquals(50 / 255f, colors.value(0, 0))
        assertEquals(100 / 255f, colors.value(0, size - 1))
        assertEquals(0.25f, merged.getValue(Standard.Height).load().value(3, 3), 1e-4f)
        // Nothing painted there.
        assertEquals(0.298f, merged.getValue(Standard.Roughness).load().value(3, 3), 0.01f)
    }

    @Test
    fun aSetWithoutAMaterialIsPaintedOnTheOnlyOne() = test {
        val line = strokes("DataActionPaint", uniform(-1, 1f), 1f, 1f, stroke(0.25f to 0.5f, 0.75f to 0.5f))
        val masked = layer("Moss", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(painting(line), fixing))
        val sets = read(project(document(set("Body", id, listOf(masked)), set("Dark", 7, listOf(masked))))).sets
        assertEquals(listOf("Body", "Dark"), sets.map { it.material })
        val (body, dark) = sets.map { set ->
            assertIs<MaskContent.Pixels>(assertNotNull(set.layers.single().mask).content).picture.load()
        }
        assertTrue(body.at(0.5f, 0.5f) > 0.9f)
        assertEquals(body.at(0.5f, 0.5f), dark.at(0.5f, 0.5f))
    }

    @Test
    fun strokesLandWhereTheyWerePainted() = test {
        val across = strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.2f, 1f, stroke(0.25f to 0.75f, 0.75f to 0.75f))
        val mask = maskOf(painting(across))
        assertEquals(1f, mask.at(0.3f, 0.75f))
        assertEquals(1f, mask.at(0.5f, 0.78f))
        assertEquals(0f, mask.at(0.5f, 0.84f))
        assertEquals(0f, mask.at(0.1f, 0.75f))
        assertEquals(0f, mask.at(0.5f, 0.25f))
    }

    @Test
    fun mirroredStrokesArePaintedTwice() = test {
        val dot = stroke(0.25f to 0.5f, mirrored = true)
        val mask = maskOf(painting(strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.2f, 1f, dot)))
        assertEquals(listOf(1f, 0f, 1f), listOf(mask.at(0.25f, 0.5f), mask.at(0.5f, 0.5f), mask.at(0.75f, 0.5f)))
    }

    @Test
    fun opacityCountsOnceForEachStroke() = test {
        val line = stroke(0.25f to 0.5f, 0.75f to 0.5f)
        val once = maskOf(painting(strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.2f, 0.5f, line)))
        assertEquals(0.5f, once.at(0.5f, 0.5f), 1e-3f)
        val twice = maskOf(painting(strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.2f, 0.5f, line, line)))
        assertEquals(0.75f, twice.at(0.5f, 0.5f), 1e-3f)
    }

    @Test
    fun blackPaintCoversAndTheEraserUncovers() = test {
        val white = strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.4f, 1f, stroke(0.25f to 0.5f, 0.75f to 0.5f))
        val black = strokes("DataActionPaint", uniform(0, 0f, 0f, 0f), 0.2f, 1f, stroke(0.3f to 0.5f))
        val eraser = strokes("DataActionEraser", null, 0.2f, 1f, stroke(0.7f to 0.5f))
        val onBlack = maskOf(painting(white, black, eraser))
        assertEquals(listOf(0f, 1f, 0f), listOf(0.3f, 0.5f, 0.7f).map { onBlack.at(it, 0.5f) })
        val onWhite = maskOf(painting(white, black, eraser), white = true)
        assertEquals(listOf(0f, 1f, 1f), listOf(0.3f, 0.5f, 0.7f).map { onWhite.at(it, 0.5f) })
    }

    @Test
    fun paintedLayersHaveValuesAndCoverage() = test {
        val paint = strokes("DataActionPaint", uniform(roughness, 0.2f, 0.2f, 0.2f), 0.2f, 0.5f, stroke(0.5f to 0.5f))
        val layer = readLayer(layer("Dirt", painting(paint), fixing))
        val content = assertIs<LayerContent.Pixels>(layer.content)
        assertEquals(setOf<PaintingChannel>(Standard.Roughness), content.maps.keys)
        assertEquals(0.2f, content.maps.getValue(Standard.Roughness).load().at(0.5f, 0.5f), 1e-3f)
        val coverage = assertNotNull(content.coverage).load()
        assertEquals(0.5f, coverage.at(0.5f, 0.5f), 1e-3f)
        assertEquals(0f, coverage.at(0.9f, 0.5f))
        assertTrue(content.redrawn)
    }

    @Test
    fun channelsPaintedInDifferentPlacesHaveTheirOwnCoverage() = test {
        val left = strokes("DataActionPaint", uniform(roughness, 0.2f, 0.2f, 0.2f), 0.2f, 1f, stroke(0.25f to 0.5f))
        val right = strokes("DataActionPaint", uniform(height, 0.5f, 0.5f, 0.5f), 0.2f, 1f, stroke(0.75f to 0.5f))
        val content = assertIs<LayerContent.Pixels>(readLayer(layer("Dirt", painting(left, right), fixing)).content)
        val rough = assertNotNull(content.coverageOf(Standard.Roughness)).load()
        val high = assertNotNull(content.coverageOf(Standard.Height)).load()
        assertEquals(
            listOf(1f, 0f, 0f, 1f),
            listOf(rough.at(0.25f, 0.5f), rough.at(0.75f, 0.5f), high.at(0.25f, 0.5f), high.at(0.75f, 0.5f)),
        )
    }

    @Test
    fun masksWithoutPaintStaySimple() = test {
        assertNull(readLayer(layer("Open", fill(uniform(base, 1f, 1f, 1f)))).mask)
        val hidden = readLayer(layer("Hidden", fill(uniform(base, 1f, 1f, 1f)), mask = emptyList()))
        assertEquals(MaskContent.Plain(white = false), hidden.mask?.content)
    }

    @Test
    fun layersMixInTheUsualWayUnlessTheySayOtherwise() = test {
        val from = fill(uniform(base, 1f, 1f, 1f), uniform(height, 0f, 0f, 0f), uniform(roughness, 1f, 1f, 1f), uniform(custom, 1f, 1f, 1f))
        val layer = readLayer(layer("Dirt", from, blending = listOf(blending(base or custom, 7, 0.5f), blending(roughness, 0, 1f))))
        val blends = layer.channels.mapValues { it.value.blend to it.value.opacity }
        val expected = mapOf(
            Standard.BaseColor to (PaintBlendMode.Lighten to 0.5f),
            Standard.Height to (PaintBlendMode.Add to 1f),
            PaintingChannel.Custom("Wetness") to (PaintBlendMode.Lighten to 0.5f),
        )
        assertEquals<Map<out PaintingChannel, Any>>(expected, blends)
    }

    /** Red and green above, blue and nothing below. */
    private suspend fun readWithPicture(layer: Thing): ImportedLayer =
        read(project(document(set("Body", id, listOf(layer))), mapOf(pictureFile()))).sets.single().layers.single()

    @Test
    fun picturesInFillsAreMovedTurnedAndScaled() = test {
        fun placed(turn: Float, right: Float, wrap: Int) = thing(
            "DataActionFill",
            "enabled" to flag(true),
            "sources" to many(listOf(picture(roughness))),
            "projection" to choice(0),
            "uvSamplingWrap" to choice(wrap),
            "uvTransformation" to one(
                thing(
                    "DataTransformation2D",
                    "scaleFactors" to float(2f, 2f),
                    "rotation" to float(turn),
                    "translation" to float(right, 0f),
                ),
            ),
        )

        suspend fun coverage(fill: Thing): PaintingPixels =
            assertNotNull(assertIs<LayerContent.Pixels>(readWithPicture(layer("Sticker", fill)).content).coverage).load()
        fun PaintingPixels.shows(vararg places: Pair<Float, Float>): List<Boolean> = places.map { (u, v) -> at(u, v) > 0.5f }

        // The empty quarter of the picture is at its lower right, and the whole picture in the middle quarter of the texture.
        val inside = arrayOf(0.35f to 0.65f, 0.65f to 0.65f, 0.35f to 0.35f, 0.65f to 0.35f)
        val once = coverage(placed(turn = 0f, right = 0f, wrap = 0))
        assertEquals(listOf(true, true, true, false), once.shows(*inside))
        assertEquals(0f, once.at(0.1f, 0.65f))
        // A quarter to the left brings it to the upper right.
        val turned = coverage(placed(turn = (PI / 2).toFloat(), right = 0f, wrap = 0))
        assertEquals(listOf(true, false, true, true), turned.shows(*inside))
        val moved = coverage(placed(turn = 0f, right = 0.25f, wrap = 0))
        assertEquals(listOf(false, true, false), moved.shows(0.35f to 0.65f, 0.9f to 0.65f, 0.9f to 0.35f))
        assertEquals(listOf(true), coverage(placed(turn = 0f, right = 0f, wrap = 3)).shows(0.1f to 0.65f))
    }

    @Test
    fun picturesAreGrayInMasksAndSignedInHeights() = test {
        val masked = layer("Red", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(fill(picture(0))), white = false)
        val mask = assertIs<MaskContent.Pixels>(readWithPicture(masked).mask?.content).picture.load()
        assertEquals(1 / 3f, mask.at(0.2f, 0.8f), 0.01f)
        val high = assertIs<LayerContent.Pixels>(readWithPicture(layer("High", fill(picture(height)))).content)
        assertEquals(1 / 3f, high.maps.getValue(Standard.Height).load().at(0.2f, 0.8f), 0.01f)
    }

    @Test
    fun instancesShowTheLayerThatTheyReferTo() = test {
        val shown = layer("Rust", fill(uniform(roughness, 0.7f, 0.7f, 0.7f)), blending = listOf(blending(roughness, 4, 0.5f)))
        val numbered = Thing(shown.name, shown.fields + ("uid" to id(12)))
        val instance = thing(
            "DataLayerInstance",
            "label" to text("Rust again"),
            "enabled" to flag(true),
            "model" to Value(15) { it.out.i64(12) },
            "perChannelBlending" to structures(listOf(blending(-1, 25, 1f))),
        )
        val lost = Thing(
            instance.name,
            instance.fields.map {
                if (it.first ==
                    "model"
                ) {
                    "model" to Value(15) { out -> out.out.i64(99) }
                } else {
                    it
                }
            },
        )
        val layers = read(project(document(set("Body", id, listOf(numbered, instance, lost))))).sets.single().layers
        assertEquals("Rust again", layers[1].name)
        assertEquals(0.7f, assertIs<LayerContent.Fill>(layers[1].content).config.roughness)
        val blend = layers[1].channels.getValue(Standard.Roughness)
        assertEquals(PaintBlendMode.Multiply to 0.5f, blend.blend to blend.opacity)
        assertTrue(assertIs<LayerContent.Group>(layers[2].content).layers.isEmpty())
    }

    @Test
    fun paintStaysOnItsOwnSideOfATightGapBetweenIslands() = test {
        // Two squares far from each other on the model, whose UVs meet within a pixel.
        val border = 0.503f
        val far = 10f
        val squares = SppSceneMesh(
            name = "Squares",
            material = 0,
            positions = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f) +
                floatArrayOf(far, 0f, 0f, far + 1, 0f, 0f, far + 1, 1f, 0f, far, 1f, 0f),
            normals = FloatArray(24) { if (it % 3 == 2) 1f else 0f },
            uvs = floatArrayOf(0f, 0f, border, 0f, border, 1f, 0f, 1f, border, 0f, 1f, 0f, 1f, 1f, border, 1f),
            triangles = intArrayOf(0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7),
        )
        val scene = SppScene(listOf(squares), listOf(SppSceneMaterial("Body", 0)), FloatArray(3), 1f)
        val stamper = SppStamper(SppSurface(SppTriangles(scene)), 0, size, size)
        val pose = SppStampPose(Vec3.UNIT_Z, Vec3.UNIT_X, Vec3.UNIT_Y)
        stamper.add(
            listOf(SppStamp(Vec3(1f, 0.5f, 0f), pose, radius = 0.2f, strength = 1f, SppLaying.Wrapped)),
            SppBrush(null, SppTip.Square),
        )
        val painted = HashSet<Int>()
        stamper.finish { pixel, _ -> painted += pixel % size }
        assertEquals(31, painted.max())
    }

    @Test
    fun stampedPicturesStandUprightAndAreMirroredOnTheOtherSide() = test {
        // Red and green above, blue and nothing below.
        val picture = picture(base)
        // Its color doesn't count.
        val square = uniform(0, 0f, 0f, 0f)
        val stamp = strokes("DataActionPaint", picture, 0.8f, 1f, stroke(0.25f to 0.5f, mirrored = true), tip = square)
        val project = project(document(set("Body", id, listOf(layer("Eye", painting(stamp), fixing)))), mapOf(pictureFile()))
        val layer = assertIs<LayerContent.Pixels>(read(project).sets.single().layers.single().content)
        val coverage = assertNotNull(layer.coverage).load()
        val colors = layer.maps.getValue(Standard.BaseColor).load()

        fun shown(u: Float, v: Float): String = when {
            coverage.at(u, v) < 0.5f -> "nothing"
            else -> listOf("red", "green", "blue").maxBy { name ->
                colors.value((u * size).toInt(), ((1f - v) * size).toInt(), listOf("red", "green", "blue").indexOf(name))
            }
        }
        val places = listOf(0.15f to 0.6f, 0.35f to 0.6f, 0.15f to 0.4f, 0.35f to 0.4f)
        assertEquals(listOf("red", "green", "blue", "nothing"), places.map { (u, v) -> shown(u, v) })
        assertEquals(listOf("red", "green", "blue", "nothing"), places.map { (u, v) -> shown(1f - u, v) })
        assertEquals("nothing", shown(0.5f, 0.75f))
    }

    @Test
    fun fillsTakeTheirPictureFromAnAnchor() = test {
        val spot = strokes("DataActionPaint", uniform(base, 0.2f, 0.4f, 0.6f), 0.4f, 1f, stroke(0.25f to 0.5f))
        val anchor = thing("DataActionAnchor", "uid" to id(77), "label" to text("Spot"))
        val covered = fill(uniform(base, 0f, 0f, 0f))

        fun taken(from: Long, read: Long) = thing(
            "DataSourceReference",
            "channelTypes" to id(roughness),
            "opacity" to float(1f),
            "reference" to one(
                thing(
                    "DataReference",
                    "source" to id(from),
                    "bindings" to structures(listOf(thing("DataReferenceBinding", "output" to id(roughness), "source" to id(read)))),
                ),
            ),
        )

        suspend fun roughnessFrom(source: Thing): List<Float> {
            val layers = listOf(layer("Below", painting(spot), anchor, covered), layer("Above", fill(source)))
            val above = read(project(document(set("Body", id, layers)))).sets.single().layers.last()
            val pixels = assertIs<LayerContent.Pixels>(above.content)
            val coverage = assertNotNull(pixels.coverage).load()
            return listOf(
                pixels.maps.getValue(Standard.Roughness).load().at(0.25f, 0.5f),
                coverage.at(0.25f, 0.5f),
                coverage.at(0.75f, 0.5f),
            )
        }
        // The average of the three colors, and nothing where nothing is painted. What lies above the anchor doesn't count.
        roughnessFrom(taken(77, base)).zip(listOf(0.4f, 1f, 0f)).forEach { (found, expected) -> assertEquals(expected, found, 3e-3f) }
        assertEquals(listOf(0f, 1f, 1f), roughnessFrom(taken(78, base)))
    }

    @Test
    fun pressureChangesTheSizeAlongTheStroke() = test {
        val line = stroke(0.2f to 0.5f, 0.8f to 0.5f, pressure = listOf(0f, 1f))
        val mask = maskOf(painting(strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.4f, 1f, line)))
        assertEquals(listOf(1f, 0f), listOf(mask.at(0.2f, 0.53f), mask.at(0.2f, 0.58f)))
        assertTrue(mask.at(0.8f, 0.58f) > 0.9f)
    }

    @Test
    fun masksAreMixedAndStretched() = test {
        val gray = uniform(0, 0.5f, 0.5f, 0.5f)
        val multiplied = fill(uniform(0, 0.5f, 0.5f, 0.5f), blending = listOf(blending(0, 4, 1f)))
        val levels = thing(
            "DataLevels",
            "inputMinimum" to float(0f, 0f, 0f),
            "inputMaximum" to float(0.5f, 0.5f, 0.5f),
            "gamma" to float(1f, 1f, 1f),
            "outputMinimum" to float(1f, 1f, 1f),
            "outputMaximum" to float(0f, 0f, 0f),
        )
        val stretch = thing("DataActionFilterLevels", "enabled" to flag(true), "levels" to one(levels))
        assertEquals(0.25f, maskOf(fill(gray), multiplied).at(0.5f, 0.5f), 1e-3f)
        assertEquals(0.5f, maskOf(fill(gray), multiplied, stretch).at(0.5f, 0.5f), 1e-3f)
    }

    /** A material that the project only names. */
    private val grunge = thing(
        "DataSourceProcedural",
        "channelTypes" to id(-1),
        "opacity" to float(1f),
        "procedural" to one(thing("DataProcedural", "urlToSbsRes" to text("resource://shelf/grunge/grunge?version="))),
    )

    /** A project with a finished color, which is one [gray] in sRGB. */
    private suspend fun readWithFinished(gray: Int, layers: List<Thing>): ImportedPainting = readWithFinished(layers, size) { _, _ -> gray }

    /** The same with a [gray] for each pixel, where the rows count from the lowest one. */
    private suspend fun readWithFinished(layers: List<Thing>, side: Int, gray: (x: Int, y: Int) -> Int): ImportedPainting {
        val folder = "texture-cache/${id.toULong()}/77"
        val files = mapOf(
            "$folder/list" to ByteWriter(bigEndian = true).raw(ByteArray(12)).i64(base).toBytes(),
            "$folder/$base" to channelFile(
                35907,
                ByteArray(side * side * 4) { if (it % 4 == 3) -1 else gray(it / 4 % side, it / 4 / side).toByte() },
                side,
            ),
            "texture-cache/header" to ByteArray(4),
        )
        return read(project(document(set("Body", id, layers)), files))
    }

    @Test
    fun layersThatLeaveMostOfTheFinishedColorOutAreFound() = test {
        suspend fun showLess(gray: Int, vararg layers: Thing) = readWithFinished(gray, layers.toList()).sets.single().layersShowLess
        val line = stroke(0.25f to 0.5f, 0.75f to 0.5f)
        val eyes = layer("Eyes", painting(strokes("DataActionPaint", uniform(base, 1f, 0f, 0f), 0.2f, 1f, line)))
        assertTrue(showLess(gray = 40, eyes))
        // The bare surface has this gray too.
        assertFalse(showLess(gray = 188, eyes))
        // Colors that are only different leave nothing out.
        assertFalse(showLess(gray = 40, layer("Below", fill(uniform(base, 0.9f, 0.9f, 0.9f))), eyes))
        val everywhere = layer("Body", fill(uniform(base, 0.9f, 0.9f, 0.9f)), mask = listOf(fill(uniform(-1, 1f))))
        assertFalse(showLess(gray = 40, everywhere, eyes))
        assertFalse(showLess(gray = 40))
    }

    @Test
    fun missingGrungeGetsItsAverageStrengthFromTheFinishedColor() = test {
        // A quarter of white over black, in linear light.
        val gray = 137
        val below = layer("Below", fill(uniform(base, 0f, 0f, 0f)))
        val masked = layer("Muck", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(fill(grunge)))
        val painting = readWithFinished(gray, listOf(below, masked))
        val content = assertNotNull(painting.sets.single().layers.last().mask).content
        assertEquals(0.25f, assertIs<MaskContent.Pixels>(content).picture.load().value(9, 9), 5e-3f)
        assertEquals(listOf(PaintingIssue.Missing), painting.notes.map { it.issue })

        // Half of it lies above, where another layer hides the rest.
        val above = layer("Above", fill(uniform(base, 0f, 0f, 0f, opacity = 0.5f)))
        val covered = readWithFinished(99, listOf(below, masked, above)).sets.single().layers[1]
        val shown = assertIs<MaskContent.Pixels>(assertNotNull(covered.mask).content).picture.load()
        assertEquals(0.25f, shown.value(9, 9), 5e-3f)
    }

    @Test
    fun missingGrungeGetsItsPatternFromTheFinishedColor() = test {
        // White shows a quarter in half of the stripes and three quarters in the others, in linear light.
        val side = 512
        val layers = listOf(
            layer("Below", fill(uniform(base, 0f, 0f, 0f))),
            layer("Muck", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(fill(grunge))),
        )

        suspend fun strengths(stripe: Int): List<Float> {
            val painting = readWithFinished(layers, side) { x, _ -> if (x / stripe % 2 == 0) 137 else 225 }
            assertEquals(listOf(PaintingIssue.Similar), painting.notes.map { it.issue })
            val mask = assertNotNull(painting.sets.single().layers.last().mask).content
            val picture = assertIs<MaskContent.Pixels>(mask).picture.load()
            return listOf(stripe / 2, stripe + stripe / 2).map { picture.value(stripe * 20 + it, 99) }
        }
        val (dark, bright) = strengths(stripe = 8)
        assertEquals(0.25f, dark, 0.02f)
        assertEquals(0.75f, bright, 0.02f)
        // Lines of a single pixel are too fine for the small size that the layers are mixed at.
        val (even, odd) = strengths(stripe = 1)
        assertEquals(0.25f, even, 0.05f)
        assertEquals(0.75f, odd, 0.05f)
    }

    @Test
    fun missingGrungeKeepsItsAverageWhereOtherLayersHideIt() = test {
        val half = strokes("DataActionPaint", uniform(base, 0f, 0f, 0f), 0.6f, 1f, stroke(0.25f to 0f, 0.25f to 1f))
        val layers = listOf(
            layer("Below", fill(uniform(base, 0f, 0f, 0f))),
            layer("Muck", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(fill(grunge))),
            layer("Above", painting(half)),
        )
        val painting = readWithFinished(layers, size) { x, _ -> if (x < size / 2) 0 else 137 }
        val picture = assertIs<MaskContent.Pixels>(assertNotNull(painting.sets.single().layers[1].mask).content).picture.load()
        // The color is black there, which says nothing about what is below. Only the rim of the stroke takes a little away.
        assertEquals(0.25f, picture.at(0.25f, 0.5f), 0.1f)
        assertEquals(0.25f, picture.at(0.8f, 0.5f), 0.03f)
    }

    @Test
    fun missingGrungeStaysOutWhereItWouldNotHelp() = test {
        val below = layer("Below", fill(uniform(base, 0f, 0f, 0f)))
        val masked = layer("Muck", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(fill(grunge)), white = true)
        val painting = readWithFinished(255, listOf(below, masked))
        val shown = assertIs<MaskContent.Pixels>(assertNotNull(painting.sets.single().layers.last().mask).content).picture.load()
        assertEquals(1f, shown.value(9, 9))
        assertEquals(listOf(PaintingIssue.Skipped), painting.notes.map { it.issue })
    }

    @Test
    fun missingMaterialsGetTheColorThatTheyHaveUnderTheirMask() = test {
        // The layer covers a half, so the finished color is halfway between black and the one that it has to have.
        val half = fill(uniform(base, 0.5f, 0.5f, 0.5f))
        val layers = listOf(layer("Below", fill(uniform(base, 0f, 0f, 0f))), layer("Bark", fill(grunge), mask = listOf(half)))
        val pixels = assertIs<LayerContent.Pixels>(readWithFinished(137, layers).sets.single().layers.last().content)
        assertEquals(0.735f, pixels.maps.getValue(Standard.BaseColor).load().value(9, 9), 0.01f)
    }

    @Test
    fun whatIsUnknownIsNoted() = test {
        val levels = thing("DataActionFilterLevels", "enabled" to flag(true), "strange" to Value(99) { it.out.i32(5) })
        val unknown = layer("Dirt", fill(uniform(base, 1f, 0f, 0f)), levels, blending = listOf(blending(base, 77, 1f)))
        val painting = read(project(document(set("Body", id, listOf(unknown, layer("After", fill(uniform(base, 1f, 1f, 1f))))))))
        assertEquals(listOf("Dirt", "After"), painting.sets.single().layers.map { it.name })
        val notes = painting.notes.map { Triple(it.issue, it.name, it.detail) }
        assertTrue(Triple(PaintingIssue.Similar, "Dirt", "Levels") in notes, "$notes")
        assertTrue(Triple(PaintingIssue.Similar, "Dirt", "Blend mode 77") in notes, "$notes")
    }

    @Test
    fun anObjectThatRefersToAnotherIsReadToItsEnd() {
        val from = thing("Reference", "source" to Value(15) { it.out.i64(42) }, "label" to text("Edge"))
        val file = SppObjectReader.read(ObjectWriter().file(from))
        assertTrue(file.damage.isEmpty())
        assertEquals(42L to "Edge", file.root?.long("source") to file.root?.text("label"))
    }

    @Test
    fun severalCoresCanReadTheSameList() = test {
        val count = 200
        val list = thing("Root", "list" to structures(List(count) { thing("Pair", "a" to float(it.toFloat()), "b" to id(it.toLong())) }))
        val read = assertNotNull(assertNotNull(SppObjectReader.read(ObjectWriter().file(list)).root).structures("list"))
        withContext(Dispatchers.Default) {
            repeat(8) {
                launch {
                    repeat(200) {
                        assertEquals(List(count) { i -> i.toLong() }, read.objects().map { it.long("b") }.toList())
                        assertEquals(List(count) { i -> i.toFloat() }, List(count) { i -> read.float(i, "a") })
                    }
                }
            }
        }
    }

    @Test
    fun classesInAnUnreadablePartStillCount() {
        val inner = thing("Inner", "value" to choice(3))
        val odd = thing("Odd", "strange" to Value(99) { it.out.i32(5) }, "inner" to one(inner))
        val file = SppObjectReader.read(
            ObjectWriter().file(
                thing(
                    "Root",
                    "a" to one(odd),
                    "b" to one(inner),
                    "c" to one(thing("Last", "x" to choice(9))),
                ),
            ),
        )
        val root = assertNotNull(file.root)
        assertEquals("Odd", file.damage.single().className)
        assertEquals(3, root.child("b")?.int("value"))
        assertEquals(9, root.child("c")?.int("x"))
    }

    @Test
    fun imagesAreReadFromTheTop() = test {
        val content = byteArrayOf(10, 20, 30, 40, 50, 60)
        val packed = lz4(content)
        val head = settings(
            "version" to "v2",
            "width" to 3,
            "height" to 2,
            "format" to "LUM8",
            "compression" to "lz4",
            "dataSizeLZ4" to packed.size,
        )
        val picture = readSppImage(head + packed)
        assertContentEquals(content, picture.bytes)
        assertEquals(20 / 255f, picture.value(picture.pixel(1, 0), 0))
        val blueFirst = lz4(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        val form = settings(
            "width" to 2,
            "height" to 1,
            "format" to "BGRA8",
            "compression" to "lz4",
            "dataSizeLZ4" to blueFirst.size,
        )
        assertContentEquals(byteArrayOf(3, 2, 1, 4, 7, 6, 5, 8), readSppImage(form + blueFirst).bytes)
        val unpacked = settings("width" to 1, "height" to 1, "format" to "BGRA8", "compression" to "raw", "dataSizeRaw" to 4)
        assertContentEquals(byteArrayOf(3, 2, 1, 4), readSppImage(unpacked + byteArrayOf(1, 2, 3, 4)).bytes)
    }

    @Test
    fun picturesThatCanNotBeReadAreNoted() = test {
        val strange = settings("width" to 1, "height" to 1, "format" to "XYZ8", "compression" to "lz4", "dataSizeLZ4" to 0)
        val document = document(set("Body", id, listOf(layer("Eyes", fill(picture(roughness))))))
        val notes = read(project(document, mapOf("resources/$pictureName" to strange))).notes
        assertEquals(listOf(PaintingIssue.Missing), notes.map { it.issue })
        assertTrue(read(project(document, mapOf(pictureFile()))).notes.isEmpty())
    }

    @Test
    fun halfCoveredColorsWereMultipliedInLinearLight() = test {
        val stored = (linearToSrgb(0.4f) * 255).roundToInt()
        val color = ByteArray(size * size * 4) { if (it % 4 == 3) 102 else stored.toByte() }
        val folder = "texture-cache/${id.toULong()}/77"
        val list = ByteWriter(bigEndian = true).raw(ByteArray(12)).i64(base).toBytes()
        val files = mapOf("$folder/list" to list, "$folder/$base" to channelFile(35907, color))
        val merged = read(project(document(set("Body", id, emptyList())), files)).sets.single().merged
        // White paint over 0.4 of the surface.
        assertEquals(linearToSrgb(0.4f + 0.6f * 0.498f), merged.getValue(Standard.BaseColor).load().value(0, 0), 5e-3f)
    }

    @Test
    fun otherFilesAreRefusedWithTheVersion() = test {
        assertFailsWith<InvalidPainting> { read(ByteArray(3000)) }
        val message = assertFailsWith<InvalidPainting> { read(project(ByteArray(100))) }.message.orEmpty()
        assertTrue("10.1.2" in message, message)
    }

    @Test
    fun damagedProjectsNeverFailInAnotherWay() = test {
        val white = strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.4f, 1f, stroke(0.25f to 0.5f, 0.75f to 0.5f, mirrored = true))
        val layers = listOf(layer("Moss", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(painting(white))), layer("Dirt", painting(white)))
        val sound = project(document(set("Body", id, layers)))
        val random = Random(3)
        repeat(300) {
            val damaged = sound.copyOf()
            repeat(1 + random.nextInt(4)) { damaged[random.nextInt(damaged.size)] = random.nextInt().toByte() }
            try {
                loadEverything(read(damaged).sets.flatMap { it.layers })
            } catch (_: InvalidPainting) {
                return@repeat
            }
        }
    }

    private suspend fun loadEverything(layers: List<ImportedLayer>) {
        for (layer in layers) {
            when (val content = layer.mask?.content) {
                is MaskContent.Pixels -> content.picture.load()
                is MaskContent.Steps -> loadEverything(content.steps)
                else -> Unit
            }
            when (val content = layer.content) {
                is LayerContent.Pixels -> (content.maps.values + listOfNotNull(content.coverage)).forEach { it.load() }
                is LayerContent.Steps -> loadEverything(content.steps)
                is LayerContent.Group -> loadEverything(content.layers)
                else -> Unit
            }
        }
    }
}
