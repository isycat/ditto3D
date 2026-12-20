package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.isycat.ditto3d.core.BrushPreset
import com.isycat.ditto3d.core.ChannelColorSpace
import com.isycat.ditto3d.core.ChannelDataFormat
import com.isycat.ditto3d.core.ChannelSettings
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.NormalMixingMode
import com.isycat.ditto3d.viewport.DittoCapsuleSlider
import com.isycat.ditto3d.viewport.DittoPillDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.DittoSettingRow
import com.isycat.ditto3d.viewport.DittoSwitch
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.trackFocusedInput
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.Separator
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

internal enum class ProjectSettingsSection(val label: String, val icon: ImageVector) {
    General("General", Icons.Settings),
    Channels("Channels", Icons.Layers),
}

internal data class ProjectSettingsDialogState(
    val section: ProjectSettingsSection = ProjectSettingsSection.General,
    val focusedChannelId: String? = null,
)

private const val MODAL_Z = 30f
private const val SCRIM_ALPHA = 0.56f
private val MODAL_CORNER = 10.dp
private val PROJECT_DIALOG_WIDTH = 740.dp
private val PROJECT_DIALOG_HEIGHT = 540.dp
private val MEDIUM_DIALOG_WIDTH = 460.dp
private val SMALL_DIALOG_WIDTH = 420.dp
private val RAIL_WIDTH = 168.dp
private val RAIL_ROW_HEIGHT = 32.dp
private val DIALOG_INPUT_WIDTH = 196.dp
private val PRESET_CHANNELS = listOf("Opacity", "Subsurface", "Coat", "Anisotropy", "Sheen")
private val RESOLUTION_OPTIONS = listOf(512, 1024, 2048, 4096)
private val UDIM_OPTIONS = listOf(1, 2, 3, 4)
private const val MAX_SEAM_BLEND_PX = 8f
private const val PERCENT_SCALE = 100f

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
internal fun Ditto3dModalFrame(
    title: String,
    width: Dp,
    onClose: () -> Unit,
    height: Dp? = null,
    maxHeight: Dp? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(MODAL_CORNER)
    val sized = Modifier
        .width(width)
        .let { if (height != null) it.height(height) else it }
        .let { if (maxHeight != null) it.heightIn(max = maxHeight) else it }

    ModalBackdrop(onDismiss = onClose) {
        Column(
            modifier = sized
                .clip(shape)
                .background(colors.panel)
                .border(1.dp, colors.borderStrong, shape),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.header)
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(title, style = type.label, color = colors.text, modifier = Modifier.weight(1f))
                IconButton(Icons.Close, "Close", onClick = onClose)
            }
            Separator()
            content()
            if (footer != null) {
                Separator()
                footer()
            }
        }
    }
}

@Composable
internal fun DialogFooterBar(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun ProjectSettingsDialog(doc: Ditto3dDocument, dialogState: ProjectSettingsDialogState) {
    val colors = LocalColors.current
    val type = LocalType.current

    Ditto3dModalFrame(
        title = "Project Settings",
        width = PROJECT_DIALOG_WIDTH,
        height = PROJECT_DIALOG_HEIGHT,
        onClose = { doc.projectSettingsDialog = null },
    ) {
        Row(Modifier.weight(1f).fillMaxWidth().background(colors.panel)) {
            ProjectSettingsRail(
                selected = dialogState.section,
                onSelect = { sec -> doc.projectSettingsDialog = dialogState.copy(section = sec) },
            )
            Separator(vertical = true)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                HintedScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(16.dp)) {
                    when (dialogState.section) {
                        ProjectSettingsSection.General -> ProjectGeneralSection(doc)
                        ProjectSettingsSection.Channels -> ProjectChannelsSection(doc, dialogState.focusedChannelId)
                    }
                }
                Separator()
                Label(
                    "Saved with this project document.",
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = type.small,
                    color = colors.textMuted,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun ProjectSettingsRail(selected: ProjectSettingsSection, onSelect: (ProjectSettingsSection) -> Unit) {
    val colors = LocalColors.current
    val itemShape = RoundedCornerShape(6.dp)
    Column(
        modifier = Modifier
            .width(RAIL_WIDTH)
            .fillMaxHeight()
            .background(colors.header)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (sec in ProjectSettingsSection.entries) {
            val isSelected = selected == sec
            val hover = rememberHover()
            val tint = when {
                isSelected -> colors.accent
                hover.hovered -> colors.text
                else -> colors.textSecondary
            }
            val bg = when {
                isSelected -> colors.selection
                hover.hovered -> colors.hover
                else -> Color.Transparent
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(RAIL_ROW_HEIGHT)
                    .clip(itemShape)
                    .background(bg)
                    .hoverable(hover.source)
                    .clickable(hover.source, indication = null) { onSelect(sec) }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(sec.icon, tint = tint)
                Label(sec.label, color = if (isSelected) colors.accent else colors.text, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ProjectGeneralSection(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    val ps = doc.state.projectSettings
    val brush = doc.state.paintBrush
    val unitOptions: List<LengthUnit?> = listOf(null) + LengthUnit.METRIC_OPTIONS

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label("General", style = type.heading, color = colors.text)
        DittoSettingRow(
            label = "Document Units",
            description = "Per-document display unit override (Default inherits Preferences).",
        ) {
            DittoPillSegmented(
                selected = ps.lengthUnitOverride,
                options = unitOptions,
                label = { it?.suffix ?: "Default" },
                onSelect = { unit -> doc.updateProjectSettings { it.copy(lengthUnitOverride = unit) } },
            )
        }
        Separator()
        DittoSettingRow(
            label = "Normal Format",
            description = "Tangent-space green channel polarity for baked and exported normal maps.",
        ) {
            DittoPillSegmented(
                selected = ps.normalMapFormat,
                options = NormalMapFormat.entries,
                label = { it.label },
                onSelect = { fmt -> doc.updateProjectSettings { it.copy(normalMapFormat = fmt) } },
            )
        }
        DittoSettingRow(
            label = "Normal Mixing",
            description = "How height-to-normal details combine with underlying normal layers.",
        ) {
            DittoPillSegmented(
                selected = ps.normalMixing,
                options = NormalMixingMode.entries,
                label = { it.label },
                onSelect = { mode -> doc.updateProjectSettings { it.copy(normalMixing = mode) } },
            )
        }
        Separator()
        DittoSettingRow(
            label = "Texture Size",
            description = "Working pixel resolution per texture tile for painted material layers.",
        ) {
            DittoPillDropdown(
                selected = brush.textureResolution,
                options = RESOLUTION_OPTIONS,
                label = { "$it\u00D7$it px" },
                onSelect = { res -> doc.paint.reprojectActiveResolution(res) },
            )
        }
        DittoSettingRow(
            label = "UDIM Tiles",
            description = "Maximum number of UDIM texture tiles allowed for this document.",
        ) {
            DittoPillDropdown(
                selected = doc.state.uvPrefs.udimTiles,
                options = UDIM_OPTIONS,
                label = { if (it == 1) "1 Tile (Standard)" else "$it Tiles" },
                onSelect = { tiles -> doc.state = doc.state.copy(uvPrefs = doc.state.uvPrefs.copy(udimTiles = tiles)) },
            )
        }
        DittoSettingRow(
            label = "Seam Blend",
            description = "Cross-seam feathering radius in texels applied along UV island edges.",
        ) {
            DittoCapsuleSlider(
                value = brush.seamBlendPx.toFloat(),
                range = 0f..MAX_SEAM_BLEND_PX,
                onChange = { v -> doc.paint.setSeamBlendPx(v.toInt()) },
                formatValue = { "${it.toInt()} px" },
            )
        }
    }
}

@Composable
private fun ProjectChannelsSection(doc: Ditto3dDocument, focusedChannelId: String?) {
    val colors = LocalColors.current
    val type = LocalType.current
    val channels = doc.state.projectSettings.channels

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
    val bgCol = if (highlighted) colors.selection.copy(alpha = 0.40f) else colors.header

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgCol)
            .border(1.dp, borderCol, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label(channel.name, style = type.heading, color = colors.text, modifier = Modifier.weight(1f))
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
        Separator()
        DittoSettingRow(
            label = "Data Format",
            description = "Bit depth and scalar/RGB layout stored for this channel.",
        ) {
            DittoPillDropdown(
                selected = channel.format,
                options = ChannelDataFormat.entries,
                label = { it.label },
                onSelect = { fmt ->
                    val cs = if (fmt == ChannelDataFormat.Srgb8) ChannelColorSpace.Srgb else ChannelColorSpace.Linear
                    onUpdate(channel.copy(format = fmt, colorSpace = cs))
                },
            )
        }
        DittoSettingRow(
            label = "Color Space",
            description = "Encoding used when reading and exporting this channel.",
        ) {
            DittoPillSegmented(
                selected = channel.colorSpace,
                options = ChannelColorSpace.entries,
                label = { it.label },
                onSelect = { cs -> onUpdate(channel.copy(colorSpace = cs)) },
            )
        }
        DittoSettingRow(
            label = "Default Value",
            description = "Initial neutral value for unpainted areas of this channel.",
        ) {
            DittoCapsuleSlider(
                value = channel.defaultValue,
                range = 0f..1f,
                onChange = { v -> onUpdate(channel.copy(defaultValue = v)) },
                formatValue = { "${(it * PERCENT_SCALE).toInt()}%" },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddCustomChannelDialog(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    var name by remember { mutableStateOf("") }
    var format by remember { mutableStateOf(ChannelDataFormat.L16F) }
    var defaultVal by remember { mutableFloatStateOf(0f) }

    fun submit() {
        val clean = name.trim()
        if (clean.isEmpty()) return
        doc.addDocumentCustomChannel(clean, format, defaultVal)
        doc.addChannelDialogOpen = false
    }

    Ditto3dModalFrame(
        title = "Add Channel",
        width = MEDIUM_DIALOG_WIDTH,
        onClose = { doc.addChannelDialogOpen = false },
        footer = {
            DialogFooterBar {
                DialogActionButton("Cancel", primary = false) { doc.addChannelDialogOpen = false }
                DialogActionButton("Add Channel", primary = true, enabled = name.isNotBlank(), onClick = ::submit)
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val availablePresets = PRESET_CHANNELS.filter { preset ->
                doc.state.projectSettings.channels.none { it.name.equals(preset, ignoreCase = true) }
            }
            if (availablePresets.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val chipShape = RoundedCornerShape(5.dp)
                    for (preset in availablePresets) {
                        val hover = rememberHover()
                        Box(
                            modifier = Modifier
                                .clip(chipShape)
                                .background(if (hover.hovered) colors.hover else colors.field)
                                .border(1.dp, colors.border, chipShape)
                                .hoverable(hover.source)
                                .clickable(hover.source, indication = null) { name = preset }
                                .pointerHoverIcon(PointerIcon.Hand)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Label(preset, style = type.small, color = colors.text)
                        }
                    }
                }
            }
            DittoSettingRow(label = "Name", description = "Unique name for the new custom channel.") {
                TextInput(
                    value = name,
                    onCommit = { name = it },
                    placeholder = "Subsurface, Coat, Opacity...",
                    modifier = Modifier.width(DIALOG_INPUT_WIDTH).trackFocusedInput(),
                )
            }
            DittoSettingRow(label = "Format", description = "Bit depth and layout for this channel.") {
                DittoPillDropdown(
                    selected = format,
                    options = ChannelDataFormat.entries,
                    label = { it.label },
                    onSelect = { format = it },
                )
            }
            DittoSettingRow(label = "Default", description = "Default scalar value for unpainted texels.") {
                DittoCapsuleSlider(
                    value = defaultVal,
                    range = 0f..1f,
                    onChange = { defaultVal = it },
                    formatValue = { "${(it * PERCENT_SCALE).toInt()}%" },
                )
            }
        }
    }
}

@Composable
private fun DeleteChannelConfirmDialog(doc: Ditto3dDocument, channelName: String) {
    val colors = LocalColors.current
    val type = LocalType.current

    Ditto3dModalFrame(
        title = "Delete Custom Channel",
        width = SMALL_DIALOG_WIDTH,
        onClose = { doc.pendingDeleteChannel = null },
        footer = {
            DialogFooterBar {
                DialogActionButton("Cancel", primary = false) { doc.pendingDeleteChannel = null }
                DialogActionButton("Delete", primary = true, danger = true) {
                    doc.deleteDocumentCustomChannel(channelName)
                    doc.pendingDeleteChannel = null
                }
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Label(
                "Delete custom channel \"$channelName\" from this document? Any paint stored on this channel will be removed.",
                style = type.body,
                color = colors.textSecondary,
                maxLines = 4,
            )
        }
    }
}

@Composable
private fun SaveBrushPresetDialog(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    var name by remember { mutableStateOf(doc.activeBrushPresetName ?: "Custom Brush") }
    var includeChannels by remember { mutableStateOf(true) }

    Ditto3dModalFrame(
        title = "Save Brush Preset",
        width = SMALL_DIALOG_WIDTH,
        onClose = { doc.saveBrushDialogOpen = false },
        footer = {
            DialogFooterBar {
                DialogActionButton("Cancel", primary = false) { doc.saveBrushDialogOpen = false }
                DialogActionButton("Save Brush", primary = true, enabled = name.isNotBlank()) {
                    val preset = BrushPreset.fromBrushState(name, doc.state.paintBrush, includeChannels)
                    doc.brushPresets.savePreset(preset)
                    doc.activeBrushPresetName = preset.name
                    doc.saveBrushDialogOpen = false
                    doc.announce("Saved brush \"${preset.name}\"")
                }
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DittoSettingRow(label = "Name", description = "Preset name saved to your brush library.") {
                TextInput(
                    value = name,
                    onCommit = { name = it },
                    placeholder = "My Brush",
                    modifier = Modifier.width(DIALOG_INPUT_WIDTH).trackFocusedInput(),
                )
            }
            DittoSettingRow(
                label = "Save Channels",
                description = "Also store the current PBR channel values and active material link.",
            ) {
                DittoSwitch(checked = includeChannels, onCheckedChange = { includeChannels = it })
            }
            doc.state.paintBrush.materialPresetName?.let { matRef ->
                Label("Linked Material: $matRef", style = type.small, color = colors.textMuted)
            }
        }
    }
}

@Composable
private fun SaveMaterialPresetDialog(doc: Ditto3dDocument) {
    val selectedLayer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }
    val fillLayerId = selectedLayer?.takeIf { it.kind == "Fill" }?.id
    val fillCfg = fillLayerId?.let { doc.paint.fillConfigFor(it) }
    val b = doc.state.paintBrush
    val initialName = fillCfg?.materialPresetName ?: b.materialPresetName ?: "Custom Material"
    var name by remember { mutableStateOf(initialName) }

    Ditto3dModalFrame(
        title = "Save Material Preset",
        width = SMALL_DIALOG_WIDTH,
        onClose = { doc.saveMaterialDialogOpen = false },
        footer = {
            DialogFooterBar {
                DialogActionButton("Cancel", primary = false) { doc.saveMaterialDialogOpen = false }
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
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            DittoSettingRow(label = "Name", description = "Preset name saved to the Material Shelf.") {
                TextInput(
                    value = name,
                    onCommit = { name = it },
                    placeholder = "My Material",
                    modifier = Modifier.width(DIALOG_INPUT_WIDTH).trackFocusedInput(),
                )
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
