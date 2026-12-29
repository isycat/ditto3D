package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.asSettingWide

/** What a setting starts as, for a page that offers to put it back. */
internal class Start<T>(val value: T)

/** How far a number may go, and how it is written. */
internal class Limits(val range: ClosedFloatingPointRange<Double>, val shown: Shown)

/** One of a few choices, all in sight. */
internal fun <T> choice(name: String, about: String, choices: List<Choice<T>>, chosen: T, start: Start<T>? = null, onChoose: (T) -> Unit) =
    Setting(
        name,
        about,
        default = start?.takeIf { it.value != chosen }?.let { of -> choices.first { it.value == of.value }.name },
        onDefault = { start?.let { onChoose(it.value) } },
    ) { ButtonGroup(choices, chosen, onChoose) }

/** One of several options, chosen from a list. */
internal fun <T> pick(name: String, about: String, options: List<Option<T>>, chosen: T, start: Start<T>? = null, onChoose: (T) -> Unit) =
    Setting(
        name,
        about,
        default = start?.takeIf { it.value != chosen }?.let { of -> options.first { it.value == of.value }.name },
        onDefault = { start?.let { onChoose(it.value) } },
    ) { SelectField(options, chosen, onChoose, name, Modifier.asSettingWide()) }

/** A number between two limits. */
internal fun amount(name: String, about: String, value: Float, limits: Limits, start: Start<Float>? = null, onChange: (Float) -> Unit) =
    Setting(
        name,
        about,
        default = start?.takeIf { it.value != value }?.let { limits.shown.text(it.value) },
        onDefault = { start?.let { onChange(it.value) } },
    ) { Row(Modifier.asSettingWide()) { AmountField(name, value, limits.range, limits.shown, onChange) } }
