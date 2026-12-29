package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.painting.ChannelBlend
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedMask
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingIssue
import com.isycat.ditto3d.core.painting.PaintingNote
import com.isycat.ditto3d.core.painting.PaintingPicture
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.bottomUp
import com.isycat.ditto3d.core.painting.resizedTo
import com.isycat.ditto3d.core.strokes.LayerSteps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the pictures of a painting go: the first of the UV tiles that a [set] has. */
internal class PaintingCanvas(val set: PaintSet, val tileSize: Int, val columns: Int, val rows: Int) {
    val hasTiles: Boolean get() = columns * rows > 1
}

/**
 * Adds the layers of a painting to the set of [canvas], from the bottom up. [customNames] are the project's names for the custom
 * channels, and [material] is what the notes name.
 */
internal class PaintingLayers(
    private val paint: ScenePaintLayers,
    private val canvas: PaintingCanvas,
    private val customNames: Map<PaintingChannel.Custom, String>,
    private val material: String,
    private val onLayer: () -> Unit,
) {
    private val set = canvas.set

    /** What the layers here can't show. */
    val notes = ArrayList<PaintingNote>()

    /** The layers that don't show and are still to get their paint, which is what takes long. */
    val unpainted = ArrayList<UnpaintedLayer>()
    private val hiddenGroups = HashSet<Int>()

    /** Runs [work], which gives a new layer its paint, or keeps it for later if nobody can see that layer. */
    private suspend fun paint(id: Int, layer: ImportedLayer, group: Int?, work: suspend () -> Unit) {
        if (layer.visible && group !in hiddenGroups) work() else unpainted += UnpaintedLayer(set, id, layer.name, work)
    }

    /** Adds [layers] on top of what is there, or of what is in [group]. Returns what they became. */
    suspend fun add(layers: List<ImportedLayer>, group: Int? = null): List<Int> = layers.flatMap { layer ->
        when (val content = layer.content) {
            is LayerContent.Group -> listOf(addGroup(layer, content, group))
            is LayerContent.Pixels -> addPixels(layer, content, group)
            is LayerContent.Steps -> addSteps(layer, content.steps, group)
            is LayerContent.Fill -> when {
                content.maps.isEmpty() -> listOf(addFill(layer, content, group))
                content.config.liesOnTheUvs -> addPixels(layer, content.asPixels(layer), group)
                else -> listOf(addFill(layer, content, group))
            }
        }.also { onLayer() }
    }

    private suspend fun addGroup(layer: ImportedLayer, content: LayerContent.Group, group: Int?): Int {
        val id = create(LayerEdit.AddGroup(layer.name, content.passThrough))
        val changed = layer.channels.keys.ifEmpty { Standard.entries.toSet() }
        finish(id, layer, changed, group, if (content.passThrough) PaintBlendMode.PassThrough else layer.blend)
        if (!layer.visible || group in hiddenGroups) hiddenGroups += id
        add(content.layers, id)
        return id
    }

    private suspend fun addFill(layer: ImportedLayer, content: LayerContent.Fill, group: Int?): Int {
        val config = content.config.copy(
            materialPresetName = null,
            materialId = null,
            customValues = customNames.filterKeys { it in layer.channels }.entries
                .mapNotNull { (channel, name) -> content.config.customValues[channel.name]?.let { name to it } }.toMap(),
        )
        val id = create(LayerEdit.Fill(config))
        if (content.maps.isNotEmpty()) {
            paint(id, layer, group) {
                paint.applyEdit(set, LayerEdit.FillPixels(id, fillMaps(content)))
                paint.applyEdit(set, LayerEdit.ConfigureFill(id, config, changeMaps = false))
            }
            for (channel in content.maps.keys.filterNot { it in FILL_MAPS }) skip(layer, channel)
        }
        paint.applyEdit(set, LayerEdit.ConfigureFill(id, config, changeMaps = false))
        paint.fills.change { it + ((set to id) to config) }
        val shown = FILL_VALUES + customNames.keys + content.maps.keys.intersect(FILL_MAPS)
        val changed = layer.channels.keys.filter { it in shown }
        finish(id, layer, changed, group)
        return id
    }

    private suspend fun addPixels(layer: ImportedLayer, content: LayerContent.Pixels, group: Int?): List<Int> {
        val changed = layer.channels.keys.filter { it in content.maps || it !in SHARED_COVERAGE }
        return addPaint(layer, changed, group, isAlike = { channel, owner ->
            owner !in content.maps || content.coverageOf(channel) === content.coverageOf(owner)
        }) { id, channels ->
            // Channels mostly share a coverage, and to load one can take as long as painting all of its strokes.
            for ((coverage, alike) in channels.filter { it in content.maps }.groupBy(content::coverageOf)) {
                val loaded = withContext(Dispatchers.Default) { coverage?.load() }
                for (channel in alike) setPixels(id, channel.pixelChannel(), content.maps.getValue(channel), loaded)
            }
        }
    }

    /** Adds a layer that keeps its strokes. */
    private suspend fun addSteps(layer: ImportedLayer, steps: LayerSteps, group: Int?): List<Int> {
        val painted = steps.channels
        val changed = layer.channels.keys.filter { it in painted || it !in SHARED_COVERAGE }
        return addPaint(layer, changed, group, isAlike = { channel, owner ->
            owner !in painted || steps.coverAlike(channel, owner)
        }) { id, channels ->
            setSteps(id, steps.only(channels), ofMask = false)
        }
    }

    /**
     * Adds a paint layer for [changed] channels. Normals stand with the height in one coverage and the occlusion with the base color,
     * so those that are not painted alike get a layer of their own above it.
     */
    private suspend fun addPaint(
        layer: ImportedLayer,
        changed: List<PaintingChannel>,
        group: Int?,
        isAlike: (PaintingChannel, PaintingChannel) -> Boolean,
        paintChannels: suspend (Int, List<PaintingChannel>) -> Unit,
    ): List<Int> {
        val apart = SHARED_COVERAGE.filter { (channel, owner) -> channel in changed && owner in changed && !isAlike(channel, owner) }.keys
        return (listOf(changed - apart) + apart.map { listOf(it) }).map { channels ->
            val id = create(LayerEdit.Paint)
            paint(id, layer, group) { paintChannels(id, channels) }
            finish(id, layer, channels, group)
            id
        }
    }

    private suspend fun setSteps(id: Int, steps: LayerSteps, ofMask: Boolean) {
        val edit = withContext(Dispatchers.Default) {
            val placed = steps.renamed(customNames).placedOn(canvas)
            LayerEdit.Steps(id, ofMask, pictures = placed.loadPictures()) { placed }
        }
        paint.applyEdit(set, edit)
    }

    private suspend fun create(edit: LayerEdit.Create): Int = checkNotNull(paint.applyEdit(set, edit)) { "The layer could not be added" }

    /** Gives a new layer all that doesn't depend on its kind. */
    private suspend fun finish(
        id: Int,
        layer: ImportedLayer,
        channels: Collection<PaintingChannel>,
        group: Int?,
        blend: PaintBlendMode = layer.blend,
    ) {
        if (layer.name.isNotBlank()) paint.applyEdit(set, LayerEdit.Name(id, layer.name, anchor = false))
        val channelBits = channels.filterIsInstance<Standard>().fold(0) { bits, channel -> bits or (1 shl channel.code) }
        val item = MaterialLayerItem(id, layer.name, "", layer.visible, layer.opacity, blend.code, channelBits)
        paint.applyEdit(set, LayerEdit.Props(item))
        overrideChannels(id, layer, channels)
        val mask = layer.mask
        if (mask?.content is MaskContent.Plain) {
            addMask(id, mask)
        } else if (mask != null) {
            paint(id, layer, group) { addMask(id, mask) }
        }
        if (group != null) paint.applyEdit(set, LayerEdit.MoveToGroup(id, group))
    }

    /** Gives the channels that don't mix as their layer does a blend and opacity of their own. */
    private suspend fun overrideChannels(id: Int, layer: ImportedLayer, channels: Collection<PaintingChannel>) {
        for (channel in channels) {
            val own = layer.channels[channel] ?: continue
            val blend = own.blend ?: layer.blend
            val opacity = own.opacity ?: layer.opacity
            val followsLayer = channel !in OWN_MIX || blend == PaintBlendMode.PassThrough
            if (followsLayer && blend == layer.blend && opacity == layer.opacity) continue
            if (channel is Standard && channel != Standard.Opacity) {
                paint.applyEdit(set, LayerEdit.ChannelOverride(id, channel.code, enabled = true, blend.code, opacity))
            } else {
                notes += PaintingNote(PaintingIssue.Similar, layer.name, channel.toString(), material)
            }
        }
    }

    private suspend fun addMask(id: Int, mask: ImportedMask) {
        when (val content = mask.content) {
            is MaskContent.Pixels -> setPixels(id, PixelChannel.MASK, content.picture, coverage = null)
            is MaskContent.Steps -> setSteps(id, content.steps, ofMask = true)
            is MaskContent.Plain -> {
                if (content.white && mask.effects.isEmpty() && !mask.invert) return
                paint.applyEdit(set, LayerEdit.FillMask(id, content.white))
            }
        }
        if (mask.effects.isNotEmpty()) paint.applyEdit(set, LayerEdit.MaskEffects(id, mask.effects))
        if (mask.invert) paint.applyEdit(set, LayerEdit.InvertMask(id))
    }

    private fun skip(layer: ImportedLayer, channel: PaintingChannel) {
        notes += PaintingNote(PaintingIssue.Skipped, layer.name, channel.toString(), material)
    }

    /** Hands over one picture and lets go of it before the next one is loaded. */
    private suspend fun setPixels(id: Int, channel: PixelChannel, picture: PaintingPicture, coverage: PaintingPixels?) {
        val edit = withContext(Dispatchers.Default) {
            val pixels = picture.load()
            val covered = coverage ?: PLAIN_WHITE.takeIf { canvas.hasTiles }
            if (covered == null) {
                LayerEdit.Pixels(id, channel, pixels.bottomUp(), coverage = null)
            } else {
                val width = if (canvas.hasTiles) canvas.tileSize else maxOf(pixels.width, covered.width)
                val height = if (canvas.hasTiles) canvas.tileSize else maxOf(pixels.height, covered.height)
                fun PaintingPixels.placed() = resizedTo(width, height).bottomUp().inFirstTile(canvas.columns, canvas.rows)
                LayerEdit.Pixels(id, channel, pixels.placed(), covered.placed())
            }
        }
        paint.applyEdit(set, edit)
    }

    private fun PaintingChannel.pixelChannel() = when (this) {
        is Standard -> PixelChannel(code, isSrgb = this == Standard.BaseColor)
        is PaintingChannel.Custom -> PixelChannel(PixelChannel.CUSTOM, name = customNames.getValue(this))
    }

    /** Adds a fill with these [values]. It isn't one of the painting's own layers. */
    suspend fun addValues(name: String, values: Map<PaintingChannel, Float>) {
        val plain = FillLayerConfig()
        val config = plain.copy(
            metallic = values[Standard.Metallic] ?: plain.metallic,
            roughness = values[Standard.Roughness] ?: plain.roughness,
            customValues = values.entries.mapNotNull { (channel, value) -> (channel as? PaintingChannel.Custom)?.name?.to(value) }.toMap(),
        )
        val fill = LayerContent.Fill(config)
        addFill(ImportedLayer(name, fill, channels = values.keys.associateWith { UNCHANGED }), fill, group = null)
    }

    /** The finished channels of the texture set as a layer of their own. */
    suspend fun addMerged(name: String, maps: Map<PaintingChannel, PaintingPicture>, visible: Boolean) {
        val layer = ImportedLayer(name, LayerContent.Pixels(maps), visible, channels = maps.keys.associateWith { UNCHANGED })
        add(listOf(layer))
    }
}

private val UNCHANGED = ChannelBlend()

/** The bit and number of a channel in the kernel. */
private val Standard.code: Int get() = ordinal

/** The channels that ditto3D adds or multiplies to the layers below, whatever the blend of their layer is. */
private val OWN_MIX = setOf(Standard.Emissive, Standard.Occlusion)

/** The channels that take the coverage of another one. */
private val SHARED_COVERAGE = mapOf(Standard.Normal to Standard.Height, Standard.Occlusion to Standard.BaseColor)

/** The channels that a fill has values for. */
private val FILL_VALUES = Standard.entries - setOf(Standard.Normal, Standard.Occlusion)

private val FillLayerConfig.liesOnTheUvs: Boolean
    get() = projection == FillProjectionKind.Uv && tiling == 1f && offsetU == 0f && offsetV == 0f && rotationDeg == 0f &&
        tileEdgeBlend == 0f

/** A fill that covers the UVs once, as pixels. That keeps all of the depth of its pictures, unlike the maps of a fill. */
private fun LayerContent.Fill.asPixels(layer: ImportedLayer): LayerContent.Pixels = LayerContent.Pixels(
    layer.channels.keys.mapNotNull { channel -> (maps[channel] ?: config.valueOf(channel))?.let { channel to it } }.toMap(),
)
