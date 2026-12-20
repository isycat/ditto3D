package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.isycat.ditto3d.core.BrushPreset
import com.isycat.ditto3d.core.ChannelColorSpace
import com.isycat.ditto3d.core.ChannelDataFormat
import com.isycat.ditto3d.core.ChannelSettings
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.NormalMixingMode
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.ditto3d.viewport.trackFocusedInput
import toolkit.ui.Checkbox
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.Separator
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

internal enum class ProjectSettingsSection(val label: String) {
    General("General"),
    Channels("Channels"),
}

internal data class ProjectSettingsDialogState(
    val section: ProjectSettingsSection = ProjectSettingsSection.General,
    val focusedChannelId: String? = null,
)

private const val MODAL_Z = 30f
private const val SCRIM_ALPHA = 0.56f
private val MODAL_CORNER = 12.dp
private val PROJECT_DIALOG_WIDTH = 620.dp
private val PROJECT_DIALOG_HEIGHT = 460.dp
private val SMALL_DIALOG_WIDTH = 360.dp
private val SIDEBAR_WIDTH = 136.dp
private val PRESET_CHANNELS = listOf("Opacity", "Subsurface", "Coat", "Anisotropy", "Sheen")
private val RESOLUTION_OPTIONS = listOf(512, 1024, 2048, 4096)
private val UDIM_OPTIONS = listOf(1, 2, 3, 4)
private const val MAX_SEAM_BLEND_PX = 8.0

@Composable
internal fun Ditto3dModalDialogsOverlay(doc: Ditto3dDocument) {
    val settingsDialog = doc.projectSettingsDialog
    if (settingsDialog != null) {
        ProjectSettingsDialog(doc, settingsDialog)
    }
    if (doc.addChannelDialogOpen) {
        AddCustomChannelDialog(doc)
    }
    val pendingDelete = doc.pendingDeleteChannel
    if (pendingDelete != null) {
        DeleteChannelConfirmDialog(doc, pendingDelete)
    }
    if (doc.saveBrushDialogOpen) {
        SaveBrushPresetDialog(doc)
    }
    if (doc.saveMaterialDialogOpen) {
        SaveMaterialPresetDialog(doc)
    }
    if (doc.bakeMapsDialogOpen) {
        BakeMeshMapsDialog(doc)
    }
    val exportDlg = doc.exportDialog
    if (exportDlg != null) {
        Ditto3dExportDialog(doc, exportDlg)
    }
}

@Composable
internal fun ModalBackdrop(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(MODAL_Z)
            .background(Color.Black.copy(alpha = SCRIM_ALPHA))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clickable(enabled = false) {}) {
            content()
        }
    }
}

@Composable
private fun ProjectSettingsDialog(doc: Ditto3dDocument, dialogState: ProjectSettingsDialogState) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(MODAL_CORNER)

    ModalBackdrop(onDismiss = { doc.projectSettingsDialog = null }) {
        Column(
            modifier = Modifier
                .width(PROJECT_DIALOG_WIDTH)
                .height(PROJECT_DIALOG_HEIGHT)
                .clip(shape)
                .background(colors.panel)
                .border(1.dp, colors.borderStrong, shape),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.panelRaised)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label("Project Settings", style = type.heading, color = colors.accent, modifier = Modifier.weight(1f))
                IconButton(Icons.Close, "Close", size = 22.dp, iconSize = 12.dp) {
                    doc.projectSettingsDialog = null
                }
            }
            Separator()
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .width(SIDEBAR_WIDTH)
                        .fillMaxHeight()
                        .background(colors.window.copy(alpha = 0.55f))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (sec in ProjectSettingsSection.entries) {
                        val selected = dialogState.section == sec
                        val hover = rememberHover()
                        val itemShape = RoundedCornerShape(6.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(itemShape)
                                .background(
                                    when {
                                        selected -> colors.selection
                                        hover.hovered -> colors.hover
                                        else -> Color.Transparent
                                    },
                                )
                                .hoverable(hover.source)
                                .clickable(hover.source, indication = null) {
                                    doc.projectSettingsDialog = dialogState.copy(section = sec)
                                }
                                .pointerHoverIcon(PointerIcon.Hand)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Label(sec.label, style = type.body, color = if (selected) colors.text else colors.textSecondary)
                        }
                    }
                }
                Separator(vertical = true)
                HintedScrollColumn(Modifier.weight(1f).fillMaxHeight(), Modifier.padding(14.dp)) {
                    when (dialogState.section) {
                        ProjectSettingsSection.General -> ProjectGeneralSection(doc)
                        ProjectSettingsSection.Channels -> ProjectChannelsSection(doc, dialogState.focusedChannelId)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectGeneralSection(doc: Ditto3dDocument) {
    val ps = doc.state.projectSettings
    val brush = doc.state.paintBrush
    val unitOptions: List<LengthUnit?> = listOf(null) + LengthUnit.METRIC_OPTIONS
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TippedFieldRow("Document Units", "Per-document display unit override (Default inherits your app Preferences unit).") {
            DittoPillSegmented(
                selected = ps.lengthUnitOverride,
                options = unitOptions,
                label = { it?.suffix ?: "Default" },
                onSelect = { unit -> doc.updateProjectSettings { it.copy(lengthUnitOverride = unit) } },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("Normal Format", "Tangent-space green channel polarity for baked and exported normal maps.") {
            DittoDropdown(
                selected = ps.normalMapFormat,
                options = NormalMapFormat.entries,
                label = { it.label },
                onSelect = { fmt -> doc.updateProjectSettings { it.copy(normalMapFormat = fmt) } },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("Normal Mixing", "How height-to-normal details combine with underlying normal layers.") {
            DittoDropdown(
                selected = ps.normalMixing,
                options = NormalMixingMode.entries,
                label = { it.label },
                onSelect = { mode -> doc.updateProjectSettings { it.copy(normalMixing = mode) } },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("Texture Size", "Working pixel resolution per texture tile for painted material layers.") {
            DittoDropdown(
                selected = brush.textureResolution,
                options = RESOLUTION_OPTIONS,
                label = { "$it×$it px" },
                onSelect = { res -> doc.paint.reprojectActiveResolution(res) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("UDIM Tiles", "Maximum number of UDIM texture tiles allowed for this document.") {
            DittoDropdown(
                selected = doc.state.uvPrefs.udimTiles,
                options = UDIM_OPTIONS,
                label = { if (it == 1) "1 Tile (Standard)" else "$it Tiles" },
                onSelect = { tiles -> doc.state = doc.state.copy(uvPrefs = doc.state.uvPrefs.copy(udimTiles = tiles)) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("Seam Blend", "Cross-seam feathering radius in texels applied along UV island edges.") {
            DpiMatchedSlider(
                value = brush.seamBlendPx.toFloat(),
                range = 0.0..MAX_SEAM_BLEND_PX,
                onChange = { v -> doc.paint.setSeamBlendPx(v.toInt()) },
                modifier = Modifier.weight(1f),
                decimals = 0,
                suffix = " px",
            )
        }
    }
}

@Composable
private fun ProjectChannelsSection(doc: Ditto3dDocument, focusedChannelId: String?) {
    val colors = LocalColors.current
    val type = LocalType.current
    val channels = doc.state.projectSettings.channels

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label("Document Channels", style = type.heading, color = colors.text, modifier = Modifier.weight(1f))
            DialogActionButton("+ Add Channel", primary = true) { doc.addChannelDialogOpen = true }
        }
        for (ch in channels) {
            ChannelSettingsCard(
                channel = ch,
                highlighted = focusedChannelId != null && ch.id == focusedChannelId,
                onUpdate = { next -> doc.updateProjectSettings { it.withUpdatedChannel(ch.id) { next } } },
                onRequestDelete = if (!ch.builtIn) {
                    { doc.pendingDeleteChannel = ch.name }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun ChannelSettingsCard(
    channel: ChannelSettings,
    highlighted: Boolean,
    onUpdate: (ChannelSettings) -> Unit,
    onRequestDelete: (() -> Unit)?,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(8.dp)
    val borderCol = if (highlighted) colors.accent else colors.border
    val bgCol = if (highlighted) colors.selection.copy(alpha = 0.45f) else colors.panelRaised.copy(alpha = 0.7f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgCol)
            .border(1.dp, borderCol, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label(channel.name, style = type.body, color = colors.text, modifier = Modifier.weight(1f))
            Label(
                if (channel.builtIn) "Built-in" else "Custom",
                style = type.small,
                color = colors.textMuted,
            )
            if (onRequestDelete != null) {
                Spacer(Modifier.width(6.dp))
                IconButton(Icons.Close, "Delete Channel", size = 20.dp, iconSize = 10.dp, onClick = onRequestDelete)
            }
        }
        TippedFieldRow("Data Format", "Bit depth and scalar/RGB layout stored for this channel.") {
            DittoDropdown(
                selected = channel.format,
                options = ChannelDataFormat.entries,
                label = { it.label },
                onSelect = { fmt ->
                    val cs = if (fmt == ChannelDataFormat.Srgb8) ChannelColorSpace.Srgb else ChannelColorSpace.Linear
                    onUpdate(channel.copy(format = fmt, colorSpace = cs))
                },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("Color Space", "Encoding used when reading and exporting this channel.") {
            DittoDropdown(
                selected = channel.colorSpace,
                options = ChannelColorSpace.entries,
                label = { it.label },
                onSelect = { cs -> onUpdate(channel.copy(colorSpace = cs)) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("Default Value", "Initial neutral value for unpainted areas of this channel.") {
            DpiMatchedSlider(
                value = channel.defaultValue,
                range = 0.0..1.0,
                onChange = { v -> onUpdate(channel.copy(defaultValue = v)) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddCustomChannelDialog(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(MODAL_CORNER)
    var name by remember { mutableStateOf("") }
    var format by remember { mutableStateOf(ChannelDataFormat.L16F) }
    var defaultVal by remember { mutableFloatStateOf(0f) }

    fun submit() {
        val clean = name.trim()
        if (clean.isEmpty()) return
        doc.addDocumentCustomChannel(clean, format, defaultVal)
        doc.addChannelDialogOpen = false
    }

    ModalBackdrop(onDismiss = { doc.addChannelDialogOpen = false }) {
        Column(
            modifier = Modifier
                .width(SMALL_DIALOG_WIDTH)
                .clip(shape)
                .background(colors.panel)
                .border(1.dp, colors.borderStrong, shape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label("Add Channel", style = type.heading, color = colors.accent)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val chipShape = RoundedCornerShape(5.dp)
                for (preset in PRESET_CHANNELS) {
                    val already = doc.state.projectSettings.channels.any { it.name.equals(preset, ignoreCase = true) }
                    if (!already) {
                        val hover = rememberHover()
                        Box(
                            modifier = Modifier
                                .clip(chipShape)
                                .background(if (hover.hovered) colors.hover else colors.field)
                                .border(1.dp, colors.border, chipShape)
                                .hoverable(hover.source)
                                .clickable(hover.source, indication = null) { name = preset }
                                .pointerHoverIcon(PointerIcon.Hand)
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Label(preset, style = type.small, color = colors.text)
                        }
                    }
                }
            }
            TippedFieldRow("Name", "Unique name for the new custom channel.") {
                TextInput(
                    value = name,
                    onCommit = { name = it },
                    placeholder = "Subsurface, Coat, Opacity...",
                    modifier = Modifier.weight(1f).trackFocusedInput(),
                )
            }
            TippedFieldRow("Format", "Bit depth and layout for this channel.") {
                DittoDropdown(
                    selected = format,
                    options = ChannelDataFormat.entries,
                    label = { it.label },
                    onSelect = { format = it },
                    modifier = Modifier.weight(1f),
                )
            }
            TippedFieldRow("Default", "Default scalar value for unpainted texels.") {
                DpiMatchedSlider(defaultVal, 0.0..1.0, { defaultVal = it }, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DialogActionButton("Cancel", primary = false) { doc.addChannelDialogOpen = false }
                Spacer(Modifier.width(8.dp))
                DialogActionButton("Add Channel", primary = true, enabled = name.isNotBlank(), onClick = ::submit)
            }
        }
    }
}

@Composable
private fun DeleteChannelConfirmDialog(doc: Ditto3dDocument, channelName: String) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(MODAL_CORNER)

    ModalBackdrop(onDismiss = { doc.pendingDeleteChannel = null }) {
        Column(
            modifier = Modifier
                .width(SMALL_DIALOG_WIDTH)
                .clip(shape)
                .background(colors.panel)
                .border(1.dp, colors.borderStrong, shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Label("Delete Custom Channel", style = type.heading, color = colors.error)
            Label(
                "Delete custom channel \"$channelName\" from this document? Any paint stored on this channel will be removed.",
                style = type.body,
                color = colors.textSecondary,
                maxLines = 4,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DialogActionButton("Cancel", primary = false) { doc.pendingDeleteChannel = null }
                Spacer(Modifier.width(8.dp))
                DialogActionButton("Delete", primary = true, danger = true) {
                    doc.deleteDocumentCustomChannel(channelName)
                    doc.pendingDeleteChannel = null
                }
            }
        }
    }
}

@Composable
private fun SaveBrushPresetDialog(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(MODAL_CORNER)
    var name by remember { mutableStateOf(doc.activeBrushPresetName ?: "Custom Brush") }
    var includeChannels by remember { mutableStateOf(true) }

    ModalBackdrop(onDismiss = { doc.saveBrushDialogOpen = false }) {
        Column(
            modifier = Modifier
                .width(SMALL_DIALOG_WIDTH)
                .clip(shape)
                .background(colors.panel)
                .border(1.dp, colors.borderStrong, shape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label("Save Brush Preset", style = type.heading, color = colors.accent)
            TippedFieldRow("Name", "Preset name saved to your brush library.") {
                TextInput(
                    value = name,
                    onCommit = { name = it },
                    placeholder = "My Brush",
                    modifier = Modifier.weight(1f).trackFocusedInput(),
                )
            }
            TippedFieldRow("Save Channels", "Also store the current PBR channel values and active material link.") {
                Checkbox(includeChannels, onChange = { includeChannels = it })
            }
            doc.state.paintBrush.materialPresetName?.let { matRef ->
                Label("Linked Material: $matRef", style = type.small, color = colors.textMuted)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DialogActionButton("Cancel", primary = false) { doc.saveBrushDialogOpen = false }
                Spacer(Modifier.width(8.dp))
                DialogActionButton("Save Brush", primary = true, enabled = name.isNotBlank()) {
                    val preset = BrushPreset.fromBrushState(name, doc.state.paintBrush, includeChannels)
                    doc.brushPresets.savePreset(preset)
                    doc.activeBrushPresetName = preset.name
                    doc.saveBrushDialogOpen = false
                    doc.announce("Saved brush \"${preset.name}\"")
                }
            }
        }
    }
}

@Composable
private fun SaveMaterialPresetDialog(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(MODAL_CORNER)
    val selectedLayer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }
    val fillLayerId = selectedLayer?.takeIf { it.kind == "Fill" }?.id
    val fillCfg = fillLayerId?.let { doc.paint.fillConfigFor(it) }
    val b = doc.state.paintBrush
    val initialName = fillCfg?.materialPresetName ?: b.materialPresetName ?: "Custom Material"
    var name by remember { mutableStateOf(initialName) }

    ModalBackdrop(onDismiss = { doc.saveMaterialDialogOpen = false }) {
        Column(
            modifier = Modifier
                .width(SMALL_DIALOG_WIDTH)
                .clip(shape)
                .background(colors.panel)
                .border(1.dp, colors.borderStrong, shape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label("Save Material Preset", style = type.heading, color = colors.accent)
            TippedFieldRow("Name", "Preset name saved to the Material Shelf.") {
                TextInput(
                    value = name,
                    onCommit = { name = it },
                    placeholder = "My Material",
                    modifier = Modifier.weight(1f).trackFocusedInput(),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DialogActionButton("Cancel", primary = false) { doc.saveMaterialDialogOpen = false }
                Spacer(Modifier.width(8.dp))
                DialogActionButton("Save Material", primary = true, enabled = name.isNotBlank()) {
                    val spec = if (fillCfg != null) {
                        MatSwatchSpec(fillCfg.baseR, fillCfg.baseG, fillCfg.baseB, fillCfg.metallic, fillCfg.roughness, fillCfg.height)
                    } else {
                        MatSwatchSpec(b.baseR, b.baseG, b.baseB, b.metallic, b.roughness, b.height)
                    }
                    val created = doc.paint.saveCurrentAsMaterial(spec, customName = name)
                    if (fillLayerId != null) {
                        doc.paint.updateFillLayer(fillLayerId) { it.copy(materialPresetName = created.name) }
                    } else {
                        doc.paint.loadPresetIntoBrush(created)
                    }
                    doc.saveMaterialDialogOpen = false
                    doc.announce("Saved material \"${created.name}\"")
                }
            }
        }
    }
}

@Composable
internal fun DialogActionButton(label: String, primary: Boolean, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(6.dp)
    val bg = when {
        !enabled -> colors.field.copy(alpha = 0.4f)
        danger -> if (hover.hovered) colors.error else colors.error.copy(alpha = 0.82f)
        primary -> if (hover.hovered) colors.accent else colors.selection
        hover.hovered -> colors.hover
        else -> colors.field
    }
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (primary && enabled) colors.accent else colors.border, shape)
            .hoverable(hover.source)
            .then(if (enabled) Modifier.clickable(hover.source, indication = null, onClick = onClick) else Modifier)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Label(label, style = type.small, color = if (enabled) colors.text else colors.textDisabled)
    }
}
