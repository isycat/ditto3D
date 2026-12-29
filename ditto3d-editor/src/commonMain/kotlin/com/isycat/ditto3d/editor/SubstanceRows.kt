package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReferenceField
import com.isycat.compose.ditto.SubSection
import com.isycat.ditto3d.core.substance.SubstanceDescription
import com.isycat.ditto3d.core.substance.SubstanceGraph
import com.isycat.ditto3d.core.substance.SubstancePicture
import com.isycat.ditto3d.core.substance.SubstanceSetting
import com.isycat.ditto3d.core.substance.SubstanceSettingKind
import com.isycat.ditto3d.core.substance.SubstanceSource
import com.isycat.ditto3d.core.substance.shows
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.dittomat.SubstanceMaps
import kotlinx.coroutines.launch
import toolkit.ui.Icons

/** The settings that a `.sbsar` file has, in the groups that it puts them into. */
@Composable
internal fun SubstanceRows(doc: Ditto3dDocument, place: SubstancePlace, settled: SubstanceSource) {
    val source = doc.paint.substances.shown(place, settled)
    val file by rememberDescription(doc, source)
    val graph = file?.graphs?.getOrNull(source.graph) ?: return
    fun change(next: SubstanceSource) = doc.paint.substances.change(place, next)
    file?.graphs?.takeIf { it.size > 1 }?.let { graphs ->
        SelectRow(
            Ditto3dStrings.substanceGraph(),
            graphs.mapIndexed { index, one -> Option(index, one.label) },
            source.graph,
            { change(SubstanceSource(source.file, it)) },
        )
    }
    PresetRow(graph, source, { change(it) })
    val shown = graph.settings.filter { graph.shows(it, source) }
    for (setting in shown.filter { it.group.isEmpty() }) SubstanceRow(doc, setting, source, { change(it) })
    if (graph.settings.any { it.id == SubstanceSource.SEED }) {
        val seed = source.numbers[SubstanceSource.SEED]?.firstOrNull() ?: 0f
        AmountRow(Ditto3dStrings.maskSeed(), "", seed, 0.0..MAX_SEED, Shown.plain(0)) {
            change(source.copy(numbers = source.numbers + (SubstanceSource.SEED to listOf(it))))
        }
    }
    for ((group, settings) in shown.filter { it.group.isNotEmpty() }.groupBy { it.group }) {
        SubSection(group, Icons.Settings) { for (setting in settings) SubstanceRow(doc, setting, source, { change(it) }) }
    }
}

@Composable
private fun rememberDescription(doc: Ditto3dDocument, source: SubstanceSource) =
    remember(source.file) { mutableStateOf(SubstanceMaps.described(source.file)) }.also { state ->
        LaunchedEffect(source.file) {
            if (state.value ==
                null
            ) {
                state.value = doc.trySubstance<SubstanceDescription>(source.file.name) { SubstanceMaps.describe(source.file) }
            }
        }
    }

@Composable
private fun PresetRow(graph: SubstanceGraph, source: SubstanceSource, change: (SubstanceSource) -> Unit) {
    if (graph.presets.isEmpty()) return
    val chosen = graph.presets.indexOfFirst { source.with(it) == source }
    val options = buildList {
        add(Option(NO_PRESET, if (source.isUnchanged) Ditto3dStrings.substancePresetNone() else Ditto3dStrings.paintBrushCustom()))
        graph.presets.forEachIndexed { index, preset -> add(Option(index, preset.label)) }
    }
    SelectRow(Ditto3dStrings.substancePreset(), options, chosen, { index ->
        graph.presets.getOrNull(index)?.let { change(source.with(it)) }
    })
}

private const val NO_PRESET = -1
private const val MAX_SEED = 9999.0

private val SubstanceSource.isUnchanged: Boolean get() = (numbers.keys - SubstanceSource.SEED).isEmpty() && texts.isEmpty()

@Composable
private fun SubstanceRow(doc: Ditto3dDocument, setting: SubstanceSetting, source: SubstanceSource, change: (SubstanceSource) -> Unit) {
    val value = source.numbersOf(setting)
    val name = setting.label.ifBlank { setting.id }
    val tip = setting.description
    fun set(next: List<Float>) = change(source.with(setting, next))
    when (setting.kind) {
        SubstanceSettingKind.Switch -> TippedSwitchRow(name, tip, value.firstOrNull() != 0f) { set(listOf(if (it) 1f else 0f)) }
        SubstanceSettingKind.Choice -> SelectRow(
            name,
            setting.choices.map { Option(it.value, it.label) },
            value.firstOrNull()?.toInt() ?: 0,
            { set(listOf(it.toFloat())) },
            tip,
        )
        SubstanceSettingKind.Color -> if (value.size == 1) {
            ShareRow(name, tip, value[0]) { set(listOf(it)) }
        } else {
            ColorRow(name, tip, value[0], value[1], value[2]) { r, g, b -> set(listOf(r, g, b) + value.drop(RGB)) }
        }
        // The file counts in whole turns.
        SubstanceSettingKind.Angle -> AmountRow(name, tip, value.firstOrNull() ?: 0f, setting.range(0), TURNS) { set(listOf(it)) }
        SubstanceSettingKind.Float, SubstanceSettingKind.Int -> value.forEachIndexed { part, number ->
            val label = if (value.size == 1) name else "$name ${PARTS[part]}"
            val whole = setting.kind == SubstanceSettingKind.Int
            AmountRow(label, tip, number, setting.range(part), Shown.plain(if (whole) 0 else 2)) { set(value.replaced(part, it)) }
        }
        SubstanceSettingKind.Text -> PropertyRow(name, tip = tip) {
            Field(source.textOf(setting), { change(source.with(setting, it)) }, name, Modifier.weight(1f))
        }
        SubstanceSettingKind.Picture -> PictureRow(doc, setting, source, change)
    }
}

private const val RGB = 3
private const val PARTS = "XYZW"
private val TURNS = Shown(Measure.Degrees, scale = 360.0, decimals = 0)

private fun List<Float>.replaced(at: Int, value: Float): List<Float> = mapIndexed { index, old -> if (index == at) value else old }

/** Where the file sets no limits, a number may go twice as far as its own value. */
private fun SubstanceSetting.range(part: Int): ClosedFloatingPointRange<Double> {
    val start = default.getOrElse(part) { 0f }
    val least = (min.getOrNull(part) ?: min.firstOrNull() ?: minOf(0f, start * 2)).toDouble()
    val most = (max.getOrNull(part) ?: max.firstOrNull() ?: maxOf(1f, start * 2)).toDouble()
    return if (least < most) least..most else least..least + 1
}

@Composable
private fun PictureRow(doc: Ditto3dDocument, setting: SubstanceSetting, source: SubstanceSource, change: (SubstanceSource) -> Unit) {
    val name = setting.label.ifBlank { setting.id }
    val picture = source.pictures[setting.id]
    PropertyRow(name, tip = setting.description) {
        ReferenceField(
            value = picture?.name ?: Ditto3dStrings.paintAlphaNone(),
            onOpen = { doc.pickSubstancePicture(setting) { change(source.with(setting, it)) } },
            name = name,
            picture = { Icon(Icons.File, null) },
            modifier = Modifier.weight(1f),
        )
    }
}

private fun Ditto3dDocument.pickSubstancePicture(setting: SubstanceSetting, onPicked: (SubstancePicture) -> Unit) = context.scope.launch {
    val chosen = Ditto3dHostHooks.onPickImageFile?.invoke() ?: return@launch
    val picture = runCatching { decodePicture(PictureFile(chosen.name, readSceneFileBytes(context, chosen))) }.getOrNull()
    if (picture == null) {
        noticeFailure(Ditto3dStrings.paintDecodeFailed(chosen.name))
    } else {
        onPicked(picture.forSubstance(chosen.name, setting.gray))
    }
}
