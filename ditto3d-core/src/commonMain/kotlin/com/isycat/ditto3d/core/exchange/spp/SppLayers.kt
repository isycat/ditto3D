package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.exchange.binary.UnreadableFileException
import com.isycat.ditto3d.core.painting.ChannelBlend
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedMask
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingIssue
import com.isycat.ditto3d.core.painting.PaintingNote

/** Turns the layers of one texture set into ditto3D's, and gives [notes] whatever can't be the same. */
internal class SppLayers(
    private val place: SppWorkplace,
    private val channels: List<SppChannel>,
    private val material: String,
    private val notes: MutableCollection<PaintingNote>,
    /** Every layer of the project by its number. */
    private val everyLayer: Map<Long, SppObject>,
) {
    private val open = HashSet<Long>()
    private val steps = SppSteps(place)

    suspend fun read(stack: SppObject?): List<ImportedLayer> = stack?.children("items").orEmpty().map { layer(it) }

    /** Works out what stands in for pictures and materials that the project doesn't have. This comes before [read]. */
    suspend fun guess(stack: SppObject?) {
        val layers = stack?.children("items").orEmpty()
        if (!layers.any { lacksSomething(it) }) return
        try {
            place.guess(layers, channels, everyLayer)
        } catch (_: UnreadableFileException) {
            // Then the averages of the finished channels have to do.
        }
    }

    /** Whether much of what the finished color shows has no paint in the layers. This comes after [guess]. */
    suspend fun showLess(stack: SppObject?): Boolean = try {
        place.isMuchBare(stack?.children("items").orEmpty(), channels, everyLayer)
    } catch (_: UnreadableFileException) {
        false
    }

    private suspend fun lacksSomething(layer: SppObject): Boolean = layer.child("subStack")?.children("items").orEmpty().any {
        lacksSomething(it)
    } || listOf("actions", "maskActions").any { steps ->
        layer.child(steps)?.children("items").orEmpty().any { step ->
            val paints = step.child("subStack")?.children("items").orEmpty()
            (step.children("sources") + paints.flatMap { it.children("sourceColor") }).any { isMissing(it) }
        }
    }

    private suspend fun isMissing(source: SppObject): Boolean = when (source.className) {
        SppNames.UNIFORM, SppNames.REFERENCE -> false
        SppNames.BITMAP -> SppReference.of(source.child("bitmap")?.text("urlToBitmapRes"))?.path?.let { place.canRead(it) } != true
        else -> true
    }

    private fun note(issue: PaintingIssue, layer: String, what: String) {
        notes += PaintingNote(issue, layer, what, material)
    }

    private suspend fun layer(from: SppObject): ImportedLayer {
        val name = from.text("label")?.oneLine().orEmpty()
        return if (from.className == SppNames.INSTANCE) instance(from, name) else layer(from, name)
    }

    private suspend fun instance(from: SppObject, name: String): ImportedLayer {
        val number = from.long("model") ?: 0L
        val shown = everyLayer[number]
        if (shown == null || !open.add(number)) {
            note(PaintingIssue.Missing, name, "Instance")
            return ImportedLayer(name, LayerContent.Group(emptyList()), visible = from.flag("enabled") != false)
        }
        checkLimits(name, from)
        val content = layer(shown, name).also { open -= number }
        val mask = mask(name, from)
        val blends = channels.associateWith { SppBlending.of(from, it.bit) }
        val visible = from.flag("enabled") != false
        // An instance only adds a mask and an opacity of its own to what the other layer shows.
        if (mask == null && blends.values.all { it.code == SppBlending.PASS_THROUGH && it.opacity == 1f }) {
            return ImportedLayer(name, content.content, visible && content.visible, channels = content.channels, mask = content.mask)
        }
        return ImportedLayer(
            name = name,
            content = LayerContent.Group(listOf(content), passThrough = true),
            visible = visible,
            channels = blends.filterValues { !it.isOff }.entries.associate { it.key.target to blend(name, it.value, null, it.key) },
            mask = mask,
        )
    }

    private suspend fun layer(from: SppObject, name: String): ImportedLayer {
        val group = from.className == SppNames.GROUP
        val actions = from.child("actions")?.children("items").orEmpty().filter { it.flag("enabled") != false }
        actions.forEach { checkAction(name, it) }
        checkLimits(name, from)
        val uniform = if (group) null else uniformFill(actions)
        val changed = channels.filter { channel ->
            !blendingOf(from, channel).isOff && (group || actions.any { it.paints(channel) })
        }
        val content = when {
            group -> LayerContent.Group(read(from.child("subStack")), passThrough = passesThrough(from))
            uniform != null -> fill(uniform, changed)
            else -> painted(actions, changed)
        }
        return ImportedLayer(
            name = name,
            content = content,
            visible = from.flag("enabled") != false,
            channels = changed.associate { it.target to blend(name, blendingOf(from, it), uniform, it) },
            mask = mask(name, from),
        )
    }

    private fun blendingOf(from: SppObject, channel: SppChannel): SppBlending =
        SppBlending.of(from, channel.bit).let { if (from.className == SppNames.GROUP) it else it.onItsOwn(channel.bit) }

    private fun passesThrough(group: SppObject): Boolean =
        channels.isNotEmpty() && channels.all { SppBlending.find(group, it.bit)?.code == SppBlending.PASS_THROUGH }

    /** The step of a layer that is nothing but one color for each channel, which ditto3D can keep as a fill. */
    private fun uniformFill(actions: List<SppObject>): SppObject? = actions.singleOrNull()?.takeIf { fill ->
        fill.className == SppNames.FILL &&
            fill.children("sources").all { it.className == SppNames.UNIFORM }
    }

    private fun blend(layer: String, blending: SppBlending, uniform: SppObject?, channel: SppChannel): ChannelBlend {
        if (!blending.isLayerKnown) note(PaintingIssue.Similar, layer, "Blend mode ${blending.code}")
        val inFill = if (uniform ==
            null
        ) {
            1f
        } else {
            SppBlending.of(uniform, channel.bit).opacity * opacityOf(sourceFor(uniform, channel) ?: uniform)
        }
        return ChannelBlend(blending.layerMode, blending.opacity * inFill)
    }

    private fun sourceFor(fill: SppObject, channel: SppChannel): SppObject? =
        fill.children("sources").firstOrNull { concerns(it.long("channelTypes"), channel.bit) }

    private fun fill(action: SppObject, changed: List<SppChannel>): LayerContent.Fill {
        val values = changed.associate { it.target to uniformValues(action, it) }
        val plain = FillLayerConfig()
        val (red, green, blue) = values[Standard.BaseColor] ?: listOf(plain.baseR, plain.baseG, plain.baseB)
        val (glowRed, glowGreen, glowBlue) = values[Standard.Emissive] ?: listOf(0f, 0f, 0f)
        val config = plain.copy(
            baseR = red,
            baseG = green,
            baseB = blue,
            metallic = values[Standard.Metallic]?.single() ?: plain.metallic,
            roughness = values[Standard.Roughness]?.single() ?: plain.roughness,
            // A fill counts the height from -1 to 1, and a picture from 0 to 1.
            height = values[Standard.Height]?.let { it.single() * 2 - 1 } ?: plain.height,
            emissiveR = glowRed,
            emissiveG = glowGreen,
            emissiveB = glowBlue,
        )
        // The settings of a fill have no place for the other channels, so those get a picture of a single pixel.
        val own = setOf(Standard.BaseColor, Standard.Metallic, Standard.Roughness, Standard.Height, Standard.Emissive)
        val maps = changed.filter { it.target !in own }.associate { channel ->
            val color = values.getValue(channel.target)
            channel.target to paintPixels(1, 1, channel.target.components, channel.depth) { _, component -> color[component] }
        }
        return LayerContent.Fill(config, maps)
    }

    private fun uniformValues(fill: SppObject, channel: SppChannel): List<Float> {
        val color = sourceFor(fill, channel)?.floats("color")
        return List(channel.target.components) { component ->
            val value = color?.getOrNull(component) ?: 0f
            val number = if (value.isFinite()) value else 0f
            // Unlike the pictures, the settings of a fill have the base color in linear light, as the file does.
            if (channel.target == Standard.BaseColor) number else channel.toTarget(number, component)
        }
    }

    private suspend fun painted(actions: List<SppObject>, changed: List<SppChannel>): LayerContent {
        steps.read(actions, changed)?.let { return LayerContent.Steps(it.steps, it.canDiffer) }
        val together = changed.map { channel -> actions.map { it.coverageIn(channel) } }.distinct().size <= 1
        val rendering = SppRendering(actions, changed, isCoveredAlike = together)
        return LayerContent.Pixels(
            maps = changed.associate { it.target to SppPaintedValues(place, rendering, it) },
            coverage = changed.firstOrNull()?.takeIf { together }?.let { SppPaintedCoverage(place, rendering, it) },
            channelCoverage = if (together) {
                emptyMap()
            } else {
                changed.associate { it.target to SppPaintedCoverage(place, rendering, it) }
            },
            redrawn = actions.any { it.hasStrokes },
        )
    }

    private suspend fun mask(layer: String, from: SppObject): ImportedMask? {
        if (from.flag("maskEnabled") == false) return null
        val start = from.maskStart
        val actions = from.child("maskActions")?.children("items").orEmpty().filter { it.flag("enabled") != false }
        actions.forEach { checkAction(layer, it, inMask = true) }
        val drawn = actions.filter { it.className in drawing || it.hasStrokes || it.hasFilledFaces }
        if (drawn.isEmpty()) return if (start == 1f) null else ImportedMask(MaskContent.Plain(white = false))
        steps.read(drawn, listOf(null), start)?.let { return ImportedMask(MaskContent.Steps(it.steps, it.canDiffer)) }
        val picture = SppPaintedValues(place, SppRendering(drawn, listOf(null), start), channel = null)
        return ImportedMask(MaskContent.Pixels(picture, redrawn = drawn.any { it.hasStrokes }))
    }

    /** Notes what a step does that can't be done here, or not in the same way. */
    private suspend fun checkAction(layer: String, action: SppObject, inMask: Boolean = false) {
        when (action.className) {
            SppNames.FILL -> {
                action.children("sources").forEach { checkSource(layer, it, inMask) }
                action.children("perChannelBlending").map { SppBlending.of(action, it.long("channelTypes")) }
                    .filter { !it.isStepKnown && !it.isOff }
                    .forEach { note(PaintingIssue.Similar, layer, "Blend mode ${it.code}") }
                val flat = action.children("sources").all { it.className == SppNames.UNIFORM }
                if (!flat && !SppPlacement.isKnown(action)) note(PaintingIssue.Similar, layer, "Projection")
                if (action.child("symmetry")?.flag("enabled") == true) note(PaintingIssue.Skipped, layer, "Symmetry")
            }
            SppNames.PAINTING -> action.child("subStack")?.children("items").orEmpty().forEach { checkStrokes(layer, it, inMask) }
            // It only gives a name to what is below.
            SppNames.ANCHOR -> Unit
            SppNames.LEVELS -> if (!inMask) note(PaintingIssue.Similar, layer, action.title)
            SppNames.FILTER -> {
                val filter = SppFilter.of(action)
                if (filter == null) {
                    note(PaintingIssue.Skipped, layer, action.title)
                } else if (!SppFilter.isExact(filter)) {
                    note(PaintingIssue.Similar, layer, action.title)
                }
            }
            else -> note(PaintingIssue.Skipped, layer, action.title)
        }
    }

    private suspend fun checkStrokes(layer: String, action: SppObject, inMask: Boolean) {
        if (action.flag("enabled") == false) return
        when (action.className) {
            SppNames.PAINT -> action.children("sourceColor").forEach { checkSource(layer, it, inMask) }
            in unpainted -> Unit
            SppNames.FACES -> {
                if (!inMask || action.children("hits").any { !it.isInView }) note(PaintingIssue.Skipped, layer, "Filled faces")
                return
            }
            else -> return note(PaintingIssue.Skipped, layer, action.title)
        }
        if (action.children("strokes3D").isNotEmpty()) note(PaintingIssue.Skipped, layer, "3D strokes")
        if (action.child("sourceStencil") != null ||
            action.children("sourceStencil").isNotEmpty()
        ) {
            note(PaintingIssue.Skipped, layer, "Stencil")
        }
        val tip = action.tipSource ?: return
        if (!canDraw(tip)) note(PaintingIssue.Similar, layer, tip.graphName.ifEmpty { "Brush" })
    }

    /** Whether the shape of a brush comes out as it was, or close to it, and not as a plain round one. */
    private fun canDraw(tip: SppObject): Boolean = tip.className != SppNames.PROCEDURAL ||
        tip.graphName == SppNames.TIP_ROUND ||
        SppSources.hasStockTip(tip.graphName) ||
        (tip.isPictureTip && tip.find(SppNames.BITMAP) != null)

    private suspend fun checkSource(layer: String, source: SppObject, inMask: Boolean) {
        val issue = when {
            !inMask -> if (SppStock.hasSurface(source)) PaintingIssue.Similar else PaintingIssue.Missing
            place.guesses.hasPattern(source) -> PaintingIssue.Similar
            place.guesses.find(source, channel = null) != null -> PaintingIssue.Missing
            SppStock.hasPattern(source) -> PaintingIssue.Similar
            else -> PaintingIssue.Skipped
        }
        when (source.className) {
            SppNames.UNIFORM -> Unit
            SppNames.BITMAP -> {
                val picture = SppReference.of(source.child("bitmap")?.text("urlToBitmapRes"))
                if (picture?.path == null || !place.canRead(picture.path)) note(issue, layer, picture?.name ?: "Picture")
            }
            SppNames.REFERENCE -> {
                val isFound = (if (inMask) listOf(null) else channels).any { place.anchors.find(source, it) != null }
                note(if (isFound) PaintingIssue.Similar else issue, layer, "Anchor")
            }
            SppNames.PROCEDURAL -> note(issue, layer, source.graphName.ifEmpty { "Material" })
            else -> note(issue, layer, source.title)
        }
    }

    /** A layer can be limited to parts of the model, which has no counterpart. */
    private fun checkLimits(layer: String, from: SppObject) {
        val parts = listOf("enabledMeshList", "enabledUVTileList").any {
            from.children(it).isNotEmpty() ||
                (from.structures(it)?.size ?: 0) > 0
        }
        val defaults = listOf("enabledMeshDefault", "enabledUVTileDefault").any { from.flag(it) == false }
        if (parts || defaults) note(PaintingIssue.Skipped, layer, "Geometry mask")
    }

    /** What decides where a step paints in [channel]. Channels for which this is the same are covered alike. */
    private fun SppObject.coverageIn(channel: SppChannel): List<Any?> = when (className) {
        SppNames.FILL -> sourceFor(this, channel).let { source ->
            val pictured = source != null && source.className != SppNames.UNIFORM
            listOf(
                source?.let {
                    opacityOf(it)
                },
                SppBlending.of(this, channel.bit).opacity,
                if (pictured) source else null,
                channel.bit.takeIf {
                    source?.className ==
                        SppNames.REFERENCE
                },
            )
        }
        SppNames.PAINTING -> child("subStack")?.children("items").orEmpty().map { paint ->
            val source = paint.children("sourceColor").firstOrNull { concerns(it.long("channelTypes"), channel.bit) }
            source?.let { opacityOf(it) } to
                (paint.className in unpainted && paint.changes(channel))
        }
        // Some filters spread the paint, and only in the channels that they are for.
        SppNames.FILTER -> listOf(SppFilter.of(this)?.spreads == true && concerns(long("channelTypes")?.takeIf { it != 0L }, channel.bit))
        else -> emptyList()
    }

    /** Steps that change paint without having any of their own. */
    private val unpainted = setOf(SppNames.ERASER, SppNames.CLONE, SppNames.SMUDGE)

    /** Whether a step leaves anything in [channel]. */
    private fun SppObject.paints(channel: SppChannel): Boolean = when (className) {
        SppNames.FILL -> sourceFor(this, channel) != null
        SppNames.PAINTING -> child("subStack")?.children("items").orEmpty().any { paint ->
            paint.className == SppNames.PAINT && paint.children("sourceColor").any { concerns(it.long("channelTypes"), channel.bit) }
        }
        else -> false
    }
}

/** The steps that change a mask, besides strokes. */
private val drawing = setOf(SppNames.FILL, SppNames.LEVELS, SppNames.FILTER)

internal val SppObject.hasStrokes: Boolean
    get() = className == SppNames.PAINTING && child("subStack")?.children("items").orEmpty().any { it.children("strokes").isNotEmpty() }

private val SppObject.hasFilledFaces: Boolean
    get() = className == SppNames.PAINTING && child("subStack")?.children("items").orEmpty().any { it.className == SppNames.FACES }

/** What to call something that the reader doesn't know: the graph that it runs, or else its class. */
private val SppObject.title: String
    get() = graphName.ifEmpty {
        className.removePrefix("DataActionFilter").removePrefix("DataAction").removePrefix("DataSource").removePrefix("Data")
    }
