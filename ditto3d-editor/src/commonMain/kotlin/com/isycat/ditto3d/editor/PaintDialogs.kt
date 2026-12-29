package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Checkbox
import com.isycat.compose.ditto.Chip
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.DialogRow
import com.isycat.compose.ditto.DialogWidth
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tooltip
import com.isycat.ditto3d.core.BrushPreset
import com.isycat.ditto3d.core.ChannelDataFormat
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.OverWindow

private val PRESET_CHANNELS = listOf("Opacity", "Subsurface", "Coat", "Anisotropy", "Sheen")
private val MATERIAL_PREVIEW = 64.dp
private val NAMES = 110.dp

/** How wide a name stands beside the picture of a material. */
private val BESIDE_PREVIEW = 56.dp

/** The dialogs that Paint's panels open. */
@Composable
internal fun PaintDialogs(doc: Ditto3dDocument) {
    if (doc.addChannelDialogOpen) AddChannelDialog(doc) { doc.addChannelDialogOpen = false }
    doc.pendingDeleteChannel?.let { DeleteChannelDialog(doc, it) { doc.pendingDeleteChannel = null } }
    if (doc.saveBrushDialogOpen) OverWindow { SaveBrushDialog(doc) }
    if (doc.saveMaterialDialogOpen) OverWindow { SaveMaterialDialog(doc) }
    doc.smartSave?.let { OverWindow { SmartSaveDialog(doc, it) } }
    if (doc.lookDialogOpen) OverWindow { RenameLookDialog(doc) }
}

@Composable
private fun NameRow(name: String, onName: (String) -> Unit, placeholder: String = "", column: Dp = NAMES) {
    val label = Ditto3dStrings.smartName()
    val keys = remember { FocusRequester() }
    LaunchedEffect(Unit) { keys.requestFocus() }
    DialogRow(label, column = column) {
        Field(name, onName, label, Modifier.weight(1f).focusRequester(keys), placeholder, onDraft = { draft -> draft?.let(onName) })
    }
}

@Composable
internal fun AddChannelDialog(doc: Ditto3dDocument, onClose: () -> Unit) = OverWindow {
    var name by remember { mutableStateOf("") }
    var format by remember { mutableStateOf(ChannelDataFormat.L16F) }
    var default by remember { mutableFloatStateOf(0f) }
    Dialog(
        title = Ditto3dStrings.paintChannelAdd(),
        main = Ditto3dStrings.paintChannelAdd(),
        onMain = {
            doc.addDocumentCustomChannel(name.trim(), format, default)
            onClose()
        },
        onCancel = onClose,
        width = DialogWidth.Form,
        enabled = name.isNotBlank(),
    ) {
        val presets = PRESET_CHANNELS.filter { preset ->
            doc.state.projectSettings.channels.none { it.name.equals(preset, ignoreCase = true) }
        }
        if (presets.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                presets.forEach { preset -> Chip(preset, name == preset, { name = preset }) }
            }
        }
        NameRow(name, { name = it }, Ditto3dStrings.paintChannelNamePlaceholder())
        val formats = Ditto3dStrings.paintChannelFormat()
        Tooltip(Ditto3dStrings.paintChannelFormatTip()) {
            DialogRow(formats) {
                SelectField(ChannelDataFormat.entries.map { Option(it, it.label) }, format, { format = it }, formats, Modifier.weight(1f))
            }
        }
        val start = Ditto3dStrings.paintChannelDefault()
        Tooltip(Ditto3dStrings.paintChannelDefaultTip()) {
            DialogRow(start) { AmountField(start, default, 0.0..1.0, Shown.Percent, { default = it }) }
        }
    }
}

@Composable
internal fun DeleteChannelDialog(doc: Ditto3dDocument, channel: String, onClose: () -> Unit) = OverWindow {
    Dialog(
        title = Ditto3dStrings.paintChannelDelete(),
        main = Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()),
        onMain = {
            doc.deleteDocumentCustomChannel(channel)
            onClose()
        },
        onCancel = onClose,
        about = Ditto3dStrings.paintChannelDeleteAbout(channel),
        deletes = true,
    )
}

@Composable
private fun SaveBrushDialog(doc: Ditto3dDocument) {
    val custom = Ditto3dStrings.paintBrushCustom()
    var name by remember { mutableStateOf(doc.activeBrushPresetName ?: custom) }
    var includesChannels by remember { mutableStateOf(true) }
    Dialog(
        title = Ditto3dStrings.paintBrushSave(),
        main = Ditto3dStrings.paintBrushSaveMain(),
        onMain = {
            val preset = BrushPreset.fromBrushState(name, doc.state.paintBrush, includesChannels)
            doc.brushPresets.savePreset(preset)
            doc.activeBrushPresetName = preset.name
            doc.saveBrushDialogOpen = false
            doc.announceBriefly(Ditto3dStrings.paintBrushSaved(preset.name))
        },
        onCancel = { doc.saveBrushDialogOpen = false },
        enabled = name.isNotBlank(),
    ) {
        NameRow(name, { name = it }, Ditto3dStrings.paintBrushNamePlaceholder())
        val channels = Ditto3dStrings.paintBrushSaveChannels()
        Tooltip(Ditto3dStrings.paintBrushSaveChannelsTip()) {
            DialogRow(channels) {
                Spacer(Modifier.weight(1f))
                Checkbox(includesChannels, { includesChannels = it }, channels)
            }
        }
        doc.state.paintBrush.materialLink?.let(doc.paint.materials::nameOf)?.let { linked ->
            Text(Ditto3dStrings.paintBrushLinked(linked), style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant)
        }
    }
}

/** Saves what the chosen fill layer looks like, or the brush where that isn't one. */
@Composable
private fun SaveMaterialDialog(doc: Ditto3dDocument) {
    val fillId = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId && it.kind == "Fill" }?.id
    val fill = fillId?.let(doc.paint::fillConfigFor)
    val brush = doc.state.paintBrush
    val look = if (fill != null) {
        MatSwatchSpec(fill.baseR, fill.baseG, fill.baseB, fill.metallic, fill.roughness, fill.height)
    } else {
        MatSwatchSpec(brush.baseR, brush.baseG, brush.baseB, brush.metallic, brush.roughness, brush.height)
    }
    val link = if (fill?.materialLink != null) fill.materialLink else brush.materialLink
    val custom = Ditto3dStrings.paintMaterialCustom()
    var name by remember { mutableStateOf(link?.let(doc.paint.materials::nameOf) ?: custom) }
    Dialog(
        title = Ditto3dStrings.paintMaterialSave(),
        main = Ditto3dStrings.paintMaterialSaveMain(),
        onMain = {
            val created = doc.paint.saveCurrentAsMaterial(look, customName = name)
            if (fillId != null) doc.paint.setFillMaterial(fillId, created) else doc.paint.loadPresetIntoBrush(created)
            doc.saveMaterialDialogOpen = false
            doc.announceBriefly(Ditto3dStrings.paintMaterialSaved(created.name))
        },
        onCancel = { doc.saveMaterialDialogOpen = false },
        enabled = name.isNotBlank(),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            // Only its values are saved, so only they are shown.
            MaterialSwatch(null, shownColor(look.baseR, look.baseG, look.baseB), Modifier.size(MATERIAL_PREVIEW))
            NameRow(name, { name = it }, Ditto3dStrings.paintMaterialNamePlaceholder(), BESIDE_PREVIEW)
        }
    }
}

@Composable
private fun RenameLookDialog(doc: Ditto3dDocument) {
    val info = doc.state.activeObject()
    val look = info?.allLooks?.find { it.id == info.look } ?: return
    var name by remember(look) { mutableStateOf(look.name) }
    Dialog(
        title = Ditto3dStrings.paintLookRename(),
        main = Ditto3dStrings.actionRename(),
        onMain = {
            doc.renameLook(look.id, name.trim())
            doc.lookDialogOpen = false
        },
        onCancel = { doc.lookDialogOpen = false },
        enabled = name.isNotBlank(),
    ) { NameRow(name, { name = it }) }
}

@Composable
private fun SmartSaveDialog(doc: Ditto3dDocument, what: SmartSave) {
    val (layerId, title) = when (what) {
        is SmartSave.Mask -> what.layerId to Ditto3dStrings.maskSave()
        is SmartSave.Material -> what.groupId to Ditto3dStrings.smartSaveMaterial()
    }
    var name by remember(what) { mutableStateOf(doc.materialLayers.firstOrNull { it.id == layerId }?.name.orEmpty()) }
    Dialog(
        title = title,
        main = Ditto3dStrings.smartSave(),
        onMain = {
            doc.paint.saveSmart(what, name.trim())
            doc.smartSave = null
        },
        onCancel = { doc.smartSave = null },
        about = Ditto3dStrings.smartNameTip(),
        enabled = name.isNotBlank(),
    ) { NameRow(name, { name = it }) }
}
