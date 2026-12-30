package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Tooltip
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow

private const val PERCENT = 100.0
private const val SHOWN_DIGITS = 3
private const val MOST_DECIMALS = 8
private const val SHARE_PER_STEP = 0.02
private val ROUND_LEADS = listOf(1.0, 2.0, 5.0)

/** A share, 0 to 1, as percent. */
@Composable
internal fun PercentField(
    name: String,
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Double> = 0.0..1.0,
) {
    val set = { percent: Double -> onChange((percent / PERCENT).toFloat()) }
    NumberField(
        value = value * PERCENT,
        onSet = set,
        name = name,
        modifier = modifier,
        unit = Measure.Percent,
        onLive = set,
        limits = Limits(range.start * PERCENT, range.endInclusive * PERCENT),
        decimals = 1,
    )
}

@Composable
internal fun CountField(name: String, value: Int, onChange: (Int) -> Unit, range: IntRange, modifier: Modifier = Modifier) {
    val set = { count: Double -> onChange(count.toInt()) }
    NumberField(
        value = value.toDouble(),
        onSet = set,
        name = name,
        modifier = modifier,
        onLive = set,
        limits = Limits(range.first.toDouble(), range.last.toDouble()),
        decimals = 0,
    )
}

/** A length above zero of the scene, kept in [meters] and shown as [length] says. */
@Composable
internal fun LengthField(
    name: String,
    meters: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    length: SceneLength,
    modifier: Modifier = Modifier,
) {
    ScaledField(
        name = name,
        value = length.shown(meters),
        onChange = { onChange(length.kept(it).coerceIn(range)) },
        range = length.shown(range.start)..length.shown(range.endInclusive),
        unit = length.measure,
        modifier = modifier,
    )
}

/**
 * A number above zero whose sizes lie far apart. A drag changes it by a share of what it was when the drag began, and it
 * is filled by its order of size, so that small and large ones can be set alike.
 */
@Composable
internal fun ScaledField(
    name: String,
    value: Double,
    onChange: (Double) -> Unit,
    range: ClosedFloatingPointRange<Double>,
    unit: Measure,
    modifier: Modifier = Modifier,
    filled: ClosedFloatingPointRange<Double> = range,
) {
    // The step stays as it is until the drag ends, or the number would jump whenever its order of size changes.
    var heldStep by remember { mutableStateOf<Double?>(null) }
    val step = heldStep ?: stepFor(value)
    NumberField(
        value = value,
        onSet = {
            heldStep = null
            onChange(it)
        },
        name = name,
        modifier = modifier,
        unit = unit,
        onLive = {
            heldStep = step
            onChange(it)
        },
        limits = Limits(range.start, range.endInclusive, fills = false),
        step = step,
        decimals = decimalsFor(value),
        onBack = { heldStep = null },
        fill = (ln(value / filled.start) / ln(filled.endInclusive / filled.start)).toFloat().coerceIn(0f, 1f),
    )
}

/** The round number, 1, 2 or 5 of some decimal place, that is about a fiftieth of [value]. */
internal fun stepFor(value: Double): Double {
    val share = value * SHARE_PER_STEP
    if (share <= 0.0) return 1.0
    val place = 10.0.pow(floor(log10(share)))
    // Never below 1, whatever the rounding of the power.
    val lead = (share / place).coerceAtLeast(1.0)
    return place * ROUND_LEADS.last { it <= lead }
}

/** How many decimals show [value] with three digits that say something. */
internal fun decimalsFor(value: Double): Int =
    if (value <= 0.0) 0 else (SHOWN_DIGITS - 1 - floor(log10(value)).toInt()).coerceIn(0, MOST_DECIMALS)

/** A row of its own for a [PercentField]. */
@Composable
internal fun PercentRow(
    name: String,
    tip: String,
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Double> = 0.0..1.0,
    hints: List<KeyHint> = emptyList(),
) {
    HintedRow(name, tip, hints) { PercentField(name, value, onChange, Modifier.weight(1f), range) }
}

/** A row of its own for a [LengthField]. */
@Composable
internal fun LengthRow(
    name: String,
    tip: String,
    meters: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    length: SceneLength,
    default: Float? = null,
    hints: List<KeyHint> = emptyList(),
) {
    HintedRow(name, tip, hints, changed = changedFrom(meters, default), onBack = {
        default?.let(onChange)
    }) { LengthField(name, meters, onChange, range, length, Modifier.weight(1f)) }
}

/** A row of its own for a [CountField]. */
@Composable
internal fun CountRow(name: String, tip: String, value: Int, onChange: (Int) -> Unit, range: IntRange, default: Int? = null) {
    PropertyRow(name, tip = tip, changed = changedFrom(value, default), onBack = {
        default?.let(onChange)
    }) { CountField(name, value, onChange, range, Modifier.weight(1f)) }
}

/** A [SwitchRow] that explains itself in a tooltip. */
@Composable
internal fun TippedSwitchRow(name: String, tip: String, on: Boolean, default: Boolean? = null, onChange: (Boolean) -> Unit) {
    Tooltip(tip) { SwitchRow(name, on, onChange, changed = changedFrom(on, default), onBack = { default?.let(onChange) }) }
}
