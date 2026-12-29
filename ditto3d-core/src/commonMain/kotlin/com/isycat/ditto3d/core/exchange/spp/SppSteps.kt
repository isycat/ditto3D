package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.strokes.BrushStroke
import com.isycat.ditto3d.core.strokes.LayerStep
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.StepBlend
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.core.strokes.StepPicture
import com.isycat.ditto3d.core.strokes.StepPixels
import com.isycat.ditto3d.core.strokes.StrokePaint
import com.isycat.ditto3d.core.strokes.StrokeRun

/** The [steps] of a layer or mask, and whether some of it can differ from the original. */
internal class SppReadSteps(val steps: LayerSteps, val canDiffer: Boolean)

/** Turns the steps of layers and masks into ditto3D's own, in which strokes stay strokes. */
internal class SppSteps(private val place: SppWorkplace) {
    private val tools = place.tools
    private val sources = tools.sources
    private val forms = SppStrokeForms(place.modelCenter, place.modelRadius)

    /**
     * The steps [actions] of a layer in its [channels], or of a mask that begins as [start] if the only channel is null. Everything up to
     * the last step that ditto3D can't repeat comes as finished pixels. Null if that leaves no strokes.
     */
    suspend fun read(actions: List<SppObject>, channels: List<SppChannel?>, start: Float? = null): SppReadSteps? {
        if (place.surface == null) return null
        val lastFixed = actions.indexOfLast { isFixed(it, channels) }
        val firstPainted = (lastFixed + 1..actions.lastIndex).firstOrNull { actions[it].className == SppNames.PAINTING } ?: return null
        val steps = ArrayList<LayerStep>()
        val below = actions.take(firstPainted).filter { it.className in drawing }
        if (below.isNotEmpty()) steps += LayerStep(pixels(SppRendering(below, channels, start, isCoveredAlike = false)))
        for (action in actions.drop(firstPainted)) {
            val changed = channels.filter { action.changes(it) }
            when (action.className) {
                SppNames.FILL -> steps += fill(action, changed)
                SppNames.PAINTING -> steps += strokes(action, changed)
            }
        }
        if (steps.none { it.content is StepContent.Strokes }) return null
        val canDiffer = below.any { it.hasStrokes } || steps.any { (it.content as? StepContent.Strokes)?.keep == false }
        return SppReadSteps(LayerSteps(steps, start ?: 0f), canDiffer)
    }

    /** Whether ditto3D can't do what [action] does to the steps below it. */
    private fun isFixed(action: SppObject, channels: List<SppChannel?>): Boolean = when (action.className) {
        SppNames.FILTER -> SppFilter.of(action) != null
        SppNames.LEVELS -> channels.any { action.changes(it) && it.hasLevels }
        // Filled faces become pixels beside the strokes, unless they have to be mixed with those first.
        // What moves paint needs the pixels that it is taken from.
        SppNames.PAINTING -> action.strokeSteps.let { steps ->
            steps.any { it.className in moving } || (
                steps.any { it.className == SppNames.FACES } && channels.all { it == null } &&
                    (steps.any { it.className == SppNames.ERASER } || SppBlending.of(action, null).opacity < 1f)
                )
        }
        // Where ditto3D counts a channel in another way, only plain mixing gives the same.
        SppNames.FILL -> channels.any { channel ->
            val blending = SppBlending.of(action, channel?.bit).onItsOwn(channel?.bit)
            channel != null && action.changes(channel) && channel.isCountedDifferently && !blending.isOff &&
                blending.mode != SppBlend.Normal && blending.mode != SppBlend.Replace
        }
        else -> false
    }

    private fun pixels(rendering: SppRendering) = StepContent.Pixels(
        rendering.channels.map { channel ->
            StepPixels(
                channel?.target,
                StepPicture.New(SppPaintedValues(place, rendering, channel), srgb = channel?.target == Standard.BaseColor),
                StepPicture.New(SppPaintedCoverage(place, rendering, channel)),
            )
        },
    )

    /** A fill can be mixed in another way in each channel, and a step can't. */
    private fun fill(action: SppObject, channels: List<SppChannel?>): List<LayerStep> = channels
        .groupBy { channel -> SppBlending.of(action, channel?.bit).onItsOwn(channel?.bit).takeIf { !it.isOff }?.mode }
        .mapNotNull { (mode, alike) ->
            mode?.let { LayerStep(pixels(SppRendering(listOf(action), alike, isCoveredAlike = false)), blend = blends.getValue(it)) }
        }

    private suspend fun strokes(group: SppObject, channels: List<SppChannel?>): List<LayerStep> = channels
        .groupBy { SppBlending.of(group, it?.bit).opacity }
        .flatMap { (opacity, alike) ->
            val steps = group.strokeSteps
            if (alike.all { it == null } && steps.any { it.className == SppNames.FACES }) return@flatMap withFaces(steps)
            val runs = steps.mapNotNull { run(it, alike) }
            // Where nothing has to stay together, those that can be repeated exactly are kept apart from the others.
            val isOne = opacity < 1f || runs.any { it.first.erases }
            val parts = if (isOne) listOfNotNull(runs.takeIf { it.isNotEmpty() }) else runs.alike()
            parts.map { part ->
                LayerStep(StepContent.Strokes(part.map { it.first }, keep = part.all { it.second }), opacity = opacity)
            }
        }

    /** The steps of a mask, with those that fill faces as pixels between the strokes. */
    private suspend fun withFaces(steps: List<SppObject>): List<LayerStep> {
        val found = ArrayList<LayerStep>()
        val runs = ArrayList<Pair<StrokeRun, Boolean>>()

        fun addRuns() {
            runs.alike().mapTo(found) { part -> LayerStep(StepContent.Strokes(part.map { it.first }, keep = part.all { it.second })) }
            runs.clear()
        }
        for (step in steps) {
            if (step.className == SppNames.FACES) {
                addRuns()
                found += LayerStep(pixels(SppRendering(listOf(step), listOf(null), isCoveredAlike = false)))
            } else {
                run(step, listOf(null))?.let { runs += it }
            }
        }
        addRuns()
        return found
    }

    private val SppObject.strokeSteps: List<SppObject>
        get() = child("subStack")?.children("items").orEmpty().filter { it.flag("enabled") != false }

    /** Cuts the list where strokes that can be repeated exactly are followed by others, or the other way round. */
    private fun List<Pair<StrokeRun, Boolean>>.alike(): List<List<Pair<StrokeRun, Boolean>>> {
        val parts = ArrayList<MutableList<Pair<StrokeRun, Boolean>>>()
        for (run in this) {
            if (parts.lastOrNull()?.last()?.second == run.second) parts.last() += run else parts += mutableListOf(run)
        }
        return parts
    }

    /** The strokes of a step, and whether they come out just like in the other program. */
    private suspend fun run(action: SppObject, channels: List<SppChannel?>): Pair<StrokeRun, Boolean>? {
        val erases = action.className == SppNames.ERASER
        if (!erases && action.className != SppNames.PAINT) return null
        val found = if (erases) {
            emptyList()
        } else {
            channels.mapNotNull { channel ->
                sources.strokePaint(action, channel)?.let { channel to it }
            }
        }
        val paints = if (erases) {
            channels.filter { action.changes(it) }.map { StrokePaint(it?.target, PaintSource.Color(0f)) }
        } else {
            found.map { (channel, paint) -> paintOf(paint, channel) }
        }
        val tip = sources.tip(action.tipSource)
        val brush = SppBrush(action.child("brush"), tip)
        val strokes = if (paints.isEmpty()) emptyList() else strokesOf(action, brush)
        if (strokes.isEmpty()) return null
        val isExact =
            !brush.isRandom && (tip as? SppTip.Picture)?.isOwn != true && found.none { (it.second as? SppPaint.Picture)?.isOwn == true }
        return StrokeRun(forms.brush(brush), paints, strokes, opacityOf(action), erases) to isExact
    }

    private fun strokesOf(action: SppObject, brush: SppBrush): List<BrushStroke> {
        val surface = place.surface ?: return emptyList()
        return action.children("strokes").filter { tools.groundsOf(it, surface, brush).isNotEmpty() }.mapNotNull(forms::stroke)
    }

    private fun paintOf(paint: SppPaint, channel: SppChannel?): StrokePaint {
        // Colors stay in linear light, and other values are counted as ditto3D does.
        fun target(value: Float, component: Int) =
            if (channel == null || channel.target == Standard.BaseColor) value else channel.toTarget(value, component)

        val source = when (paint) {
            is SppPaint.Plain -> {
                val numbers = List(paint.value.size) { target(paint.value[it], it) }
                if (numbers.size < 3) PaintSource.Color(numbers[0]) else PaintSource.Color(numbers[0], numbers[1], numbers[2])
            }
            is SppPaint.Picture -> {
                val isFlipped = channel?.target == Standard.Normal && target(1f, component = 1) == 0f
                // A height has its middle at a half here, as it has in pictures of whole numbers.
                val isDoneAlready = paint.reading == SppReading.Vector || (paint.reading == SppReading.Height && paint.picture.isWhole)
                val bias = if (isDoneAlready) 0f else target(0f, component = 0)
                val gain = if (isDoneAlready) 1f else target(1f, component = 0) - bias
                PaintSource.Picture(forms.picture(paint.picture, isFlipped, paint.reading == SppReading.Color), gain, bias)
            }
        }
        return StrokePaint(channel?.target, source, paint.opacity)
    }

    private companion object {
        val moving = setOf(SppNames.CLONE, SppNames.SMUDGE)
        val drawing = setOf(SppNames.FILL, SppNames.PAINTING, SppNames.FILTER, SppNames.LEVELS)

        val blends = mapOf(
            SppBlend.Normal to StepBlend.Normal,
            SppBlend.Replace to StepBlend.Normal,
            SppBlend.Darken to StepBlend.Darken,
            SppBlend.Multiply to StepBlend.Multiply,
            SppBlend.ColorBurn to StepBlend.ColorBurn,
            SppBlend.LinearBurn to StepBlend.LinearBurn,
            SppBlend.Lighten to StepBlend.Lighten,
            SppBlend.Screen to StepBlend.Screen,
            SppBlend.ColorDodge to StepBlend.ColorDodge,
            SppBlend.Add to StepBlend.Add,
            SppBlend.Overlay to StepBlend.Overlay,
            SppBlend.SoftLight to StepBlend.SoftLight,
            SppBlend.HardLight to StepBlend.HardLight,
            SppBlend.VividLight to StepBlend.VividLight,
            SppBlend.LinearLight to StepBlend.LinearLight,
            SppBlend.PinLight to StepBlend.PinLight,
            SppBlend.Difference to StepBlend.Difference,
            SppBlend.Exclusion to StepBlend.Exclusion,
            SppBlend.Divide to StepBlend.Divide,
            SppBlend.InverseDivide to StepBlend.InverseDivide,
            SppBlend.Subtract to StepBlend.Subtract,
            SppBlend.InverseSubtract to StepBlend.InverseSubtract,
            SppBlend.SignedAdd to StepBlend.SignedAdd,
        )
    }
}
