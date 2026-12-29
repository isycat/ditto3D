package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.ByteArraySource
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedPainting
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.core.strokes.StepPicture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** Projects made up for tests, and what the reader finds in them. */
abstract class SppProjectTest {
    internal val size = 64
    internal val id = -5_000_000_000_000_000_000L
    internal val base = 0x1L
    internal val height = 0x2L
    internal val roughness = 0x80L
    internal val custom = 0x10000L

    internal fun uniform(bits: Long, vararg color: Float, opacity: Float = 1f) =
        thing("DataSourceUniform", "channelTypes" to id(bits), "opacity" to float(opacity), "color" to float(*color))

    internal fun fill(vararg sources: Thing, blending: List<Thing> = emptyList()) = thing(
        "DataActionFill",
        "enabled" to flag(true),
        "channelTypes" to id(-1),
        "sources" to many(sources.toList()),
        "perChannelBlending" to structures(blending),
    )

    internal val pictureName = "${"1".repeat(40)}.image"

    internal fun pictureFile(): Pair<String, ByteArray> {
        val packed = lz4(byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -1, 0, 0, -1, -1, 0, 0, 0, 0))
        val head = settings(
            "version" to "v2",
            "width" to 2,
            "height" to 2,
            "format" to "RGBA8",
            "compression" to "lz4",
            "dataSizeLZ4" to packed.size,
        )
        return "resources/$pictureName" to head + packed
    }

    internal fun picture(bits: Long) = thing(
        "DataSourceBitmap",
        "channelTypes" to id(bits),
        "opacity" to float(1f),
        "bitmap" to one(thing("DataBitmap", "urlToBitmapRes" to text("resource://project/eye?version=$pictureName"))),
    )

    internal fun stack(items: List<Thing>) = thing("DataStackLayers", "items" to many(items))

    internal fun layer(
        name: String,
        vararg actions: Thing,
        mask: List<Thing>? = null,
        white: Boolean = mask == null,
        blending: List<Thing> = emptyList(),
    ) = thing(
        "DataLayerColor",
        "label" to text(name),
        "enabled" to flag(true),
        "actions" to one(thing("DataStackActions", "items" to many(actions.toList()))),
        "maskActions" to one(mask?.let { thing("DataStackActions", "items" to many(it)) }),
        "maskInitial" to float(if (white) 1f else 0f),
        "maskEnabled" to flag(true),
        "perChannelBlending" to structures(blending),
    )

    internal fun blending(bits: Long, mode: Int, opacity: Float) =
        thing("DataBlending", "channelTypes" to id(bits), "blendingMode" to choice(mode), "opacity" to float(opacity))

    /** A camera in front of the square that sees exactly its 2 by 2, looking along -z. */
    internal val view = FloatArray(16) { if (it % 5 == 0) 1f else 0f }.also { it[14] = -5f }
    internal val projection = FloatArray(16) { if (it % 5 == 0) 1f else 0f }.also { it[10] = -0.1f }
    internal val mirror = FloatArray(16) { if (it % 5 == 0) 1f else 0f }.also { it[0] = -1f }

    internal fun stroke(vararg points: Pair<Float, Float>, mirrored: Boolean = false, pressure: List<Float> = emptyList()) = thing(
        "DataStroke",
        "points" to
            structures(
                points.mapIndexed { i, (x, y) ->
                    thing(
                        "DataStrokeKey",
                        "position" to float(x, y),
                        "time" to float(i.toFloat()),
                        "type" to choice(0),
                    )
                },
            ),
        "pressure" to structures(
            pressure.mapIndexed { i, value ->
                thing("DataTimelineKey", "x" to float(i.toFloat()), "value" to float(value), "type" to choice(0))
            },
        ),
        "viewMatrix" to float(*view),
        "projectionMatrix" to float(*projection),
        "viewType" to choice(1),
        "duplicateCount" to int(if (mirrored) 1 else 0),
        "duplicateMatrix" to float(*mirror),
        "randomSeed" to unsigned(7),
    )

    internal val roundTip = thing(
        "DataSourceProcedural",
        "procedural" to one(
            thing(
                "DataProcedural",
                "urlToSbsRes" to text("resource://shelf/shape/shape?version=${"0".repeat(40)}.sbsar"),
                "tweaks" to many(listOf(thing("DataTweakFloat", "identifier" to text("hardness"), "value" to float(1f)))),
            ),
        ),
    )

    internal fun strokes(kind: String, source: Thing?, brushSize: Float, opacity: Float, vararg strokes: Thing, tip: Thing = roundTip) =
        thing(
            kind,
            "enabled" to flag(true),
            "opacity" to float(opacity),
            "sourceColor" to many(listOfNotNull(source)),
            "sourceTransparent" to many(listOf(tip)),
            "brush" to one(
                thing(
                    "DataBrush",
                    "brushSize" to float(brushSize),
                    "flow" to float(1f),
                    "alignment" to choice(3),
                    "stampsEmitter" to one(
                        thing(
                            "DataEmitterStroke",
                            "spacing" to float(0.1f),
                            "pressureSizeEnabled" to flag(true),
                            "pressureSizeMinimum" to float(0.5f),
                        ),
                    ),
                ),
            ),
            "strokes" to many(strokes.toList()),
        )

    internal fun painting(vararg actions: Thing) = thing(
        "DataActionGroup",
        "enabled" to flag(true),
        "subStack" to one(stack(actions.toList())),
    )

    internal fun set(name: String, id: Long, layers: List<Thing>) = thing(
        "DataMaterial",
        "sceneMaterialName" to text(name),
        "sceneMaterialUID" to id(id),
        "resolutionLog2" to int(6, 6),
        "stacks" to many(
            listOf(
                thing(
                    "DataMaterialStack",
                    "channels" to many(
                        listOf(base to 0, height to 5, roughness to 1, custom to 1).map { (bit, format) ->
                            val name = if (bit == custom) "Wetness" else ""
                            thing("DataChannel", "type" to bit(bit), "format" to choice(format), "userName" to text(name))
                        },
                    ),
                    "stack" to one(stack(layers)),
                ),
            ),
        ),
    )

    internal fun document(vararg sets: Thing) = ObjectWriter().file(thing("DataDocument", "materials" to many(sets.toList())))

    internal fun channelFile(format: Int, bytes: ByteArray, side: Int = size): ByteArray {
        val packed = lz4(bytes)
        val head = settings(
            "version" to "v1",
            "width" to side,
            "height" to side,
            "internalFormat" to format,
            "bufferSize" to bytes.size.toLong(),
            "compression" to "lz4",
        )
        return ByteWriter(bigEndian = true).raw(head).i32(packed.size).raw(packed).toBytes()
    }

    internal fun project(document: ByteArray, more: Map<String, ByteArray> = emptyMap(), scene: ByteArray = scene("Body slot" to id)) =
        container(
            mapOf(
                "paint/document.bin" to document,
                "paint/scene.assbin" to scene,
                "projectsettings.ini" to
                    settings(".versionAtLastSave/major" to 10, ".versionAtLastSave/minor" to 1, ".versionAtLastSave/patch" to 2),
            ) + more,
        )

    internal suspend fun read(bytes: ByteArray): ImportedPainting = SppReader.read(ByteArraySource(bytes), "model.spp")

    internal suspend fun readLayer(layer: Thing): ImportedLayer =
        read(project(document(set("Body", id, listOf(layer))))).sets.single().layers.single()

    internal fun PaintingPixels.at(u: Float, v: Float): Float = value((u * width).toInt(), ((1f - v) * height).toInt())

    /** Changes nothing, but makes finished pixels of the strokes below it. */
    internal val fixing = thing(
        "DataActionFilterProcedural",
        "enabled" to flag(true),
        "procedural" to one(
            thing(
                "DataProcedural",
                "urlToSbsRes" to text("resource://shelf/contrast_luminosity/contrast_luminosity?version=${"0".repeat(40)}.sbsar"),
                "tweaks" to many(emptyList()),
            ),
        ),
    )

    internal suspend fun maskOf(vararg actions: Thing, white: Boolean = false): PaintingPixels {
        val layer = readLayer(layer("Moss", fill(uniform(base, 1f, 1f, 1f)), mask = actions.toList() + fixing, white = white))
        return assertIs<MaskContent.Pixels>(assertNotNull(layer.mask).content).picture.load()
    }

    internal fun test(body: suspend CoroutineScope.() -> Unit) = runBlocking { body() }

    internal suspend fun loadEverything(steps: LayerSteps) = steps.steps.map { it.content }.filterIsInstance<StepContent.Pixels>()
        .flatMap { it.channels }.flatMap { listOfNotNull(it.picture, it.coverage) }.forEach { load(it) }

    internal suspend fun load(picture: StepPicture): PaintingPixels = assertIs<StepPicture.New>(picture).picture.load()
}
