package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.isycat.compose.ditto.ColourField
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.Paint
import com.isycat.compose.ditto.PropertyRow
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.linearToSrgb
import com.isycat.ditto3d.viewport.srgbToLinear

/**
 * A number between two limits, which fills its field. [onDone] comes once a change is kept or taken back. With [logarithmic]
 * a drag multiplies it, for a wide range that begins above 0.
 */
@Composable
internal fun RowScope.AmountField(
    name: String,
    value: Float,
    range: ClosedFloatingPointRange<Double>,
    shown: Shown,
    onChange: (Float) -> Unit,
    onDone: () -> Unit = {},
    enabled: Boolean = true,
    logarithmic: Boolean = false,
) {
    fun set(next: Double) = onChange((next / shown.scale).toFloat())
    NumberField(
        value = value * shown.scale,
        onSet = {
            set(it)
            onDone()
        },
        name = name,
        modifier = Modifier.weight(1f),
        unit = shown.measure,
        onLive = { set(it) },
        limits = Limits(range.start * shown.scale, range.endInclusive * shown.scale, logarithmic = logarithmic),
        step = shown.step,
        decimals = shown.decimals,
        onBack = onDone,
        enabled = enabled,
    )
}

/** [AmountField] behind its name. */
@Composable
internal fun AmountRow(
    name: String,
    tip: String,
    value: Float,
    range: ClosedFloatingPointRange<Double>,
    shown: Shown,
    onDone: () -> Unit = {},
    logarithmic: Boolean = false,
    onChange: (Float) -> Unit,
) = PropertyRow(name, tip = tip) { AmountField(name, value, range, shown, onChange, onDone, logarithmic = logarithmic) }

/** A share of one, in percent. [onDone] comes once a change is kept or taken back. */
@Composable
internal fun ShareRow(
    name: String,
    tip: String,
    value: Float,
    range: ClosedFloatingPointRange<Double> = 0.0..1.0,
    onDone: () -> Unit = {},
    onChange: (Float) -> Unit,
) = AmountRow(name, tip, value, range, Shown.Percent, onDone, onChange = onChange)

/** A color in linear light, as paint is kept, that fills its field and is chosen in a small popup beside the panel. */
@Composable
internal fun ColorRow(name: String, tip: String, r: Float, g: Float, b: Float, onChange: (r: Float, g: Float, b: Float) -> Unit) {
    fun set(color: Color) = color.asLight(onChange)
    PropertyRow(name, tip = tip) {
        ColourField(Paint.Solid(shownColor(r, g, b)), { set(it) }, name, Modifier.weight(1f), onLive = { set(it) }, filled = true)
    }
}

/** What paint with these numbers, which are linear light, looks like on the screen. */
internal fun shownColor(r: Float, g: Float, b: Float): Color {
    fun shown(light: Float) = linearToSrgb(light.coerceIn(0f, 1f)).coerceIn(0f, 1f)
    return Color(shown(r), shown(g), shown(b))
}

/** The paint that looks like this color. */
internal fun Color.asLight(use: (r: Float, g: Float, b: Float) -> Unit) = use(srgbToLinear(red), srgbToLinear(green), srgbToLinear(blue))

/** How a layer or a mask effect mixes with what is below it. */
@Composable
internal fun BlendRow(tip: String, chosen: PaintBlendMode, onChoose: (PaintBlendMode) -> Unit) = SelectRow(
    Ditto3dStrings.paintBlendMode(),
    BLEND_OPTIONS,
    chosen,
    onChoose,
    tip,
)

private val BLEND_OPTIONS = PaintBlendMode.ordered.map { Option(it, it.label, line = it in PaintBlendMode.categoryStarts) }
