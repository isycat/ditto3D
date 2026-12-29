package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.Option

/** A control for the setting at [param] of a mask effect or a layer filter. */
internal sealed interface EffectSetting {
    val param: Int
    val label: String

    data class Share(override val param: Int, override val label: String, val range: ClosedFloatingPointRange<Double> = 0.0..1.0) :
        EffectSetting

    data class Amount(
        override val param: Int,
        override val label: String,
        val range: ClosedFloatingPointRange<Float>,
        val decimals: Int = 1,
        val logScale: Boolean = false,
    ) : EffectSetting

    /** An angle up to half a turn either way. [fullTurn] is what the kernel calls 360 degrees. */
    data class Angle(override val param: Int, override val label: String, val fullTurn: Double) : EffectSetting

    data class Choice(override val param: Int, override val label: String, val options: List<String>) : EffectSetting
}

/** The control for [setting]. [onLive] comes while it moves and [onDone] after that, and [onChoose] for what is picked from a menu. */
@Composable
internal fun EffectSettingRow(
    setting: EffectSetting,
    value: Float,
    onChoose: (Float) -> Unit,
    onLive: (Float) -> Unit,
    onDone: () -> Unit,
) = when (setting) {
    is EffectSetting.Choice -> SelectRow(
        setting.label,
        setting.options.mapIndexed { at, option -> Option(at, option) },
        value.toInt().coerceIn(setting.options.indices),
        { onChoose(it.toFloat()) },
    )
    is EffectSetting.Share -> ShareRow(setting.label, "", value, setting.range, onDone, onLive)
    is EffectSetting.Angle -> {
        val half = setting.fullTurn / 2
        val degrees = Shown(Measure.Degrees, scale = HALF_TURN / half, decimals = 0)
        AmountRow(setting.label, "", value, -half..half, degrees, onDone, onChange = onLive)
    }
    is EffectSetting.Amount -> {
        val range = setting.range.start.toDouble()..setting.range.endInclusive.toDouble()
        AmountRow(setting.label, "", value, range, Shown.plain(setting.decimals), onDone, setting.logScale, onLive)
    }
}

private const val HALF_TURN = 180.0
