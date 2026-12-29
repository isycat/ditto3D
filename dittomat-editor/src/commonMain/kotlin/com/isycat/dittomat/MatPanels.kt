package com.isycat.dittomat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.LabelColumn
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.ditto3d.viewport.DragScrolledRows
import com.isycat.dittomat.i18n.DittoMatStrings
import toolkit.ui.EmptyMessage
import toolkit.ui.Icons

/** The panels of the material editor. Their names are kept in the layout. */
internal enum class MatPanel { Layers, Material, Properties, Surface, Mask, Pattern, Custom, Node, Inputs, ImportNotes }

private val MAT_LABEL_WIDTH = 104.dp

internal fun matPanel(
    key: MatPanel,
    title: String,
    icon: ImageVector? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = PanelSpec(key.name, title, icon, actions) {
    PropertyRows(column = remember { LabelColumn(MAT_LABEL_WIDTH) }) { DragScrolledRows(content) }
}

internal fun materialSettingsPanel(doc: DittoMatDocument): PanelSpec =
    matPanel(MatPanel.Material, DittoMatStrings.matSectionSettings(), Icons.Settings) {
        val name = DittoMatStrings.matFieldName()
        PropertyRow(name) { Field(doc.data.name, doc::rename, name, Modifier.weight(1f)) }
        ChoiceRow(DittoMatStrings.matFieldAlignment(), MatAlignment.entries, doc.data.alignment, ::matAlignmentLabel, doc::setAlignment)
    }

/** Stands where the settings of a layer or a node would, while none is chosen. */
internal fun nothingChosenPanel(hint: String): PanelSpec = matPanel(MatPanel.Properties, DittoMatStrings.matInspectorTitle()) {
    EmptyMessage(hint, Modifier.fillMaxWidth().padding(20.dp))
}

private fun matAlignmentLabel(alignment: MatAlignment): String = when (alignment) {
    MatAlignment.BrushAligned -> DittoMatStrings.matAlignBrush()
    MatAlignment.ModelAligned -> DittoMatStrings.matAlignModel()
    MatAlignment.WorldAligned -> DittoMatStrings.matAlignWorld()
    MatAlignment.Uv -> DittoMatStrings.matAlignUv()
}

@Composable
internal fun <T> ChoiceRow(name: String, options: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit) {
    PropertyRow(name) {
        SelectField(options.map { Option(it, label(it)) }, chosen, onChoose, name, Modifier.weight(1f))
    }
}

/** What a number of a layer or a node goes between, and how it is shown: a share is stored as 0 to 1 and shown in percent. */
internal class LayerNumber(
    least: Double,
    most: Double,
    private val shown: Double = PERCENT,
    val decimals: Int = 0,
    val step: Double = 1.0,
) {
    val limits = Limits(least * shown, most * shown)
    val unit = if (shown == PERCENT) Measure.Percent else null

    fun show(value: Float): Double = value * shown

    fun read(value: Double): Float = (value / shown).toFloat()
}

private const val PERCENT = 100.0
internal val SHARE = LayerNumber(0.0, 1.0)

/** A number that shows on the material while it changes, all of it one undo step up to [onFinished]. */
@Composable
internal fun LayerNumberField(
    name: String,
    value: Float,
    number: LayerNumber,
    onFinished: () -> Unit,
    modifier: Modifier,
    onChange: (Float) -> Unit,
) {
    NumberField(
        value = number.show(value),
        onSet = {
            onChange(number.read(it))
            onFinished()
        },
        name = name,
        modifier = modifier,
        unit = number.unit,
        onLive = { onChange(number.read(it)) },
        limits = number.limits,
        step = number.step,
        decimals = number.decimals,
        onBack = onFinished,
    )
}
