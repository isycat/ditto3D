package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.painting.PaintingPicture
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import com.isycat.ditto3d.core.strokes.BrushJitter
import com.isycat.ditto3d.core.strokes.BrushPressure
import com.isycat.ditto3d.core.strokes.BrushStroke
import com.isycat.ditto3d.core.strokes.BrushTip
import com.isycat.ditto3d.core.strokes.Matrix
import com.isycat.ditto3d.core.strokes.PenPoint
import com.isycat.ditto3d.core.strokes.PenPressure
import com.isycat.ditto3d.core.strokes.SizeSpace
import com.isycat.ditto3d.core.strokes.StepPicture
import com.isycat.ditto3d.core.strokes.StrokeBrush
import com.isycat.ditto3d.core.strokes.StrokeView
import com.isycat.ditto3d.core.strokes.TipLaying

/** Writes brushes and strokes in ditto3D's own form, for a model in its own place and size. It gives the same picture for the same thing. */
internal class SppStrokeForms(private val center: Vec3, private val radius: Float) {
    private val tips = HashMap<SppTip, BrushTip>()
    private val pictures = HashMap<Triple<RawPicture, Boolean, Boolean>, StepPicture>()

    /** How much the pictures take that were given out. */
    var pictureBytes = 0L
        private set

    fun picture(picture: RawPicture, isFlipped: Boolean, isColor: Boolean): StepPicture =
        pictures.getOrPut(Triple(picture, isFlipped, isColor)) {
            pictureBytes += picture.bytes.size
            StepPicture.New(SppStampedPicture(picture, isFlipped), isColor && picture.isWhole)
        }

    fun brush(brush: SppBrush) = StrokeBrush(
        tip = tips.getOrPut(brush.tip) { tipOf(brush.tip) },
        size = if (brush.sizeSpace == SppSizeSpace.Model) brush.size * radius else brush.size,
        sizeSpace = when (brush.sizeSpace) {
            SppSizeSpace.View -> SizeSpace.View
            SppSizeSpace.Model -> SizeSpace.Model
            SppSizeSpace.Texture -> SizeSpace.Texture
        },
        laying = when (brush.laying) {
            SppLaying.Camera -> TipLaying.View
            SppLaying.Tangent -> TipLaying.Tangent
            SppLaying.Texture -> TipLaying.Texture
            SppLaying.Wrapped -> TipLaying.Wrapped
        },
        flow = brush.flow,
        spacing = brush.spacing,
        rotation = brush.rotation,
        followsPath = brush.followsPath,
        culling = brush.cullingAngle,
        pressure = BrushPressure(brush.leastSize, brush.leastFlow),
        jitter = BrushJitter(
            size = brush.sizeJitter,
            flow = brush.flowJitter,
            rotation = brush.rotationJitter,
            position = brush.positionJitter,
            nearby = brush.jittersNearby,
            alongPath = brush.jittersAlongPath,
        ),
        depthSlack = SppStamper.SLACK_ON_MODEL * radius,
    )

    private fun tipOf(tip: SppTip): BrushTip = when (tip) {
        is SppTip.Round -> BrushTip.Round(tip.hardness, tip.thinnestRim, tip.size)
        is SppTip.Square -> BrushTip.Square
        // The hardness is in the values already.
        is SppTip.Picture -> BrushTip.Picture(
            StepPicture.New(
                paintPixels(tip.width, tip.height, 1, PictureDepth.Bits16) { pixel, _ -> tip.values[pixel] }
                    .also { pictureBytes += it.bytes.size },
            ),
            hardness = 0f,
            tip.roundness,
        )
    }

    /** Null if it can't be painted. */
    fun stroke(stroke: SppObject): BrushStroke? {
        val points = pathOf(stroke).map { PenPoint(it.x, it.y, it.time) }
        val view = if (stroke.isInView) viewOf(stroke) ?: return null else null
        if (points.isEmpty()) return null
        val pressure = SppPressure(stroke.structures("pressure")).moments.map { (time, value) -> PenPressure(time, value.coerceIn(0f, 1f)) }
        return BrushStroke(points, pressure, view, stroke.int("randomSeed") ?: 0)
    }

    /** The strokes were painted on the model as the project keeps it, and here they lie on the one in its own place and size. */
    private fun viewOf(stroke: SppObject): StrokeView? {
        val view = stroke.floats("viewMatrix")?.takeIf { it.isMatrix } ?: return null
        val projection = stroke.floats("projectionMatrix")?.takeIf { it.isMatrix } ?: return null
        val copy = stroke.floats("duplicateMatrix")?.takeIf { it.isMatrix && (stroke.int("duplicateCount") ?: 0) > 0 }
        val from = floatArrayOf(center.x, center.y, center.z)

        /** Where the middle of the model gets to, for a matrix that moves places on it by its last numbers. */
        fun moved(matrix: FloatArray, axis: Int) =
            radius * matrix[LAST_ROW + axis] - (0 until AXES).fold(0f) { sum, i -> sum + from[i] * matrix[i * ROW + axis] }

        return StrokeView(
            view = Matrix(view.copyOf().also { for (axis in 0 until AXES) it[LAST_ROW + axis] = moved(view, axis) }),
            // The planes of the view are as much further away as the model is larger.
            projection = Matrix(FloatArray(projection.size) { projection[it] * if (it < LAST_ROW) 1f else radius }),
            mirror = copy?.let { mirror ->
                Matrix(mirror.copyOf().also { for (axis in 0 until AXES) it[LAST_ROW + axis] = moved(mirror, axis) + from[axis] })
            },
        )
    }

    private val FloatArray.isMatrix: Boolean get() = size == Matrix.SIZE && all { it.isFinite() }

    private companion object {
        const val ROW = 4
        const val AXES = 3
        const val LAST_ROW = 12
    }
}

/** A picture that is stamped, from the top down. With [isFlipped], a normal map that has green down gets it up. */
private class SppStampedPicture(private val picture: RawPicture, private val isFlipped: Boolean) : PaintingPicture {
    override val width: Int get() = picture.width
    override val height: Int get() = picture.height
    override val components: Int get() = picture.components

    override suspend fun load(): PaintingPixels {
        val depth = when (picture.samples) {
            Samples.Bits8 -> PictureDepth.Bits8
            Samples.Bits16 -> PictureDepth.Bits16
            Samples.Half, Samples.Float32 -> PictureDepth.Float32
        }
        return paintTexture(width, height, components, depth) { pixel, component ->
            val value = picture.value(picture.pixel(pixel % width, pixel / width), component)
            if (isFlipped && component == 1 && components > 2) 1f - value else value
        }
    }
}
