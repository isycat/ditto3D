package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.exchange.binary.UnreadableFileException
import com.isycat.ditto3d.core.exchange.hdf5.Hdf5File
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingPicture
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The classes of the file that the reader knows. */
internal object SppNames {
    const val DOCUMENT = "DataDocument"
    const val GROUP = "DataLayerGroup"
    const val FILL = "DataActionFill"
    const val PAINTING = "DataActionGroup"
    const val LEVELS = "DataActionFilterLevels"
    const val ANCHOR = "DataActionAnchor"
    const val PAINT = "DataActionPaint"
    const val ERASER = "DataActionEraser"
    const val CLONE = "DataActionClone"
    const val SMUDGE = "DataActionSmudge"
    const val FACES = "DataActionDecal"
    const val UNIFORM = "DataSourceUniform"
    const val INSTANCE = "DataLayerInstance"
    const val BITMAP = "DataSourceBitmap"
    const val REFERENCE = "DataSourceReference"
    const val PROCEDURAL = "DataSourceProcedural"

    const val FILTER = "DataActionFilterProcedural"
    const val TIP_ROUND = "shape"

    /** How the file name of the round tip begins in the version with the softer rim. */
    const val TIP_ROUND_SOFT = "1915c4df"
    const val TIP_PICTURE = "brush_maker_photoshop"
}

/** Whether something for the channels [types] concerns the channel [bit]. Masks have no channels, and ask with null. */
internal fun concerns(types: Long?, bit: Long?): Boolean = bit == null || types == null || types and bit != 0L

/** Whether a step changes [channel], or a mask if that is null. */
internal fun SppObject.changes(channel: SppChannel?): Boolean = concerns(long("channelTypes")?.takeIf { it != 0L }, channel?.bit)

/** Something in a project that refers to a file stored inside of it. */
internal class SppReference private constructor(
    /** The name that the artist knows it by. */
    val name: String,
    /** Null if the project has no copy of it. */
    val path: String?,
) {
    companion object {
        private val fileName = Regex("[0-9A-Za-z_.-]+")

        fun of(address: String?): SppReference? {
            if (address.isNullOrEmpty()) return null
            val name = address.substringBefore('?').substringAfterLast('/')
            val file = address.substringAfter("version=", "").substringBefore('&')
            return SppReference(name, if (fileName.matches(file) && file.trim('.').isNotEmpty()) "resources/$file" else null)
        }
    }
}

/** The texture that is painted for one [material] slot of the model. */
internal class SppTexture(val material: Int, val width: Int, val height: Int)

/** What a texture set is painted on and with: the model, the slot, and the files in the project. */
internal class SppWorkplace(
    val file: Hdf5File,
    val surface: SppSurface?,
    texture: SppTexture,
    private val finished: Map<Long, SppFinishedChannel>,
    val anchors: SppAnchors,
    val guesses: SppGuesses = SppGuesses(),
    private val workshop: SppWorkshop = SppWorkshop(),
    /** Paints strokes faster, but isn't there in the browser. */
    val kernel: SppKernel? = null,
) {
    /** What everything that is painted here shares, as long as nothing else is painted in the same workshop. */
    val tools: SppTools get() = workshop.toolsFor(this)
    val pictures: SppPictures get() = workshop.pictures

    val material: Int = texture.material
    val width: Int = texture.width
    val height: Int = texture.height
    val modelCenter: Vec3 get() = surface?.triangles?.modelCenter ?: Vec3.ZERO
    val modelRadius: Float get() = surface?.triangles?.modelRadius ?: 1f

    private val averages = HashMap<Long, FloatArray>()
    private val readable = HashMap<String, Boolean>()
    private val lock = Mutex()
    private var latest = SppRendered(null)

    /** Whether the project has the picture at [path]. Only its beginning is looked at, as unpacking it takes long. */
    suspend fun canRead(path: String): Boolean = readable.getOrPut(path) {
        try {
            file.read(path, SppImageForm.LONGEST)?.let { SppImageForm.read(it) } != null
        } catch (_: UnreadableFileException) {
            false
        }
    }

    /** For each pixel the one that it shows. Between the UV islands, that is another one. */
    fun gapSources(): IntArray = tools.stamper?.gaps?.sources ?: IntArray(width * height) { it }

    /**
     * Fills in the guesses for what the project only names in its [layers], as far as the finished channels of those in [channels] tell.
     */
    suspend fun guess(layers: List<SppObject>, channels: List<SppChannel>, everyLayer: Map<Long, SppObject>) {
        val told = channels.filter { it.hasLevels && it.target != PaintingChannel.Standard.Normal && it.bit in finished }
        if (told.isEmpty()) return
        val small = sizeWithin(SppEstimate.SIZE)
        val comparison = compare(small, told, everyLayer)
        SppEstimate(comparison).make(layers)
        val patterns = SppPatterns(comparison, layers)
        val large = sizeWithin(SppPatterns.SIZE)
        if (patterns.find() && large.width > small.width) patterns.refine(finishedAt(large, told), large.width, large.height)
    }

    /** Whether [layers] leave much of the surface without color where the finished one has some. */
    suspend fun isMuchBare(layers: List<SppObject>, channels: List<SppChannel>, everyLayer: Map<Long, SppObject>): Boolean {
        val color = channels.firstOrNull { it.target == PaintingChannel.Standard.BaseColor && it.bit in finished } ?: return false
        return compare(sizeWithin(SppEstimate.SIZE), listOf(color), everyLayer).bareShare(layers, color) > MUCH_BARE
    }

    private suspend fun compare(size: SppTexture, channels: List<SppChannel>, everyLayer: Map<Long, SppObject>) = SppComparison(
        SppWorkplace(file, surface, size, finished, anchors, guesses, SppWorkshop(pictures), kernel),
        finishedAt(size, channels),
        everyLayer,
    )

    private fun sizeWithin(most: Int): SppTexture {
        val scale = maxOf(1, maxOf(width, height) / most)
        return SppTexture(material, maxOf(1, width / scale), maxOf(1, height / scale))
    }

    private suspend fun finishedAt(size: SppTexture, channels: List<SppChannel>): Map<SppChannel, FloatArray> =
        channels.associateWith { finished.getValue(it.bit).shrunk(size.width, size.height) }

    /** What stands in for a material that can't be drawn: how the finished channel looks on average. */
    suspend fun average(channel: SppChannel): FloatArray = averages.getOrPut(channel.bit) {
        averageOf(finished[channel.bit]) ?: FloatArray(channel.target.components)
    }

    private suspend fun averageOf(channel: SppFinishedChannel?): FloatArray? = try {
        channel?.average()
    } catch (_: UnreadableFileException) {
        null
    }

    /**
     * One rendering at a time. The channels of a layer are painted together as far as the memory allows, and kept until another layer is
     * asked for.
     */
    suspend fun <T : Any> render(rendering: SppRendering, channel: SppChannel?, get: (SppRendered) -> T?): T = lock.withLock {
        if (latest.rendering !== rendering) latest = SppRendered(rendering)
        get(latest) ?: withContext(Dispatchers.Default) {
            latest.values.clear()
            val canvases = paint(rendering, together(rendering, channel))
            for ((painted, canvas) in canvases) {
                latest.values[painted] = canvas.valuePixels(painted)
                if (painted == rendering.coverageOf(painted)) latest.coverages.getOrPut(painted) { canvas.coveragePixels() }
            }
            checkNotNull(get(latest))
        }
    }

    private suspend fun paint(rendering: SppRendering, channels: List<SppChannel?>): Map<SppChannel?, SppCanvas> {
        var isDone = false
        try {
            return SppPainter(this, rendering, channels).paint().also { isDone = true }
        } finally {
            if (!isDone) workshop.throwAway()
        }
    }

    /** The channel that is asked for, and those after it for which there is room. */
    private fun together(rendering: SppRendering, channel: SppChannel?): List<SppChannel?> {
        val from = rendering.channels.indexOf(channel)
        var room = MAX_FLOATS / (width.toLong() * height)
        return rendering.channels.drop(from).takeWhile {
            // The values and the coverage, for the layer and for the strokes on their way into it.
            room -= 2 * (componentsOf(it) + 1)
            it == channel || room >= 0
        }
    }

    private companion object {
        /** 384 MB. */
        const val MAX_FLOATS = 96L * 1024 * 1024
        const val MUCH_BARE = 0.25f
    }
}

/** What has been painted of a layer or mask so far. The values make room for those of other channels, and the coverage stays. */
internal class SppRendered(val rendering: SppRendering?) {
    val values = HashMap<SppChannel?, PaintingPixels>()
    val coverages = HashMap<SppChannel?, PaintingPixels>()
}

/** Whether levels change it. In heights and directions, black isn't the end of the scale. */
internal val SppChannel?.hasLevels: Boolean get() = this == null || reading == SppReading.Color || reading == SppReading.Gray

/** A mask has a single gray. */
internal fun componentsOf(channel: SppChannel?): Int = channel?.target?.components ?: 1

/**
 * The steps [actions] of a layer as they come out for its [channels], or as a mask if the only channel is null. A mask starts out as
 * [start]. With [isCoveredAlike], all channels are painted in the same places.
 */
internal class SppRendering(
    val actions: List<SppObject>,
    val channels: List<SppChannel?>,
    val start: Float? = null,
    private val isCoveredAlike: Boolean = true,
) {
    /** The channel whose coverage counts for [channel]. */
    fun coverageOf(channel: SppChannel?): SppChannel? = if (isCoveredAlike) channels.first() else channel
}

internal class SppPaintedValues(private val place: SppWorkplace, private val rendering: SppRendering, private val channel: SppChannel?) :
    PaintingPicture {
    override val width: Int get() = place.width
    override val height: Int get() = place.height
    override val components: Int get() = componentsOf(channel)

    override suspend fun load(): PaintingPixels = place.render(rendering, channel) { it.values[channel] }
}

internal class SppPaintedCoverage(private val place: SppWorkplace, private val rendering: SppRendering, channel: SppChannel?) :
    PaintingPicture {
    private val channel = rendering.coverageOf(channel)
    override val width: Int get() = place.width
    override val height: Int get() = place.height
    override val components: Int get() = 1

    override suspend fun load(): PaintingPixels = place.render(rendering, channel) { it.coverages[channel] }
}

private suspend fun SppCanvas.coveragePixels(): PaintingPixels =
    paintTexture(width, height, 1, PictureDepth.Bits16) { pixel, _ -> coverage[pixel] }

private suspend fun SppCanvas.valuePixels(channel: SppChannel?): PaintingPixels =
    paintTexture(width, height, components, channel?.depth ?: PictureDepth.Bits16) { pixel, component ->
        val value = values[pixel * components + component]
        channel?.toTarget(value, component) ?: value
    }

/** Carries out the steps of a layer for some of its channels, or those of a mask. */
internal class SppPainter(
    private val place: SppWorkplace,
    private val rendering: SppRendering,
    private val channels: List<SppChannel?>,
    /** The anchors whose steps are being painted, so that none waits for itself. */
    private val open: Set<Long> = emptySet(),
    private val tools: SppTools = place.tools,
) {
    private val sources = tools.sources
    private val stamper: SppStamper? get() = tools.stamper

    suspend fun paint(): Map<SppChannel?, SppCanvas> {
        val canvases = emptyCanvases()
        if (rendering.start != null) canvases.values.forEach { it.fill(rendering.start) }
        for (action in rendering.actions) {
            currentCoroutineContext().ensureActive()
            if (action.flag("enabled") == false) continue
            val changed = canvases.filterKeys { action.changes(it) }
            when (action.className) {
                SppNames.FILL -> changed.forEach { (channel, canvas) -> fill(canvas, action, channel) }
                SppNames.PAINTING -> paintStrokes(changed, action.child("subStack")?.children("items").orEmpty(), action)
                SppNames.FACES -> paintStrokes(changed, listOf(action), action)
                SppNames.FILTER -> filter(changed, action)
                SppNames.LEVELS -> changed.filterKeys { it.hasLevels }.values.forEach { it.adjust(SppLevels(action.child("levels"))) }
            }
        }
        return canvases
    }

    private suspend fun filter(canvases: Map<SppChannel?, SppCanvas>, action: SppObject) {
        val filter = SppFilter.of(action) ?: return
        for ((channel, canvas) in canvases) {
            val blending = SppBlending.of(action, channel?.bit)
            if (!blending.isOff) canvas.apply(filter, channel?.reading == SppReading.Color, blending.opacity)
        }
    }

    private fun emptyCanvases(): Map<SppChannel?, SppCanvas> =
        channels.associateWith { SppCanvas(place.width, place.height, componentsOf(it), isMask = it == null) }

    private suspend fun fill(canvas: SppCanvas, action: SppObject, channel: SppChannel?) {
        val blending = SppBlending.of(action, channel?.bit).onItsOwn(channel?.bit)
        val source = action.children("sources").firstOrNull { concerns(it.long("channelTypes"), channel?.bit) }
        if (blending.isOff || (canvas.isMask && fillPattern(canvas, source, blending))) return
        val anchored = place.anchors.find(source, channel)?.takeIf { it.anchor.number !in open }
        if (source != null && anchored != null) return fill(canvas, anchored, blending.opacity * opacityOf(source), blending.mode)
        val paint = sources.fillPaint(action, channel) ?: return
        val amount = blending.opacity * paint.opacity
        when (paint) {
            is SppPaint.Plain -> for (pixel in canvas.coverage.indices) canvas.paint(pixel, amount, blending.mode) { paint.value[it] }
            is SppPaint.Picture -> {
                val sampler = SppSampler(paint.picture, paint.reading, canvas.components)
                val projection = SppProjection.of(action, sampler, canvas.components)
                if (projection == null) {
                    fill(canvas, sampler, SppPlacement(action), amount, blending.mode)
                } else {
                    project(canvas, projection, amount, blending.mode)
                }
            }
        }
    }

    /** Fills a mask with the pattern that was worked out for [source], if there is one. */
    private fun fillPattern(canvas: SppCanvas, source: SppObject?, blending: SppBlending): Boolean {
        if (source == null) return false
        place.guesses.fills += source
        val pattern = place.guesses.findPattern(source) ?: return false
        val amount = blending.opacity * opacityOf(source)
        pattern.eachPixelOf(canvas.width, canvas.height) { pixel, strength -> canvas.paint(pixel, amount, blending.mode) { strength } }
        return true
    }

    /** Takes what the steps below an anchor look like. */
    private suspend fun fill(canvas: SppCanvas, from: SppAnchored, amount: Float, mode: SppBlend) {
        val steps = SppRendering(from.anchor.actions, listOf(from.read), from.anchor.start)
        val found = SppPainter(place, steps, steps.channels, open + from.anchor.number, tools).paint().getValue(from.read)
        for (pixel in canvas.coverage.indices) {
            canvas.paint(pixel, amount * found.coverage[pixel], mode) { from.value(found, pixel, it, canvas.components) }
        }
    }

    private fun project(canvas: SppCanvas, projection: SppProjection, amount: Float, mode: SppBlend) {
        val stamper = stamper ?: return
        val projected = SppCanvas(canvas.width, canvas.height, canvas.components)
        stamper.eachPlace { pixel, at, normal, detail ->
            projection.sample(at, normal, detail)
            projected.paint(pixel, projection.alpha) { projection.color[it] }
        }
        projected.fill(stamper.gaps)
        canvas.paint(projected, amount, mode)
    }

    private fun fill(canvas: SppCanvas, sampler: SppSampler, placement: SppPlacement, amount: Float, mode: SppBlend) {
        val width = place.width
        val height = place.height
        val invW = 1f / width
        val invH = 1f / height
        val wide = placement.wide(invW, invH)
        val high = placement.high(invW, invH)
        val stepU = placement.duPerU * invW
        val stepV = placement.dvPerU * invW
        val baseFromU = HALF * invW
        for (y in 0 until height) {
            val fromV = 1f - (y + HALF) * invH
            val rowU0 = placement.u(baseFromU, fromV)
            val rowV0 = placement.v(baseFromU, fromV)
            val rowBase = y * width
            for (x in 0 until width) {
                val u = rowU0 + x * stepU
                val v = rowV0 + x * stepV
                if (!placement.shows(u, v)) continue
                sampler.sampleArea(u, v, wide, high)
                canvas.paint(rowBase + x, amount * sampler.alpha, mode) { sampler.color[it] }
            }
        }
    }

    /** The strokes have canvases of their own, so that an eraser only takes away what they painted. */
    private suspend fun paintStrokes(canvases: Map<SppChannel?, SppCanvas>, steps: List<SppObject>, group: SppObject) {
        val stamper = stamper ?: return
        val strokes = canvases.mapValues { (_, canvas) -> SppCanvas(canvas.width, canvas.height, canvas.components) }
        val queue = tools.strokeQueue() ?: return
        for (action in steps) {
            if (action.flag("enabled") == false) continue
            if (action.className == SppNames.PAINT || action.className == SppNames.ERASER) {
                val targets = targetsOf(action, strokes)
                if (targets.isNotEmpty()) queue.add(SppStrokeJob(action, targets))
            } else {
                queue.finish()
                move(stamper, action, strokes)
            }
        }
        queue.finish()
        for ((channel, painted) in strokes) {
            painted.fill(stamper.gaps)
            canvases.getValue(channel).paint(painted, SppBlending.of(group, channel?.bit).opacity, SppBlend.Normal)
        }
    }

    private suspend fun targetsOf(action: SppObject, into: Map<SppChannel?, SppCanvas>): List<SppStrokeTarget> =
        if (action.className == SppNames.ERASER) {
            into.filterKeys { action.changes(it) }.map { (channel, canvas) -> SppStrokeTarget(channel, canvas, paint = null) }
        } else {
            into.mapNotNull { (channel, canvas) -> sources.strokePaint(action, channel)?.let { SppStrokeTarget(channel, canvas, it) } }
        }

    /** Carries out the steps that have to know what is painted already, or that fill faces. */
    private suspend fun move(stamper: SppStamper, action: SppObject, into: Map<SppChannel?, SppCanvas>) {
        when (action.className) {
            SppNames.FACES -> into[null]?.let { fillFaces(stamper, action, it) }
            SppNames.CLONE -> SppCloner(place, tools).paint(action, into.filterKeys { action.changes(it) }.values)
            SppNames.SMUDGE -> into.filterKeys { action.changes(it) }.values.let { canvases ->
                tools.kernelSmudges()?.smudge(action, canvases, stamper.gaps) ?: SppSmudger(place, tools).paint(action, canvases)
            }
        }
    }

    private fun fillFaces(stamper: SppStamper, action: SppObject, mask: SppCanvas) {
        val surface = place.surface ?: return
        for (fill in SppFaceFill.allOf(action)) {
            stamper.eachPixelOf(fill.facesOf(surface)) { pixel -> mask.paint(pixel, 1f) { fill.color[0] } }
        }
    }

    private companion object {
        const val HALF = 0.5f
    }
}

internal fun opacityOf(from: SppObject): Float = (from.float("opacity") ?: 1f).let { if (it.isFinite()) it.coerceIn(0f, 1f) else 1f }

/** The shape of the brush of a painting step. */
internal val SppObject.tipSource: SppObject? get() = children("sourceTransparent").firstOrNull()

/** Whether the stroke was painted on the model, and not on the flat texture. */
internal val SppObject.isInView: Boolean get() = (int("viewType") ?: 1) == 1

internal val SppObject.graphName: String
    get() = SppReference.of(child("procedural")?.text("urlToSbsRes"))?.name.orEmpty()

internal val SppObject.isPictureTip: Boolean get() = graphName == SppNames.TIP_PICTURE

/** A number that was set on a procedural source. */
internal fun SppObject.tweak(name: String): Float? =
    child("procedural")?.children("tweaks")?.firstOrNull { it.text("identifier") == name }?.let {
        it.float("value")
            ?: it.int("value")?.toFloat()
            ?: it.flag("value")?.let { on -> if (on) 1f else 0f }
    }

/** How a layer or a step is mixed with what is below, in one channel. */
internal class SppBlending(val code: Int, val opacity: Float) {
    /** Whether the layer leaves the channel as it is. */
    val isOff: Boolean get() = code == OFF

    /** For the steps inside of a layer or mask. */
    val mode: SppBlend = SppBlend.of(code) ?: SppBlend.Normal

    /** Whether a step is mixed as in the file. */
    val isStepKnown: Boolean get() = SppBlend.of(code) != null || code == PASS_THROUGH

    /** For a whole layer. */
    val layerMode: PaintBlendMode get() = layers[code] ?: PaintBlendMode.Normal

    /** Whether ditto3D mixes a whole layer in the same way. */
    val isLayerKnown: Boolean get() = code in layers && code !in similar

    /** Only a group can let through what is inside. Everything else is then mixed as usual. */
    fun onItsOwn(bit: Long?): SppBlending = if (code == PASS_THROUGH) SppBlending(usual(bit), opacity) else this

    companion object {
        const val PASS_THROUGH = 25
        private const val OFF = 0
        private const val REPLACE = 1
        private const val NORMAL = 2
        private const val MULTIPLY = 4
        private const val ADD = 10
        private const val NORMAL_DETAIL = 27
        private const val HEIGHT_BIT = 0x2L
        private const val NORMAL_BIT = 0x400000L

        /** What ditto3D calls the same but works out in another way. */
        private val similar = (19..22) + listOf(12, 26)

        private val layers = mapOf(
            REPLACE to PaintBlendMode.Normal,
            NORMAL to PaintBlendMode.Normal,
            3 to PaintBlendMode.Darken,
            MULTIPLY to PaintBlendMode.Multiply,
            5 to PaintBlendMode.ColorBurn,
            7 to PaintBlendMode.Lighten,
            8 to PaintBlendMode.Screen,
            9 to PaintBlendMode.ColorDodge,
            ADD to PaintBlendMode.Add,
            11 to PaintBlendMode.Overlay,
            12 to PaintBlendMode.SoftLight,
            13 to PaintBlendMode.HardLight,
            14 to PaintBlendMode.VividLight,
            15 to PaintBlendMode.LinearLight,
            16 to PaintBlendMode.PinLight,
            17 to PaintBlendMode.Difference,
            18 to PaintBlendMode.Exclusion,
            19 to PaintBlendMode.Hue,
            20 to PaintBlendMode.Saturation,
            21 to PaintBlendMode.Color,
            22 to PaintBlendMode.Luminosity,
            23 to PaintBlendMode.Divide,
            PASS_THROUGH to PaintBlendMode.PassThrough,
            26 to PaintBlendMode.NormalCombine,
            NORMAL_DETAIL to PaintBlendMode.NormalCombine,
            29 to PaintBlendMode.Subtract,
            31 to PaintBlendMode.LinearLight,
        )

        /** Only what differs from the usual is in the file. */
        fun find(from: SppObject, bit: Long?): SppBlending? {
            val found = from.children("perChannelBlending").firstOrNull { concerns(it.long("channelTypes"), bit) } ?: return null
            return SppBlending(found.int("blendingMode") ?: usual(bit), opacityOf(found))
        }

        fun of(from: SppObject, bit: Long?): SppBlending = find(from, bit) ?: SppBlending(usual(bit), 1f)

        private fun usual(bit: Long?): Int = when (bit) {
            HEIGHT_BIT -> ADD
            NORMAL_BIT -> NORMAL_DETAIL
            else -> NORMAL
        }
    }
}

/** Where a fill puts its picture on the texture: moved, turned around the middle, and scaled. */
internal class SppPlacement(fill: SppObject) {
    private val from = fill.child("uvTransformation")?.takeIf { fill.int("projection") != FILL }
    private val scale = pair("scaleFactors") ?: floatArrayOf(1f, 1f)
    private val move = pair("translation") ?: floatArrayOf(0f, 0f)
    private val angle = from?.float("rotation")?.takeIf { it.isFinite() } ?: 0f
    private val cos = cos(angle)
    private val sin = sin(angle)
    private val wrap = fill.int("uvSamplingWrap") ?: WRAP_BOTH

    private fun pair(field: String): FloatArray? = from?.floats(field)?.takeIf { it.size == 2 && it.all(Float::isFinite) }

    val duPerU: Float = cos * scale[0]
    val dvPerU: Float = -sin * scale[1]

    fun u(u: Float, v: Float): Float = ((u - PIVOT - move[0]) * cos + (v - PIVOT - move[1]) * sin) * scale[0] + PIVOT

    fun v(u: Float, v: Float): Float = ((v - PIVOT - move[1]) * cos - (u - PIVOT - move[0]) * sin) * scale[1] + PIVOT

    /** How much of the picture's width something shows that is [wide] and [high] before the picture is placed. */
    fun wide(wide: Float, high: Float): Float = (abs(cos) * wide + abs(sin) * high) * abs(scale[0])

    fun high(wide: Float, high: Float): Float = (abs(sin) * wide + abs(cos) * high) * abs(scale[1])

    /** Outside of the picture there is only something if it repeats in that direction. */
    fun shows(u: Float, v: Float): Boolean = (u in 0f..1f || wrap and WRAP_ACROSS != 0) && (v in 0f..1f || wrap and WRAP_DOWN != 0)

    companion object {
        private const val PIVOT = 0.5f
        private const val LAST_KNOWN = 4
        private const val FILL = 6
        private const val WRAP_ACROSS = 1
        private const val WRAP_DOWN = 2
        private const val WRAP_BOTH = 3

        /** Whether the way in which [fill] lays its picture on the model is the same here. */
        fun isKnown(fill: SppObject): Boolean = (fill.int("projection") ?: 0).let { it in 0..LAST_KNOWN || it == FILL } &&
            (fill.child("uvTransformation")?.int("scaleMode") ?: fill.int("scaleMode") ?: 0) == 0
    }
}

/** What the numbers of a picture mean, which depends on the channel that it is for. */
internal enum class SppReading {
    /** In sRGB, unless they have fractions. */
    Color,

    /** All colors count alike, as they are stored. */
    Gray,

    /** Whole numbers have the surface as it is in their middle. */
    Height,

    /** As they are. */
    Vector,
}
