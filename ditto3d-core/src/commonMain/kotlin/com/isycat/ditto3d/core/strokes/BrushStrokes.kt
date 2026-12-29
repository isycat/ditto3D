package com.isycat.ditto3d.core.strokes

import com.isycat.ditto3d.core.painting.PaintingChannel

/** How a tip lies on the model. */
enum class TipLaying {
    /** Flat to the view. */
    View,

    /** Flat on the surface at its middle. */
    Tangent,

    /** Flat on the texture. */
    Texture,

    /** Along the surface as it bends. */
    Wrapped,
}

/** What the size of a brush is measured by. */
enum class SizeSpace {
    /** A part of the height of the view. */
    View,

    /** A length on the model. */
    Model,

    /** A part of the side of the texture. */
    Texture,
}

/** The shape of a stamp. Hardness goes from 0 for a soft edge to 1. */
sealed interface BrushTip {
    /** A disc that fades towards its edge within at least [thinnestRim]. It is read from a picture with [pixels] a side, which shows at its rim. */
    data class Round(val hardness: Float, val thinnestRim: Float = DEFAULT_THINNEST_RIM, val pixels: Int = DEFAULT_PIXELS) : BrushTip

    /** The whole square, as for stamping a picture. */
    data object Square : BrushTip

    /** Paints where [picture] is bright. A [roundness] below 1 squeezes its height. */
    data class Picture(val picture: StepPicture, val hardness: Float = 1f, val roundness: Float = 1f) : BrushTip

    companion object {
        const val DEFAULT_THINNEST_RIM = 1e-4f
        const val DEFAULT_PIXELS = 1024
    }
}

data class StrokeBrush(
    val tip: BrushTip,
    /** From edge to edge, in the measure that [sizeSpace] says. */
    val size: Float,
    val sizeSpace: SizeSpace = SizeSpace.Model,
    val laying: TipLaying = TipLaying.Wrapped,
    /** How strongly one stamp paints, from 0 to 1. */
    val flow: Float = 1f,
    /** The way from one stamp to the next, as a part of the first one's size. */
    val spacing: Float = 0.1f,
    /** In radians. */
    val rotation: Float = 0f,
    /** Whether the top of the tip points ahead on the path. */
    val followsPath: Boolean = false,
    /** The angle in radians around which the brush stops to paint surfaces that face away from it, or null if it paints all. */
    val culling: Float? = null,
    val pressure: BrushPressure = BrushPressure(),
    val jitter: BrushJitter = BrushJitter(),
    /**
     * How much less deep than they are places count, as a length on the model. It is taken 0.375 times, and once more where the surface
     * faces the stamp, less by the cosine where it turns away.
     */
    val depthSlack: Float = 0f,
)

data class BrushPressure(
    /** The part of the size that is left without any pressure. */
    val leastSize: Float = 1f,
    /** The part of the flow that is left without any pressure. */
    val leastFlow: Float = 1f,
)

/** How far each stamp strays by chance. The same seed of a stroke gives the same stamps each time. */
data class BrushJitter(
    val size: Float = 0f,
    val flow: Float = 0f,
    /** In radians. */
    val rotation: Float = 0f,
    val position: Float = 0f,
    /** Whether most stamps stay near the path and a few go far, instead of all distances being as likely. */
    val nearby: Boolean = false,
    /** Whether stamps also move ahead and back on the path, not only to its sides. */
    val alongPath: Boolean = false,
)

/** What strokes paint into one [channel] of a layer. It is null for a mask. */
data class StrokePaint(val channel: PaintingChannel?, val source: PaintSource, val opacity: Float = 1f)

sealed interface PaintSource {
    /** In linear light. Channels with a single number take [red]. */
    data class Color(val red: Float, val green: Float = red, val blue: Float = red) : PaintSource

    /** Each stamp shows the whole picture upright. Its numbers are multiplied by [gain] before [bias] is added. */
    data class Picture(val picture: StepPicture, val gain: Float = 1f, val bias: Float = 0f) : PaintSource
}

/** Sixteen numbers for row vectors: a point is multiplied from the left, and the last four numbers move it. */
class Matrix(val numbers: FloatArray) {
    init {
        require(numbers.size == SIZE) { "A matrix has ${numbers.size} numbers" }
    }

    override fun equals(other: Any?) = other is Matrix && numbers.contentEquals(other.numbers)
    override fun hashCode() = numbers.contentHashCode()

    companion object {
        const val SIZE = 16
    }
}

/** The view that a stroke was painted in, for places in the coordinates of the mesh. */
data class StrokeView(
    val view: Matrix,
    val projection: Matrix,
    /** Moves the model before it is looked at, for the other half of a stroke with symmetry. */
    val mirror: Matrix? = null,
)

/** Where the pen was, both from 0 to 1 with [y] going up. */
data class PenPoint(val x: Float, val y: Float, val time: Float)

/** How hard the pen was pressed, from 0 to 1. */
data class PenPressure(val time: Float, val pressure: Float)

data class BrushStroke(
    val points: List<PenPoint>,
    /** Without any, the pen was pressed fully. */
    val pressure: List<PenPressure> = emptyList(),
    /** Null for a stroke on the flat texture. */
    val view: StrokeView? = null,
    val seed: Int = 0,
)

/** Strokes with the same brush and paint. */
data class StrokeRun(
    val brush: StrokeBrush,
    val paints: List<StrokePaint>,
    val strokes: List<BrushStroke>,
    val opacity: Float = 1f,
    /** Takes away what its step has painted so far, in the channels of [paints], or in all of them without any. */
    val erases: Boolean = false,
)
