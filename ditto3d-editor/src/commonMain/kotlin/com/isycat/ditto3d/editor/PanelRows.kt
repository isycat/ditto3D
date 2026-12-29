package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Along
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Text
import kotlin.math.PI

private const val HINT_LINES = 5
private const val PERCENT = 0.01
private const val HALF_CIRCLE = 180.0
private const val FINE_STEPS = 10
private val BUTTON_GAP = 6.dp

/** How a number that the app keeps reads in a field. */
internal class Reading(
    val unit: Measure?,
    val decimals: Int,
    val step: Double,
    val shown: (kept: Float) -> Double,
    val kept: (shown: Double) -> Float,
) {
    companion object {
        val Plain = sized(unit = null, size = 1.0, decimals = 2, step = 0.01)
        val Percent = sized(Measure.Percent, PERCENT, decimals = 0)
        val Degrees = sized(Measure.Degrees, size = 1.0, decimals = 1)

        val Pixels = sized(Measure.Pixels, size = 1.0, decimals = 0)

        /** An angle that is kept in radians. */
        val Radians = sized(Measure.Degrees, PI / HALF_CIRCLE, decimals = 1)

        /** One of what shows is [size] of what is kept. */
        private fun sized(unit: Measure?, size: Double, decimals: Int, step: Double = 1.0) =
            Reading(unit, decimals, step, shown = { it / size }, kept = { (it * size).toFloat() })
    }
}

/** A length that moves in centimetres of the scene. */
internal val SceneLength.reading: Reading get() = Reading(measure, decimals, step, ::shown, ::kept)

/** A length that moves in millimetres of the scene. */
internal val SceneLength.fineReading: Reading get() = Reading(measure, decimals, step / FINE_STEPS, ::shown, ::kept)

/** What a row says of a [value] that has a [default]: null where it is that, or has none. */
internal fun <T> changedFrom(value: T, default: T?): String? = if (default == null || value == default) null else ""

/** A number between two limits. [onSet] also hears it while it changes, and [default] where the row's button puts it back. */
@Composable
internal fun NumberRow(
    name: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onSet: (Float) -> Unit,
    reading: Reading = Reading.Plain,
    tip: String = "",
    default: Float? = null,
) = NumberRow(name, value, range, onLive = onSet, onSet = onSet, reading = reading, tip = tip, default = default)

/** A number between two limits, of which only the last value of a drag goes to [onSet]. */
@Composable
internal fun NumberRow(
    name: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onLive: (Float) -> Unit,
    onSet: (Float) -> Unit,
    reading: Reading = Reading.Plain,
    tip: String = "",
    default: Float? = null,
) = PropertyRow(name, tip = tip, changed = changedFrom(value, default), onBack = { default?.let(onSet) }) {
    NumberField(
        value = reading.shown(value),
        onSet = { onSet(reading.kept(it).coerceIn(range)) },
        name = name,
        modifier = Modifier.weight(1f),
        unit = reading.unit,
        onLive = { onLive(reading.kept(it).coerceIn(range)) },
        limits = Limits(reading.shown(range.start), reading.shown(range.endInclusive)),
        step = reading.step,
        decimals = reading.decimals,
    )
}

/** One of a few whose names fit beside each other. */
@Composable
internal fun <T> ChoiceRow(
    name: String,
    choices: List<Choice<T>>,
    chosen: T,
    onChoose: (T) -> Unit,
    tip: String = "",
    default: T? = null,
) = PropertyRow(name, tip = tip, changed = changedFrom(chosen, default), onBack = {
    default?.let(onChoose)
}) { SegmentedChoice(choices, chosen, onChoose, Modifier.weight(1f), fill = true) }

/** One of a list. */
@Composable
internal fun <T> SelectRow(
    name: String,
    options: List<Option<T>>,
    chosen: T,
    onChoose: (T) -> Unit,
    tip: String = "",
    default: T? = null,
) = PropertyRow(name, tip = tip, changed = changedFrom(chosen, default), onBack = {
    default?.let(onChoose)
}) { SelectField(options, chosen, onChoose, name, Modifier.weight(1f)) }

/** Says how something is used, or why there is nothing to set. */
@Composable
internal fun HintText(text: String) = Text(text, style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant, lines = HINT_LINES)

/** The plus of a panel's heading, where there are several things to add. */
@Composable
internal fun AddFromMenuButton(name: String, entries: () -> List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(DittoIcons.Add, name, { open = true }, on = open, opensMenu = true)
        if (open) Menu({ open = false }, along = Along.End, entries = entries)
    }
}

/** Buttons beside each other in a panel. */
@Composable
internal fun ButtonsRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(BUTTON_GAP), content = content)
