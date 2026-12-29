package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.resizedTo
import com.isycat.ditto3d.core.strokes.BrushTip
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.core.strokes.StepPicture
import com.isycat.ditto3d.core.strokes.StepPixels
import com.isycat.ditto3d.core.strokes.StrokePaint

/** The channels that something in these steps paints. */
internal val LayerSteps.channels: Set<PaintingChannel>
    get() = footprints().flatMapTo(LinkedHashSet()) { it.keys }

/** Whether two channels are painted in the same places, and as strongly. */
internal fun LayerSteps.coverAlike(one: PaintingChannel, other: PaintingChannel): Boolean = footprints().all { it[one] == it[other] }

/** What each run of strokes and each picture step covers in its channels, in a form that is equal where the coverage is. */
private fun LayerSteps.footprints(): List<Map<PaintingChannel, Any>> = steps.flatMap { step ->
    when (val content = step.content) {
        is StepContent.Strokes -> content.runs.map { run -> run.paints.mapNotNull { it.channel?.to(it.footprint) }.toMap() }
        is StepContent.Pixels -> listOf(content.channels.mapNotNull { it.channel?.to(it.footprint) }.toMap())
        is StepContent.Known, is StepContent.Painted -> emptyList()
    }
}

private val StrokePaint.footprint: Any get() = opacity to (source as? PaintSource.Picture)?.picture?.takeIf { it.hasOpacity }
private val StepPixels.footprint: Any get() = coverage to picture.takeIf { it.hasOpacity }

/** Pictures with an even number of components have their opacity last. */
private val StepPicture.hasOpacity: Boolean
    get() = this is StepPicture.New && picture.components % 2 == 0

/** These steps with only what they do to [kept]. */
internal fun LayerSteps.only(kept: Collection<PaintingChannel>): LayerSteps = copy(
    steps = steps.mapNotNull { step ->
        val content = when (val all = step.content) {
            is StepContent.Strokes -> all.copy(
                runs = all.runs.mapNotNull { run ->
                    val paints = run.paints.filter { it.channel in kept }
                    // An eraser without paints takes away from all channels, so one that has lost its paints has to go.
                    if (paints.isEmpty() && run.paints.isNotEmpty()) null else run.copy(paints = paints)
                },
            ).takeIf { it.runs.isNotEmpty() }
            is StepContent.Pixels -> StepContent.Pixels(all.channels.filter { it.channel in kept }).takeIf { it.channels.isNotEmpty() }
            is StepContent.Known, is StepContent.Painted -> all
        }
        content?.let { step.copy(content = it) }
    },
)

/** These steps with the project's names for the custom channels. */
internal fun LayerSteps.renamed(names: Map<PaintingChannel.Custom, String>): LayerSteps {
    fun PaintingChannel?.renamed() = if (this is PaintingChannel.Custom) copy(name = names.getValue(this)) else this
    return copy(
        steps = steps.map { step ->
            val content = when (val content = step.content) {
                is StepContent.Strokes -> content.copy(
                    runs = content.runs.map { run -> run.copy(paints = run.paints.map { it.copy(channel = it.channel.renamed()) }) },
                )
                is StepContent.Pixels -> StepContent.Pixels(content.channels.map { it.copy(channel = it.channel.renamed()) })
                is StepContent.Known, is StepContent.Painted -> content
            }
            step.copy(content = content)
        },
    )
}

/** These steps with their finished pixels in the first of the UV tiles that [canvas] has. */
internal suspend fun LayerSteps.placedOn(canvas: PaintingCanvas): LayerSteps {
    if (!canvas.hasTiles) return this
    return copy(
        steps = steps.map { step ->
            val pixels = step.content as? StepContent.Pixels ?: return@map step
            step.copy(content = StepContent.Pixels(pixels.channels.map { it.placedOn(canvas) }))
        },
    )
}

private suspend fun StepPixels.placedOn(canvas: PaintingCanvas) = copy(
    picture = picture.placedOn(canvas),
    coverage = (coverage ?: StepPicture.New(PLAIN_WHITE)).placedOn(canvas),
)

private suspend fun StepPicture.placedOn(canvas: PaintingCanvas): StepPicture = when (this) {
    is StepPicture.Known -> this
    is StepPicture.New -> StepPicture.New(
        picture.load().resizedTo(canvas.tileSize, canvas.tileSize).topDownInFirstTile(canvas.columns, canvas.rows),
        srgb,
    )
}

/** This picture in the first of the UV tiles of [canvas], from the bottom up. */
internal fun PaintingPixels.placedOn(canvas: PaintingCanvas): PaintingPixels =
    resizedTo(canvas.tileSize, canvas.tileSize).bottomUpInFirstTile(canvas.columns, canvas.rows)

/** The pixels of every picture that isn't loaded yet. */
internal suspend fun LayerSteps.loadPictures(): Map<StepPicture.New, PaintingPixels> =
    steps.flatMap { it.content.pictures }.filterIsInstance<StepPicture.New>().distinct()
        .filter { it.picture !is PaintingPixels }.associateWith { it.picture.load() }

private val StepContent.pictures: List<StepPicture>
    get() = when (this) {
        is StepContent.Strokes -> runs.flatMap { run ->
            listOfNotNull((run.brush.tip as? BrushTip.Picture)?.picture) +
                run.paints.mapNotNull { (it.source as? PaintSource.Picture)?.picture }
        }
        is StepContent.Pixels -> channels.flatMap { listOfNotNull(it.picture, it.coverage) }
        is StepContent.Known, is StepContent.Painted -> emptyList()
    }
