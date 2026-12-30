package com.isycat.ditto3d.core.strokes

import com.isycat.ditto3d.core.STRUCT_WORD
import com.isycat.ditto3d.core.intAt
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PictureDepth
import com.isycat.ditto3d.core.putInt

/** Steps as the kernel takes them, and the pictures that it needs first, in their order. */
class EncodedSteps(val bytes: ByteArray, val pictures: List<StepPicture.New>)

/** Converts steps to and from the bytes that the kernel's `docs/layer-steps.md` describes. */
object LayerStepBytes {
    fun encode(steps: LayerSteps): EncodedSteps {
        val pictures = steps.steps.flatMap { it.content.pictures() }.distinct()
        val writer = StepWriter(pictures)
        writer.steps(steps)
        return EncodedSteps(writer.bytes(), pictures.filterIsInstance<StepPicture.New>())
    }

    fun decode(bytes: ByteArray): LayerSteps = StepReader(bytes).steps()
}

private const val VERSION = 1
private const val NO_PICTURE = -1
private const val CUSTOM_CHANNEL = 8
private const val MASK_CHANNEL = 9

private object ContentCode {
    const val STROKES = 0
    const val PIXELS = 1
    const val KNOWN = 2
    const val PAINTED = 3
}

private object TipCode {
    const val ROUND = 0
    const val SQUARE = 1
    const val PICTURE = 2
}

private object ViewCode {
    const val NONE = 0
    const val PLAIN = 1
    const val MIRRORED = 2
}

private fun StepContent.pictures(): List<StepPicture> = when (this) {
    is StepContent.Strokes -> runs.flatMap { it.pictures() }
    is StepContent.Pixels -> channels.flatMap { listOfNotNull(it.picture, it.coverage) }
    is StepContent.Known, is StepContent.Painted -> emptyList()
}

internal fun StrokeRun.pictures(): List<StepPicture> =
    listOfNotNull((brush.tip as? BrushTip.Picture)?.picture) + paints.mapNotNull { (it.source as? PaintSource.Picture)?.picture }

internal class StepWriter(pictures: List<StepPicture>) {
    private val places = pictures.withIndex().associate { (index, picture) -> picture to index }
    private var out = ByteArray(FIRST_SIZE)
    private var size = 0

    fun bytes(): ByteArray = if (size == out.size) out else out.copyOf(size)

    fun steps(steps: LayerSteps) {
        int(VERSION)
        float(steps.start)
        var staged = 0
        list(places.keys) { picture(it) { staged++ } }
        list(steps.steps, ::step)
    }

    /** Strokes that belong to no layer. The numbers of the [staged] pictures are those that they were given when they were handed over. */
    fun runs(runs: List<StrokeRun>, staged: Map<StepPicture.New, Int>) {
        int(VERSION)
        list(places.keys) { picture(it, staged::getValue) }
        list(runs, ::run)
    }

    private fun room(count: Int) {
        if (size + count > out.size) out = out.copyOf(maxOf(out.size * 2, size + count))
    }

    private fun int(value: Int) {
        room(STRUCT_WORD)
        out.putInt(size, value)
        size += STRUCT_WORD
    }

    private fun flag(value: Boolean) = int(if (value) 1 else 0)
    private fun float(value: Float) = int(value.toRawBits())

    private fun floats(a: Float, b: Float) {
        room(TWO_WORDS)
        out.putInt(size, a.toRawBits())
        out.putInt(size + STRUCT_WORD, b.toRawBits())
        size += TWO_WORDS
    }

    private fun floats(a: Float, b: Float, c: Float) {
        room(THREE_WORDS)
        out.putInt(size, a.toRawBits())
        out.putInt(size + STRUCT_WORD, b.toRawBits())
        out.putInt(size + TWO_WORDS, c.toRawBits())
        size += THREE_WORDS
    }

    private fun floats(a: Float, b: Float, c: Float, d: Float) {
        floats(a, b)
        floats(c, d)
    }

    private fun text(text: String) {
        if (text.isEmpty()) {
            int(0)
            return
        }
        val utf8 = text.encodeToByteArray()
        int(utf8.size)
        room(utf8.size)
        utf8.copyInto(out, size)
        size += utf8.size
    }

    private fun floatArray(values: FloatArray) {
        val bytes = values.size * STRUCT_WORD
        room(bytes)
        var at = size
        for (i in values.indices) {
            out.putInt(at, values[i].toRawBits())
            at += STRUCT_WORD
        }
        size = at
    }

    private fun <T> list(items: Collection<T>, write: (T) -> Unit) {
        int(items.size)
        items.forEach(write)
    }

    private fun picture(picture: StepPicture) = int(places.getValue(picture))

    /** Says what [picture] is. New ones have a [number] in the order in which they are handed over. */
    private fun picture(picture: StepPicture, number: (StepPicture.New) -> Int) {
        when (picture) {
            is StepPicture.New -> with(picture.picture) {
                int(1)
                int(number(picture))
                int(width)
                int(height)
                int(components)
                int(0)
                flag(picture.srgb)
            }
            is StepPicture.Known -> with(picture) {
                int(0)
                int(this.number)
                int(width)
                int(height)
                int(components)
                int(depth.ordinal)
                flag(srgb)
            }
        }
    }

    private fun step(step: LayerStep) {
        val code = when (step.content) {
            is StepContent.Strokes -> ContentCode.STROKES
            is StepContent.Pixels -> ContentCode.PIXELS
            is StepContent.Known -> ContentCode.KNOWN
            is StepContent.Painted -> ContentCode.PAINTED
        }
        int(code)
        int(step.source)
        text(step.name)
        flag(step.visible)
        int(step.blend.ordinal)
        float(step.opacity)
        when (val content = step.content) {
            is StepContent.Strokes -> {
                flag(content.keep)
                list(content.runs, ::run)
            }
            is StepContent.Pixels -> list(content.channels) {
                channel(it.channel)
                picture(it.picture)
                it.coverage?.let(::picture) ?: int(NO_PICTURE)
            }
            is StepContent.Known -> flag(content.isPatch)
            is StepContent.Painted -> painted(content.stroke)
        }
    }

    private fun channel(channel: PaintingChannel?) {
        when (channel) {
            null -> int(MASK_CHANNEL)
            is PaintingChannel.Custom -> int(CUSTOM_CHANNEL)
            is PaintingChannel.Standard -> int(channel.ordinal)
        }
        text((channel as? PaintingChannel.Custom)?.name.orEmpty())
    }

    private fun run(run: StrokeRun) {
        flag(run.erases)
        float(run.opacity)
        brush(run.brush)
        list(run.paints, ::paint)
        list(run.strokes, ::stroke)
    }

    private fun brush(brush: StrokeBrush) {
        when (val tip = brush.tip) {
            is BrushTip.Round -> {
                int(TipCode.ROUND)
                floats(tip.hardness, tip.thinnestRim)
                int(tip.pixels)
            }
            BrushTip.Square -> int(TipCode.SQUARE)
            is BrushTip.Picture -> {
                int(TipCode.PICTURE)
                picture(tip.picture)
                floats(tip.hardness, tip.roundness)
            }
        }
        float(brush.size)
        int(brush.sizeSpace.ordinal)
        int(brush.laying.ordinal)
        floats(brush.flow, brush.spacing, brush.rotation)
        flag(brush.followsPath)
        flag(brush.culling != null)
        float(brush.culling ?: 0f)
        with(brush.pressure) { floats(leastSize, leastFlow) }
        float(brush.depthSlack)
        with(brush.jitter) {
            floats(size, flow, rotation, position)
            flag(nearby)
            flag(alongPath)
        }
    }

    private fun paint(paint: StrokePaint) {
        channel(paint.channel)
        float(paint.opacity)
        when (val source = paint.source) {
            is PaintSource.Color -> {
                int(0)
                floats(source.red, source.green, source.blue)
            }
            is PaintSource.Picture -> {
                int(1)
                picture(source.picture)
                floats(source.gain, source.bias)
            }
        }
    }

    private fun stroke(stroke: BrushStroke) {
        int(stroke.seed)
        val view = stroke.view
        int(
            if (view == null) {
                ViewCode.NONE
            } else if (view.mirror == null) {
                ViewCode.PLAIN
            } else {
                ViewCode.MIRRORED
            },
        )
        if (view != null) {
            floatArray(view.view.numbers)
            floatArray(view.projection.numbers)
            view.mirror?.numbers?.let(::floatArray)
        }
        val points = stroke.points
        int(points.size)
        room(points.size * THREE_WORDS)
        var at = size
        for (i in points.indices) {
            val pt = points[i]
            out.putInt(at, pt.x.toRawBits())
            out.putInt(at + STRUCT_WORD, pt.y.toRawBits())
            out.putInt(at + TWO_WORDS, pt.time.toRawBits())
            at += THREE_WORDS
        }
        size = at
        val pressure = stroke.pressure
        int(pressure.size)
        room(pressure.size * TWO_WORDS)
        at = size
        for (i in pressure.indices) {
            val pr = pressure[i]
            out.putInt(at, pr.time.toRawBits())
            out.putInt(at + STRUCT_WORD, pr.pressure.toRawBits())
            at += TWO_WORDS
        }
        size = at
    }

    private fun painted(stroke: PaintedStroke) = with(stroke) {
        flag(onMask)
        flag(erases)
        flag(hasMaterial)
        int(channels)
        int(dabs)
        floats(radius, strength, hardness)
        color.forEach(::float)
        floats(metallic, roughness, height)
        glow.forEach(::float)
        float(maskValue)
    }

    private companion object {
        const val FIRST_SIZE = 256
        const val TWO_WORDS = STRUCT_WORD * 2
        const val THREE_WORDS = STRUCT_WORD * 3
    }
}

private class StepReader(private val bytes: ByteArray) {
    private var next = 0
    private var pictures = emptyList<StepPicture.Known>()

    fun steps(): LayerSteps {
        check(int() == VERSION) { "The kernel is newer than this program" }
        val start = float()
        pictures = list {
            int()
            StepPicture.Known(int(), int(), int(), int(), PictureDepth.entries[int()], flag())
        }
        return LayerSteps(list(::step), start)
    }

    private fun int(): Int = bytes.intAt(next).also { next += STRUCT_WORD }
    private fun flag(): Boolean = int() != 0
    private fun float(): Float = Float.fromBits(int())
    private fun floats(count: Int): List<Float> = List(count) { float() }
    private fun <T> list(read: () -> T): List<T> = List(int()) { read() }

    private fun text(): String {
        val size = int()
        if (size == 0) return ""
        return bytes.decodeToString(next, next + size).also { next += size }
    }

    private fun picture(): StepPicture = pictures[int()]

    private fun step(): LayerStep {
        val code = int()
        val source = int()
        val name = text()
        val visible = flag()
        val blend = StepBlend.entries[int()]
        val opacity = float()
        val content = when (code) {
            ContentCode.STROKES -> StepContent.Strokes(keep = flag(), runs = list(::run))
            ContentCode.PIXELS -> StepContent.Pixels(
                list {
                    StepPixels(channel(), picture(), int().takeIf { it != NO_PICTURE }?.let(pictures::get))
                },
            )
            ContentCode.PAINTED -> StepContent.Painted(painted())
            else -> StepContent.Known(flag())
        }
        return LayerStep(content, name, visible, blend, opacity, source)
    }

    private fun channel(): PaintingChannel? {
        val code = int()
        val name = text()
        return when (code) {
            MASK_CHANNEL -> null
            CUSTOM_CHANNEL -> PaintingChannel.Custom(name)
            else -> PaintingChannel.Standard.entries[code]
        }
    }

    private fun run(): StrokeRun {
        val erases = flag()
        val opacity = float()
        return StrokeRun(brush(), list(::paint), list(::stroke), opacity, erases)
    }

    private fun brush(): StrokeBrush {
        val tip = when (int()) {
            TipCode.ROUND -> BrushTip.Round(float(), float(), int())
            TipCode.SQUARE -> BrushTip.Square
            else -> BrushTip.Picture(picture(), float(), float())
        }
        val size = float()
        val sizeSpace = SizeSpace.entries[int()]
        val laying = TipLaying.entries[int()]
        val flow = float()
        val spacing = float()
        val rotation = float()
        val followsPath = flag()
        val culls = flag()
        val culling = float().takeIf { culls }
        val pressure = BrushPressure(float(), float())
        val depthSlack = float()
        val jitter = BrushJitter(float(), float(), float(), float(), flag(), flag())
        return StrokeBrush(tip, size, sizeSpace, laying, flow, spacing, rotation, followsPath, culling, pressure, jitter, depthSlack)
    }

    private fun paint(): StrokePaint {
        val channel = channel()
        val opacity = float()
        val source = if (flag()) PaintSource.Picture(picture(), float(), float()) else PaintSource.Color(float(), float(), float())
        return StrokePaint(channel, source, opacity)
    }

    private fun stroke(): BrushStroke {
        val seed = int()
        fun matrix() = Matrix(FloatArray(Matrix.SIZE) { float() })
        val view = when (int()) {
            ViewCode.NONE -> null
            ViewCode.PLAIN -> StrokeView(matrix(), matrix())
            else -> StrokeView(matrix(), matrix(), matrix())
        }
        return BrushStroke(list { PenPoint(float(), float(), float()) }, list { PenPressure(float(), float()) }, view, seed)
    }

    private fun painted(): PaintedStroke {
        val onMask = flag()
        val erases = flag()
        val hasMaterial = flag()
        val channels = int()
        val dabs = int()
        return PaintedStroke(
            onMask = onMask,
            erases = erases,
            hasMaterial = hasMaterial,
            channels = channels,
            radius = float(),
            strength = float(),
            hardness = float(),
            color = floats(count = 4),
            metallic = float(),
            roughness = float(),
            height = float(),
            glow = floats(count = 3),
            maskValue = float(),
            dabs = dabs,
        )
    }
}
