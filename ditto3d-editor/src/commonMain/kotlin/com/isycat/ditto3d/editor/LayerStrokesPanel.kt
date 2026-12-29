package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.Looking
import com.isycat.compose.ditto.Option
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.strokes.BrushTip
import com.isycat.ditto3d.core.strokes.LayerStep
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.PaintedStroke
import com.isycat.ditto3d.core.strokes.SizeSpace
import com.isycat.ditto3d.core.strokes.StepBlend
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.core.strokes.StrokeBrush
import com.isycat.ditto3d.core.strokes.StrokeRun
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.delay
import kotlin.math.PI

private const val AT_FIRST = 20
private const val MORE = 100
private const val REST_MS = 150L
private const val LEAST_STRENGTH = 0.05
private const val MAX_SPACING = 2.0
private const val HALF_TURN_DEGREES = 180.0
private const val HALF = 0.5f

/** A size can be dragged to this many times what it was, and to as small a part of it. */
private const val SIZE_REACH = 50.0

/** What can be dragged about strokes. The edits of one drag are one undo step. */
private enum class Dragged { StepOpacity, Opacity, Size, Hardness, Flow, Spacing, Rotation }

/** The strokes that made a layer, or its mask, the last one on top. The picked one unfolds its settings, and dragging puts them in order. */
@Composable
internal fun LayerStrokeRows(doc: Ditto3dDocument, layer: MaterialLayerItem, ofMask: Boolean) {
    val set = doc.activePaintSet ?: return
    val owner = StepsOwner(set, layer.id, ofMask)
    val shownSteps = doc.paint.shownSteps
    LaunchedEffect(owner, doc.textureRevision, shownSteps.revision) {
        // Painting changes the textures all the time, and only what is left when it rests is of interest.
        if (shownSteps.of(owner) != null) delay(REST_MS)
        while (doc.paint.strokeOpen) delay(REST_MS)
        shownSteps.read(owner)
    }
    val steps = shownSteps.of(owner)?.steps.orEmpty()
    if (steps.isNotEmpty()) StepList(doc, owner, steps)
}

@Composable
private fun StepList(doc: Ditto3dDocument, owner: StepsOwner, steps: List<LayerStep>) {
    var picked by remember(owner) { mutableStateOf<Int?>(null) }
    var count by remember(owner) { mutableIntStateOf(AT_FIRST) }
    RowsCaption(if (owner.ofMask) Ditto3dStrings.strokesMask() else Ditto3dStrings.paintStrokes()) {
        if (steps.size > count) {
            IconButton(DittoIcons.KeyboardArrowDown, Ditto3dStrings.strokesMore(), { count += MORE }, size = IconSize.Small)
        }
    }
    Looking(picked in steps.indices, { picked = null }) {
        ItemList(
            items = steps.indices.reversed().take(count).map { index ->
                val step = steps[index]
                ListItem(
                    index,
                    step.shownName(index),
                    value = step.strokeCount(),
                    picture = step.color()?.let { color -> { MaterialSwatch(null, color, Modifier.size(Ditto.sizes.smallIcon)) } },
                    on = step.visible,
                    settings = { StepSettings(doc, owner, index, step) },
                )
            },
            picked = picked,
            onPick = { picked = it },
            onSwitch = { index, on -> doc.paint.changeStep(owner, index) { it.copy(visible = on) } },
            onRemove = { index ->
                picked = null
                doc.paint.removeStep(owner, index)
            },
            onMove = { index, to ->
                val order = droppedOrder(steps.size, index, to)
                picked = picked?.let(order::indexOf)
                doc.paint.orderSteps(owner, order)
            },
        )
    }
}

private fun LayerStep.shownName(index: Int): String {
    val content = content
    val number = index + 1
    return when {
        name.isNotBlank() -> name
        content is StepContent.Strokes -> Ditto3dStrings.strokesGroup(number)
        content is StepContent.Painted && content.stroke.erases -> Ditto3dStrings.strokesEraser(number)
        content is StepContent.Painted -> Ditto3dStrings.strokesPainted(number)
        content is StepContent.Known && content.isPatch -> Ditto3dStrings.strokesPatch()
        else -> Ditto3dStrings.strokesPixels()
    }
}

private fun LayerStep.strokeCount(): String = (content as? StepContent.Strokes)?.runs?.sumOf { it.strokes.size }?.toString().orEmpty()

/** The color that the step paints, if it paints one. */
private fun LayerStep.color(): Color? = when (val content = content) {
    is StepContent.Strokes -> content.runs.firstNotNullOfOrNull { run ->
        run.paints.firstOrNull { it.channel == PaintingChannel.Standard.BaseColor && !run.erases }?.source as? PaintSource.Color
    }?.let { shownColor(it.red, it.green, it.blue) }
    is StepContent.Painted -> content.stroke.takeIf {
        it.showsColor(StandardChannel.BaseColor)
    }?.color?.let { (r, g, b) -> shownColor(r, g, b) }
    else -> null
}

/** Whether a stroke paints a value of its own into [channel]. */
private fun PaintedStroke.showsColor(channel: StandardChannel) = !onMask && !erases && !hasMaterial && channels and channel.bit != 0

@Composable
private fun StepSettings(doc: Ditto3dDocument, owner: StepsOwner, index: Int, step: LayerStep) {
    val change = { drag: Any?, edit: (LayerStep) -> LayerStep -> doc.paint.changeStep(owner, index, drag, edit) }
    val content = step.content
    // A stroke of the paint brush goes straight onto what is below it.
    if (content !is StepContent.Painted && !(content is StepContent.Known && content.isPatch)) {
        SelectRow(Ditto3dStrings.paintBlendMode(), STEP_BLENDS, step.blend, { mode -> change(null) { it.copy(blend = mode) } })
    }
    ShareRow(Ditto3dStrings.paintOpacity(), "", step.opacity, onDone = doc.paint::finishSettingDrag) { value ->
        change(Dragged.StepOpacity) { it.copy(opacity = value) }
    }
    when (content) {
        is StepContent.Strokes -> RunSettings(doc, content.runs, change)
        is StepContent.Painted -> PaintedSettings(doc, content.stroke) { drag, edit ->
            change(drag) { now ->
                (now.content as? StepContent.Painted)?.let { now.copy(content = StepContent.Painted(edit(it.stroke))) }
                    ?: now
            }
        }
        else -> Unit
    }
}

private val STEP_BLENDS by lazy {
    val starts = setOf(StepBlend.Darken, StepBlend.Lighten, StepBlend.Overlay, StepBlend.Difference)
    StepBlend.entries.map { Option(it, it.label(), line = it in starts) }
}

private fun StepBlend.label(): String = when (this) {
    StepBlend.LinearBurn -> Ditto3dStrings.strokesBlendLinearBurn()
    StepBlend.InverseDivide -> Ditto3dStrings.strokesBlendInverseDivide()
    StepBlend.InverseSubtract -> Ditto3dStrings.strokesBlendInverseSubtract()
    StepBlend.SignedAdd -> Ditto3dStrings.strokesBlendSignedAdd()
    else -> PaintBlendMode.valueOf(name).label
}

/** The brushes and paints of a group of strokes, for one brush or for all of them at once. */
@Composable
private fun RunSettings(doc: Ditto3dDocument, runs: List<StrokeRun>, change: (Any?, (LayerStep) -> LayerStep) -> Unit) {
    var chosen by remember(runs.size) { mutableStateOf<Int?>(null) }
    val run = runs.getOrNull(chosen ?: 0) ?: return
    val edit = { drag: Any?, edit: (StrokeRun) -> StrokeRun -> change(drag) { it.withRuns(chosen, edit) } }
    val done = doc.paint::finishSettingDrag
    if (runs.size > 1) {
        val all = listOf(Option<Int?>(null, Ditto3dStrings.strokesAllBrushes()))
        val each = runs.indices.map { Option<Int?>(it, Ditto3dStrings.strokesBrush(it + 1, runs[it].strokes.size)) }
        SelectRow(Ditto3dStrings.paintBrush(), all + each, chosen, { chosen = it }, Ditto3dStrings.strokesBrushTip())
        ShareRow(Ditto3dStrings.strokesOpacity(), "", run.opacity, onDone = done) { value ->
            edit(Dragged.Opacity) { it.copy(opacity = value) }
        }
    }
    key(chosen) { BrushSettings(doc, run.brush, done) { drag, change -> edit(drag) { it.copy(brush = change(it.brush)) } } }
    if (run.erases) return
    for (paint in run.paints) {
        val color = paint.source as? PaintSource.Color ?: continue
        PaintSettings(paint.channel, color, done) { drag, next ->
            edit(drag) { now ->
                val paints = now.paints.map {
                    if (it.channel == paint.channel &&
                        it.source is PaintSource.Color
                    ) {
                        it.copy(source = next)
                    } else {
                        it
                    }
                }
                now.copy(paints = paints)
            }
        }
    }
}

@Composable
private fun BrushSettings(doc: Ditto3dDocument, brush: StrokeBrush, done: () -> Unit, change: (Any, (StrokeBrush) -> StrokeBrush) -> Unit) {
    val shown = if (brush.sizeSpace == SizeSpace.Model) doc.lengths() else Shown.Percent
    // Brushes of other sizes keep how much larger or smaller they are.
    SizeRow(Ditto3dStrings.strokesSize(), brush.size, shown, done) { size ->
        val factor = size / brush.size
        change(Dragged.Size) { it.copy(size = it.size * factor) }
    }
    val tip = brush.tip
    val hardness = (tip as? BrushTip.Round)?.hardness ?: (tip as? BrushTip.Picture)?.hardness
    if (hardness != null) {
        ShareRow(Ditto3dStrings.paintHardness(), "", hardness, onDone = done) { value ->
            change(Dragged.Hardness) { it.copy(tip = it.tip.withHardness(value)) }
        }
    }
    ShareRow(Ditto3dStrings.brushFlow(), "", brush.flow, onDone = done) { value -> change(Dragged.Flow) { it.copy(flow = value) } }
    ShareRow(Ditto3dStrings.brushSpacing(), "", brush.spacing, LEAST_SPACING..MAX_SPACING, done) { value ->
        change(Dragged.Spacing) { it.copy(spacing = value) }
    }
    if (tip !is BrushTip.Round) {
        AmountRow(Ditto3dStrings.paintAngle(), "", brush.rotation, -PI..PI, RADIANS, done) { value ->
            change(Dragged.Rotation) { it.copy(rotation = value) }
        }
    }
}

private const val LEAST_SPACING = 0.01
private val RADIANS = Shown(Shown.Degrees.measure, scale = HALF_TURN_DEGREES / PI, decimals = 0)

private fun BrushTip.withHardness(hardness: Float): BrushTip = when (this) {
    is BrushTip.Round -> copy(hardness = hardness)
    is BrushTip.Picture -> copy(hardness = hardness)
    BrushTip.Square -> this
}

@Composable
private fun SizeRow(name: String, size: Float, shown: Shown, done: () -> Unit, onChange: (Float) -> Unit) {
    var middle by remember { mutableStateOf(size.toDouble()) }
    val finish = {
        middle = size.toDouble()
        done()
    }
    AmountRow(name, "", size, middle / SIZE_REACH..middle * SIZE_REACH, shown, finish, logarithmic = true, onChange = onChange)
}

@Composable
private fun PaintSettings(
    channel: PaintingChannel?,
    color: PaintSource.Color,
    done: () -> Unit,
    change: (Any?, PaintSource.Color) -> Unit,
) {
    val drag = channel ?: Unit
    when (channel) {
        PaintingChannel.Standard.BaseColor -> ColorRow(Ditto3dStrings.channelBaseColor(), "", color.red, color.green, color.blue) {
                r,
                g,
                b,
            ->
            change(drag, PaintSource.Color(r, g, b))
        }
        PaintingChannel.Standard.Emissive -> GlowRows(color.red, color.green, color.blue, done) { r, g, b ->
            change(drag, PaintSource.Color(r, g, b))
        }
        PaintingChannel.Standard.Height -> ShareRow(Ditto3dStrings.channelHeight(), "", color.red / HALF - 1f, -1.0..1.0, done) {
            change(drag, PaintSource.Color((it + 1f) * HALF))
        }
        PaintingChannel.Standard.Normal -> Unit
        else -> if (channel == null || channel.components == 1) {
            ShareRow(channel.valueName(), "", color.red, onDone = done) { change(drag, PaintSource.Color(it)) }
        }
    }
}

private fun PaintingChannel?.valueName(): String = when (this) {
    null -> Ditto3dStrings.strokesMaskValue()
    PaintingChannel.Standard.Roughness -> Ditto3dStrings.channelRoughness()
    PaintingChannel.Standard.Metallic -> Ditto3dStrings.channelMetallic()
    PaintingChannel.Standard.Occlusion -> Ditto3dStrings.channelAo()
    PaintingChannel.Standard.Opacity -> Ditto3dStrings.strokesSurfaceOpacity()
    is PaintingChannel.Custom -> name
    is PaintingChannel.Standard -> name
}

/** A color that shines, and how strongly. */
@Composable
private fun GlowRows(red: Float, green: Float, blue: Float, done: () -> Unit, change: (Float, Float, Float) -> Unit) {
    val strength = maxOf(red, green, blue)
    val (r, g, b) = if (strength > 0f) listOf(red, green, blue).map { it / strength } else listOf(1f, 1f, 1f)
    ColorRow(Ditto3dStrings.channelEmissive(), "", r, g, b) { nextR, nextG, nextB ->
        val now = if (strength > 0f) strength else 1f
        change(nextR * now, nextG * now, nextB * now)
    }
    AmountRow(Ditto3dStrings.paintGlow(), "", strength, 0.0..MAX_GLOW, Shown.plain(), done) { change(r * it, g * it, b * it) }
}

/** What can be changed about a stroke that was painted here. */
@Composable
private fun PaintedSettings(doc: Ditto3dDocument, stroke: PaintedStroke, change: (Any?, (PaintedStroke) -> PaintedStroke) -> Unit) {
    val done = doc.paint::finishSettingDrag
    SizeRow(Ditto3dStrings.brushRadius(), stroke.radius, doc.lengths(), done) { value -> change(Dragged.Size) { it.copy(radius = value) } }
    ShareRow(Ditto3dStrings.brushStrength(), "", stroke.strength, LEAST_STRENGTH..1.0, done) { value ->
        change(Dragged.Flow) { it.copy(strength = value) }
    }
    ShareRow(Ditto3dStrings.paintHardness(), "", stroke.hardness, onDone = done) { value ->
        change(Dragged.Hardness) { it.copy(hardness = value) }
    }
    if (stroke.onMask) {
        ShareRow(Ditto3dStrings.strokesMaskValue(), "", stroke.maskValue, onDone = done) { value ->
            change(Unit) { it.copy(maskValue = value) }
        }
    }
    for (channel in StandardChannel.entries.filter(stroke::showsColor)) {
        PaintedValue(channel, stroke, done) { edit ->
            change(channel, edit)
        }
    }
}

@Composable
private fun PaintedValue(
    channel: StandardChannel,
    stroke: PaintedStroke,
    done: () -> Unit,
    change: ((PaintedStroke) -> PaintedStroke) -> Unit,
) {
    val name = channel.label()
    val (red, green, blue, opacity) = stroke.color
    when (channel) {
        StandardChannel.BaseColor -> ColorRow(name, "", red, green, blue) { r, g, b ->
            change { it.copy(color = listOf(r, g, b, it.color.last())) }
        }
        StandardChannel.Roughness -> ShareRow(name, "", stroke.roughness, onDone = done) { value -> change { it.copy(roughness = value) } }
        StandardChannel.Metallic -> ShareRow(name, "", stroke.metallic, onDone = done) { value -> change { it.copy(metallic = value) } }
        // Half is level.
        StandardChannel.Height -> ShareRow(name, "", stroke.height / HALF - 1f, -1.0..1.0, done) { value ->
            change { it.copy(height = (value + 1f) * HALF) }
        }
        StandardChannel.Emissive -> {
            val (r, g, b) = stroke.glow
            GlowRows(r, g, b, done) { nextR, nextG, nextB -> change { it.copy(glow = listOf(nextR, nextG, nextB)) } }
        }
        StandardChannel.Opacity -> ShareRow(Ditto3dStrings.strokesSurfaceOpacity(), "", opacity, onDone = done) { value ->
            change { it.copy(color = it.color.dropLast(1) + value) }
        }
    }
}
