package com.isycat.ditto3d.core.strokes

import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingPicture
import com.isycat.ditto3d.core.painting.PictureDepth

/**
 * How a paint layer or a mask was painted, from the bottom up. The kernel paints it again whenever it changes, and always the same.
 * See `docs/brush-strokes.md`.
 */
data class LayerSteps(
    val steps: List<LayerStep>,
    /** What a mask shows before its first step. A layer starts empty. */
    val start: Float = 0f,
)

data class LayerStep(
    val content: StepContent,
    val name: String = "",
    val visible: Boolean = true,
    val blend: StepBlend = StepBlend.Normal,
    val opacity: Float = 1f,
    /** Its place in the steps that the kernel holds, or [NEW]. */
    val source: Int = NEW,
) {
    companion object {
        const val NEW = -1
    }
}

sealed interface StepContent {
    /** Strokes that are mixed with each other first, so that an eraser takes away only from the same step. */
    data class Strokes(
        val runs: List<StrokeRun>,
        /** False makes pixels of them, which can't be changed later. */
        val keep: Boolean = true,
    ) : StepContent

    data class Pixels(val channels: List<StepPixels>) : StepContent

    /** What a step of the kernel holds that it doesn't show here: finished pixels, or with [isPatch] what a tool such as smudge left. */
    data class Known(val isPatch: Boolean = false) : StepContent

    /** A stroke that was painted here in ditto3D. */
    data class Painted(val stroke: PaintedStroke) : StepContent
}

/** Finished pixels for one [channel] of a layer, or for a mask if it is null. */
data class StepPixels(
    val channel: PaintingChannel?,
    val picture: StepPicture,
    /** How much of each texel is painted, in one component. Null means all of it. */
    val coverage: StepPicture? = null,
)

/** What can be changed about a stroke that was painted here. The first four only tell about it. */
data class PaintedStroke(
    val onMask: Boolean,
    val erases: Boolean,
    /** Whether it shows a material, which takes the place of the color and the values. */
    val hasMaterial: Boolean,
    /** The bits of the channels, as in a layer's own channels. */
    val channels: Int,
    val radius: Float,
    val strength: Float,
    val hardness: Float,
    /** In linear light, with the opacity last. */
    val color: List<Float>,
    val metallic: Float,
    val roughness: Float,
    val height: Float,
    val glow: List<Float>,
    /** What it paints on a mask. */
    val maskValue: Float,
    val dabs: Int = 0,
)

/** A picture of a brush, a paint or a step. Pictures with 2 or 4 components have their opacity last. */
sealed interface StepPicture {
    /** One that the kernel doesn't have yet. With [srgb] its colors are not in linear light. */
    data class New(val picture: PaintingPicture, val srgb: Boolean = false) : StepPicture

    /** The kernel's picture with this [number]. */
    data class Known(val number: Int, val width: Int, val height: Int, val components: Int, val depth: PictureDepth, val srgb: Boolean) :
        StepPicture
}

/** How a step is mixed with those below it, with colors in linear light. In the kernel's order. */
enum class StepBlend {
    Normal,
    Darken,
    Multiply,
    ColorBurn,
    LinearBurn,
    Lighten,
    Screen,
    ColorDodge,
    Add,
    Overlay,
    SoftLight,
    HardLight,
    VividLight,
    LinearLight,
    PinLight,
    Difference,
    Exclusion,
    Divide,
    InverseDivide,
    Subtract,
    InverseSubtract,
    SignedAdd,
}
