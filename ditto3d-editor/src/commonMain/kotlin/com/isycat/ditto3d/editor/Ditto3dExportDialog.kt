package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.AnswerRow
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DialogKind
import com.isycat.compose.ditto.DialogKinds
import com.isycat.compose.ditto.DialogKindsWidth
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.LabelColumn
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.ListDialogFrame
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.Switch
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.pressable
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.GlbTextureFormat
import com.isycat.ditto3d.kernel.MeshExportFormat

private val EXPORT_DIALOG_WIDTH = 720.dp
private val EXPORT_MIN_HEIGHT = 250.dp
private val COUNT_WIDTH = 56.dp
private val COLOR_PRESET_COUNTS = listOf(2, 4, 8, MAX_BAMBU_COLORS)
private val ROW_SHAPE = RoundedCornerShape(12.dp)

/** Asks in what format the active mesh is written: the formats at the left, and what the chosen one takes beside them. */
@Composable
internal fun Ditto3dExportDialog(doc: Ditto3dDocument, initial: ExportDialogState) {
    var form by remember(initial) { mutableStateOf(initial.clamped()) }
    val activeMeshId = doc.state.activeObjectId ?: doc.state.order.firstOrNull()
    val activeName = activeMeshId?.let { doc.state.objectById(it)?.name?.takeIf(String::isNotBlank) } ?: doc.title
    val close = { doc.exportDialog = null }
    val export = {
        if (activeMeshId != null) {
            doc.lastExportSettings = form
            close()
            doc.exportWithDialogConfig(form)
        }
    }
    ListDialogFrame(
        title = Ditto3dStrings.exportTitle(),
        onClose = close,
        // As high as its settings, and no higher than the window.
        modifier = Modifier.width(EXPORT_DIALOG_WIDTH).height(IntrinsicSize.Min),
        listWidth = DialogKindsWidth,
        onEnter = export,
        answers = { AnswerRow(Ditto3dStrings.exportMain(), export, onCancel = close, enabled = activeMeshId != null, gap = 8.dp) },
        list = {
            val kinds = EXPORT_FORMATS.map { DialogKind(it, it.shortLabel(), it.icon(), "${it.fileKind()} (*.${it.fileExtension()})") }
            DialogKinds(kinds, form.format, { form = form.copy(format = it) })
        },
    ) {
        ScrollColumn(Modifier.heightIn(min = EXPORT_MIN_HEIGHT)) {
            PropertyRows(Modifier.fillMaxWidth().padding(20.dp), remember { LabelColumn(DIALOG_LABELS) }) {
                Text(form.format.formatDescription(), style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant, lines = 2)
                PropertyRow(Ditto3dStrings.exportTarget(), tip = Ditto3dStrings.exportTargetTip()) {
                    Text(activeName, Modifier.weight(1f))
                }
                if (form.format == MeshExportFormat.ThreeMf) ThreeMfOptions(form) { form = it.clamped() }
                if (form.format == MeshExportFormat.Glb) GlbOptions(form) { form = it }
            }
        }
    }
}

@Composable
private fun NameAndLine(name: String, line: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name, style = Ditto.type.body.copy(fontWeight = FontWeight.SemiBold), color = Ditto.colors.onSurface)
        Text(line, style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant, lines = 2)
    }
}

@Composable
private fun GlbOptions(form: ExportDialogState, onChange: (ExportDialogState) -> Unit) {
    HelpedRow(Ditto3dStrings.exportTextures(), form.glbTextures.summary()) {
        ButtonGroup(
            GlbTextureFormat.entries.map { Choice(it, it.label()) },
            form.glbTextures,
            { onChange(form.copy(glbTextures = it)) },
            Modifier.weight(1f),
            fill = true,
        )
    }
    val name = Ditto3dStrings.exportMaterialx()
    HelpedRow(name, Ditto3dStrings.exportMaterialxAbout()) {
        Switch(form.withMaterialX, { onChange(form.copy(withMaterialX = it)) }, name)
    }
}

@Composable
private fun ColumnScope.ThreeMfOptions(form: ExportDialogState, onChange: (ExportDialogState) -> Unit) {
    Text(
        Ditto3dStrings.exportPaintMethod(),
        Modifier.padding(top = 6.dp),
        Ditto.type.small.copy(fontWeight = FontWeight.SemiBold),
        Ditto.colors.primary,
    )
    Column(Modifier.selectableGroup(), Arrangement.spacedBy(6.dp)) {
        ThreeMfPaintMethod.entries.forEach { method ->
            MethodCard(method, form.threeMfPaintMethod == method) { onChange(form.copy(threeMfPaintMethod = method)) }
        }
    }
    if (form.threeMfPaintMethod == ThreeMfPaintMethod.BambuPaint) BambuOptions(form, onChange)
}

@Composable
private fun MethodCard(method: ThreeMfPaintMethod, on: Boolean, onChoose: () -> Unit) {
    val colors = Ditto.colors
    Row(
        Modifier.fillMaxWidth().semantics { selected = on }
            .pressable(
                ROW_SHAPE,
                role = Role.RadioButton,
                ground = if (on) colors.secondaryContainer else colors.surfaceContainer,
                onClick = onChoose,
            )
            .then(if (on) Modifier.border(2.dp, colors.primary, ROW_SHAPE) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        val mark = if (on) colors.primary else colors.onSurfaceVariant
        Box(Modifier.padding(1.dp).size(16.dp).border(1.5.dp, mark, CircleShape), Alignment.Center) {
            if (on) Box(Modifier.size(8.dp).background(mark, CircleShape))
        }
        NameAndLine(method.label(), method.summary())
    }
}

@Composable
private fun BambuOptions(form: ExportDialogState, onChange: (ExportDialogState) -> Unit) {
    val count = form.bambuColorCount
    val setCount = { next: Int -> onChange(form.copy(bambuColorCount = next)) }
    val name = Ditto3dStrings.exportFilaments()
    HelpedRow(name, Ditto3dStrings.exportFilamentsAbout()) {
        IconButton(DittoIcons.Remove, Ditto3dStrings.exportFilamentsFewer(), { setCount(count - 1) }, enabled = count > MIN_BAMBU_COLORS)
        NumberField(
            value = count.toDouble(),
            onSet = { setCount(it.toInt()) },
            name = name,
            modifier = Modifier.width(COUNT_WIDTH),
            onLive = { setCount(it.toInt()) },
            limits = Limits(MIN_BAMBU_COLORS.toDouble(), MAX_BAMBU_COLORS.toDouble(), fills = false),
            decimals = 0,
        )
        IconButton(DittoIcons.Add, Ditto3dStrings.exportFilamentsMore(), { setCount(count + 1) }, enabled = count < MAX_BAMBU_COLORS)
        Spacer(Modifier.weight(1f))
        ButtonGroup(COLOR_PRESET_COUNTS.map { Choice(it, "$it") }, count, setCount)
    }
    val levels =
        listOf(
            Ditto3dStrings.exportDetailOff(),
            Ditto3dStrings.exportDetailLow(),
            Ditto3dStrings.exportDetailMedium(),
            Ditto3dStrings.exportDetailHigh(),
        )
    HelpedRow(Ditto3dStrings.exportDetail(), Ditto3dStrings.exportDetailAbout()) {
        ButtonGroup(
            levels.mapIndexed { level, word -> Choice(level, word) },
            form.bambuBoundaryDetail,
            { onChange(form.copy(bambuBoundaryDetail = it)) },
            Modifier.weight(1f),
            fill = true,
        )
    }
}
