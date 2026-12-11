package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.ParticleBrushKind
import com.isycat.ditto3d.core.SymmetryLinkMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.ChannelChipItem
import com.isycat.ditto3d.viewport.ChannelToggleChips
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.FlatSegmentItem
import com.isycat.ditto3d.viewport.FlatSegmentedRail
import com.isycat.ditto3d.viewport.HsvColorFieldRow
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.Checkbox
import toolkit.ui.FieldRow
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

private val BLEND_MODE_NAMES = listOf("Normal", "Multiply", "Screen", "Overlay", "Add")

/**
 * Substance Painter-grade Paint Mode Inspector:
 * - **Paint Brush** (immediately visible at top): Radius, Strength, Flow, Falloff, Spacing,
 *   Front Faces Only, Material Shelf, HSV color picker, PBR sliders, and active PBR channels
 * - **Layers Stack**: Fill/Paint layers, blend modes, opacity, smart masks, and editable/deletable custom channels
 * - **Fill Properties** (when a Fill layer is selected): Material Shelf + Uniform PBR + HSV color picker
 * - **Unified Symmetry**: Linked to Scene / Custom / Off with X/Y/Z, Radial, Origin, and Reset
 */
@Composable
internal fun PaintBrushPanelSections(doc: Ditto3dDocument) {
    PaintBrushSection(doc)
    PaintSymmetrySection(doc)
}

@Composable
internal fun PaintLayersPanelSections(doc: Ditto3dDocument) {
    PaintLayersSection(doc)
    val selectedLayer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }
    if (selectedLayer != null && selectedLayer.kind == "Fill") {
        FillLayerPropertiesSection(doc, selectedLayer.id)
    }
}

@Composable
internal fun PaintStudioSections(doc: Ditto3dDocument) {
    PaintBrushPanelSections(doc)
    PaintLayersPanelSections(doc)
}

@Composable
private fun PaintLayersSection(doc: Ditto3dDocument) {
    var newChannelName by remember { mutableStateOf("") }
    var maskMenuOpen by remember { mutableStateOf(false) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var exportMenuOpen by remember { mutableStateOf(false) }
    val selectedLayer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }

    InspectorSection(title = Ditto3dStrings.paintSectionLayers(), icon = Icons.Layers) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(Icons.Plus, Ditto3dStrings.paintAddFill(), size = 24.dp) { doc.paint.addFillLayer() }
            IconButton(Icons.Paint, Ditto3dStrings.paintAddPaint(), size = 24.dp) { doc.paint.addPaintLayer() }
            Box {
                IconButton(
                    Icons.Filter,
                    Ditto3dStrings.paintToolMask(),
                    size = 24.dp,
                    selected = maskMenuOpen,
                    enabled = selectedLayer != null,
                ) { maskMenuOpen = true }
                if (maskMenuOpen && selectedLayer != null) {
                    ActionBarPopupMenu(
                        onDismiss = { maskMenuOpen = false },
                        items = listOf(
                            MenuItem(Ditto3dStrings.paintMaskWhite()) { doc.paint.addMaskFill(selectedLayer.id, white = true) },
                            MenuItem(Ditto3dStrings.paintMaskBlack()) { doc.paint.addMaskFill(selectedLayer.id, white = false) },
                            MenuItem.SEPARATOR,
                            MenuItem(Ditto3dStrings.paintAddCurvatureMask()) { doc.paint.addSmartMask(selectedLayer.id, "curvature") },
                            MenuItem(Ditto3dStrings.paintAddAoMask()) { doc.paint.addSmartMask(selectedLayer.id, "ao") },
                            MenuItem(Ditto3dStrings.paintMaskNoise()) { Ditto3dRound3Actions.addNoiseMask(doc, selectedLayer.id) },
                            MenuItem.SEPARATOR,
                            MenuItem(Ditto3dStrings.paintMaskInvert()) { doc.paint.invertLayerMask(selectedLayer.id) },
                            MenuItem(Ditto3dStrings.paintMaskClear()) { doc.paint.clearLayerMask(selectedLayer.id) },
                        ),
                    )
                }
            }
            Box {
                IconButton(
                    Icons.Smooth,
                    Ditto3dStrings.paintLayerFilters(),
                    size = 24.dp,
                    selected = filterMenuOpen,
                    enabled = selectedLayer != null,
                ) { filterMenuOpen = true }
                if (filterMenuOpen && selectedLayer != null) {
                    ActionBarPopupMenu(
                        onDismiss = { filterMenuOpen = false },
                        items = listOf(
                            MenuItem(Ditto3dStrings.paintFilterLevels()) {
                                Ditto3dRound3Actions.applyLayerFilter(doc, selectedLayer.id, 0)
                            },
                            MenuItem(Ditto3dStrings.paintFilterHsl()) { Ditto3dRound3Actions.applyLayerFilter(doc, selectedLayer.id, 1) },
                            MenuItem(Ditto3dStrings.paintFilterBlur()) { Ditto3dRound3Actions.applyLayerFilter(doc, selectedLayer.id, 2) },
                            MenuItem(Ditto3dStrings.paintFilterSharpen()) {
                                Ditto3dRound3Actions.applyLayerFilter(doc, selectedLayer.id, 3)
                            },
                            MenuItem(Ditto3dStrings.paintFilterInvert()) {
                                Ditto3dRound3Actions.applyLayerFilter(doc, selectedLayer.id, 4)
                            },
                            MenuItem.SEPARATOR,
                            MenuItem(Ditto3dStrings.paintFilterClear()) {
                                Ditto3dRound3Actions.applyLayerFilter(doc, selectedLayer.id, -1)
                            },
                        ),
                    )
                }
            }
            IconButton(Icons.Duplicate, Ditto3dStrings.paintLayerDuplicate(), size = 24.dp, enabled = selectedLayer != null) {
                selectedLayer?.let { doc.paint.duplicateActiveLayer(it.id) }
            }
            IconButton(Icons.Tools, Ditto3dStrings.materialBakeMaps(), size = 24.dp) { doc.studio.bakeMaterialMaps() }
            Box {
                IconButton(Icons.Link, Ditto3dStrings.paintExportMaps(), size = 24.dp, selected = exportMenuOpen) {
                    exportMenuOpen = true
                }
                if (exportMenuOpen) {
                    ActionBarPopupMenu(
                        onDismiss = { exportMenuOpen = false },
                        items = listOf(
                            MenuItem(Ditto3dStrings.paintExportPng()) { doc.paint.exportPbrMaps() },
                            MenuItem(Ditto3dStrings.paintExportExr()) { Ditto3dRound2Actions.exportPbrExr(doc) },
                        ),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(
                Icons.Trash,
                Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()),
                size = 24.dp,
                enabled = selectedLayer != null,
            ) {
                selectedLayer?.let { doc.paint.removeLayer(it.id) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val layers = doc.materialLayers
            for (revIdx in layers.indices.reversed()) {
                val layer = layers[revIdx]
                PaintLayerRow(
                    doc = doc,
                    layer = layer,
                    stackIndex = revIdx,
                    canMoveUp = revIdx < layers.lastIndex,
                    canMoveDown = revIdx > 0,
                )
            }
        }
        if (selectedLayer != null) {
            FieldRow(Ditto3dStrings.paintBlendMode()) {
                DittoDropdown(
                    selected = selectedLayer.blendMode.coerceIn(0, BLEND_MODE_NAMES.lastIndex),
                    options = BLEND_MODE_NAMES.indices.toList(),
                    label = { BLEND_MODE_NAMES[it] },
                    onSelect = { mode -> doc.paint.updateLayerProps(selectedLayer.id, selectedLayer.opacity, mode) },
                    modifier = Modifier.weight(1f),
                )
            }
            FieldRow(Ditto3dStrings.paintOpacity()) {
                DpiMatchedSlider(
                    value = selectedLayer.opacity,
                    range = 0.0..1.0,
                    onChange = { op -> doc.paint.updateLayerProps(selectedLayer.id, op, selectedLayer.blendMode) },
                    modifier = Modifier.weight(1f),
                )
            }
            LayerChannelToggleRow(doc, selectedLayer.id)
        }
        Spacer(Modifier.height(4.dp))
        FieldRow(Ditto3dStrings.paintCustomChannels()) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextInput(
                    value = newChannelName,
                    onCommit = { name ->
                        if (name.isNotBlank()) {
                            doc.paint.registerCustomChannel(name)
                            newChannelName = ""
                        }
                    },
                    placeholder = "Subsurface, Coat...",
                    modifier = Modifier.weight(1f),
                )
                IconButton(Icons.Plus, Ditto3dStrings.paintAddCustomChannel(), size = 22.dp) {
                    val chosen = newChannelName.ifBlank { "Custom ${doc.paint.customChannels.size + 1}" }
                    doc.paint.registerCustomChannel(chosen)
                    newChannelName = ""
                }
            }
        }
        if (doc.paint.customChannels.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (channelName in doc.paint.customChannels.toList()) {
                    CustomChannelRow(
                        name = channelName,
                        onRename = { next -> doc.paint.renameCustomChannel(channelName, next) },
                        onDelete = { doc.paint.removeCustomChannel(channelName) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomChannelRow(name: String, onRename: (String) -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextInput(
            value = name,
            onCommit = onRename,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            icon = Icons.Trash,
            tooltip = Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()),
            size = 20.dp,
            iconSize = 12.dp,
            onClick = onDelete,
        )
    }
}

@Composable
private fun FillLayerPropertiesSection(doc: Ditto3dDocument, layerId: Int) {
    val cfg = doc.paint.fillConfigFor(layerId)

    InspectorSection(title = Ditto3dStrings.paintFillProperties(), icon = Icons.Layers) {
        MaterialShelfFieldRow(
            selectedName = cfg.materialPresetName,
            uniformColor = Color(cfg.baseR.coerceIn(0f, 1f), cfg.baseG.coerceIn(0f, 1f), cfg.baseB.coerceIn(0f, 1f)),
            onSelect = { chosen ->
                doc.paint.updateFillLayer(layerId) { it.copy(materialPresetName = chosen) }
            },
            onEditMaterial = {
                cfg.materialPresetName?.let { name -> doc.state = doc.state.copy(activeMaterialName = name) }
                doc.studio.openActiveMaterialInEditor()
            },
            onNewMaterial = { doc.paint.createAndEditNewMaterial() },
            onSaveCurrent = {
                val created = doc.paint.saveCurrentAsMaterial(
                    MatSwatchSpec(cfg.baseR, cfg.baseG, cfg.baseB, cfg.metallic, cfg.roughness, cfg.height),
                )
                doc.paint.updateFillLayer(layerId) { it.copy(materialPresetName = created.name) }
            },
        )
        FieldRow(Ditto3dStrings.paintProjection()) {
            DittoDropdown(
                selected = cfg.projection,
                options = FillProjectionKind.entries,
                label = { it.name },
                onSelect = { proj -> doc.paint.updateFillLayer(layerId) { it.copy(projection = proj) } },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.paintTiling()) {
            DpiMatchedSlider(cfg.tiling, 0.25..16.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(tiling = v) }
            }, Modifier.weight(1f))
        }
        if (cfg.materialPresetName == null) {
            HsvColorFieldRow(
                label = Ditto3dStrings.channelBaseColor(),
                r = cfg.baseR,
                g = cfg.baseG,
                b = cfg.baseB,
                onChange = { r, g, b -> doc.paint.updateFillLayer(layerId) { it.copy(baseR = r, baseG = g, baseB = b) } },
            )
            FieldRow(Ditto3dStrings.channelRoughness()) {
                DpiMatchedSlider(cfg.roughness, 0.02..1.0, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(roughness = v) }
                }, Modifier.weight(1f))
            }
            FieldRow(Ditto3dStrings.channelMetallic()) {
                DpiMatchedSlider(cfg.metallic, 0.0..1.0, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(metallic = v) }
                }, Modifier.weight(1f))
            }
            FieldRow(Ditto3dStrings.channelHeight()) {
                DpiMatchedSlider(cfg.height, -1.0..1.0, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(height = v) }
                }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PaintLayerRow(doc: Ditto3dDocument, layer: MaterialLayerItem, stackIndex: Int, canMoveUp: Boolean, canMoveDown: Boolean) {
    val colors = LocalColors.current
    val hover = rememberHover()
    val selected = doc.activePaintLayerId == layer.id
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(Metrics.rowHeight + 2.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null) { doc.activePaintLayerId = layer.id }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(
            icon = if (layer.visible) Icons.Eye else Icons.EyeOff,
            tooltip = null,
            tint = if (layer.visible) colors.textSecondary else colors.textDisabled,
            size = 20.dp,
            iconSize = 12.dp,
            onClick = { doc.paint.toggleLayerVisible(layer.id) },
        )
        PaintLayerSwatch(doc, layer)
        Label(layer.name, color = if (layer.visible) colors.text else colors.textMuted, modifier = Modifier.weight(1f))
        Label(layer.kind, style = LocalType.current.small, color = colors.textMuted)
        IconButton(Icons.Up, null, size = 18.dp, iconSize = 11.dp, enabled = canMoveUp) {
            doc.paint.moveLayer(stackIndex, stackIndex + 1)
        }
        IconButton(Icons.ChevronDown, null, size = 18.dp, iconSize = 11.dp, enabled = canMoveDown) {
            doc.paint.moveLayer(stackIndex, stackIndex - 1)
        }
    }
}

@Composable
private fun PaintLayerSwatch(doc: Ditto3dDocument, layer: MaterialLayerItem) {
    val colors = LocalColors.current
    val swatchColor = if (layer.kind == "Fill") {
        val cfg = doc.paint.fillConfigFor(layer.id)
        Color(cfg.baseR.coerceIn(0f, 1f), cfg.baseG.coerceIn(0f, 1f), cfg.baseB.coerceIn(0f, 1f))
    } else {
        val b = doc.state.paintBrush
        Color(b.baseR.coerceIn(0f, 1f), b.baseG.coerceIn(0f, 1f), b.baseB.coerceIn(0f, 1f))
    }
    Box(
        modifier = Modifier
            .size(14.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(swatchColor)
            .border(1.dp, if (layer.kind == "Paint") colors.accent else colors.border, RoundedCornerShape(3.dp)),
    )
}

@Composable
private fun PaintBrushSection(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush

    InspectorSection(title = Ditto3dStrings.paintSectionBrush(), icon = Icons.Paint) {
        if (brush.tool == PaintToolKind.MaskPaint) {
            FieldRow(Ditto3dStrings.paintToolMask()) {
                FlatSegmentedRail(Modifier.weight(1f)) {
                    FlatSegmentItem(Ditto3dStrings.paintMaskPaintWhite(), brush.maskPaintWhite) {
                        doc.paint.updateBrush { it.copy(maskPaintWhite = true) }
                    }
                    FlatSegmentItem(Ditto3dStrings.paintMaskPaintBlack(), !brush.maskPaintWhite) {
                        doc.paint.updateBrush { it.copy(maskPaintWhite = false) }
                    }
                }
            }
        }
        if (brush.tool == PaintToolKind.Particle) {
            FieldRow(Ditto3dStrings.paintToolParticle()) {
                DittoDropdown(
                    selected = brush.particleKind,
                    options = ParticleBrushKind.entries,
                    label = { kind ->
                        when (kind) {
                            ParticleBrushKind.RainDrips -> Ditto3dStrings.particleRain()
                            ParticleBrushKind.Leaks -> Ditto3dStrings.particleLeaks()
                            ParticleBrushKind.Dust -> Ditto3dStrings.particleDust()
                            ParticleBrushKind.Fracture -> Ditto3dStrings.particleFracture()
                        }
                    },
                    onSelect = { kind -> doc.paint.updateBrush { it.copy(particleKind = kind) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        FieldRow(Ditto3dStrings.brushRadius()) {
            DpiMatchedSlider(brush.radius, 0.03..2.5, { v -> doc.paint.updateBrush { it.copy(radius = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.brushStrength()) {
            DpiMatchedSlider(brush.strength, 0.05..1.0, { v -> doc.paint.updateBrush { it.copy(strength = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.brushFlow()) {
            DpiMatchedSlider(brush.flow, 0.05..1.0, { v -> doc.paint.updateBrush { it.copy(flow = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.brushFalloff()) {
            DittoDropdown(
                selected = FalloffCurve.entries.getOrElse(brush.falloffOrdinal) { FalloffCurve.Smooth },
                options = FalloffCurve.entries,
                label = { it.name },
                onSelect = { curve -> doc.paint.updateBrush { it.copy(falloffOrdinal = curve.ordinal) } },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.brushSpacing()) {
            DpiMatchedSlider(brush.spacing, 0.04..0.60, { v -> doc.paint.updateBrush { it.copy(spacing = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.brushFrontFaces()) {
            Checkbox(brush.frontFacesOnly, onChange = { on -> doc.paint.updateBrush { it.copy(frontFacesOnly = on) } })
        }
        MaterialShelfFieldRow(
            selectedName = brush.materialPresetName,
            uniformColor = Color(brush.baseR.coerceIn(0f, 1f), brush.baseG.coerceIn(0f, 1f), brush.baseB.coerceIn(0f, 1f)),
            onSelect = { chosen ->
                if (chosen == null) {
                    doc.paint.updateBrush { it.copy(materialPresetName = null) }
                } else {
                    doc.paint.loadPresetIntoBrush(DittoMatRegistry.findByName(chosen))
                }
            },
            onEditMaterial = {
                brush.materialPresetName?.let { name -> doc.state = doc.state.copy(activeMaterialName = name) }
                doc.studio.openActiveMaterialInEditor()
            },
            onNewMaterial = { doc.paint.createAndEditNewMaterial() },
            onSaveCurrent = {
                val created = doc.paint.saveCurrentAsMaterial(
                    MatSwatchSpec(brush.baseR, brush.baseG, brush.baseB, brush.metallic, brush.roughness, brush.height),
                )
                doc.paint.loadPresetIntoBrush(created)
            },
        )
        if (brush.materialPresetName != null) {
            FieldRow(Ditto3dStrings.paintTiling()) {
                DpiMatchedSlider(brush.materialTiling, 0.25..16.0, { v ->
                    doc.paint.updateBrush { it.copy(materialTiling = v) }
                }, Modifier.weight(1f))
            }
            FieldRow(Ditto3dStrings.paintAlignment()) {
                DittoDropdown(
                    selected = brush.alignmentMode,
                    options = BrushAlignmentMode.entries,
                    label = ::brushAlignmentLabel,
                    onSelect = { mode -> doc.paint.updateBrush { it.copy(alignmentMode = mode) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        HsvColorFieldRow(
            label = Ditto3dStrings.channelBaseColor(),
            r = brush.baseR,
            g = brush.baseG,
            b = brush.baseB,
            onChange = { r, g, b ->
                doc.paint.updateBrush { it.copy(materialPresetName = null, baseR = r, baseG = g, baseB = b) }
            },
        )
        FieldRow(Ditto3dStrings.channelRoughness()) {
            DpiMatchedSlider(brush.roughness, 0.02..1.0, { v -> doc.paint.updateBrush { it.copy(roughness = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.channelMetallic()) {
            DpiMatchedSlider(brush.metallic, 0.0..1.0, { v -> doc.paint.updateBrush { it.copy(metallic = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.channelHeight()) {
            DpiMatchedSlider(brush.height, -1.0..1.0, { v -> doc.paint.updateBrush { it.copy(height = v) } }, Modifier.weight(1f))
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label(Ditto3dStrings.paintChannels(), style = LocalType.current.small, color = LocalColors.current.textSecondary)
            ChannelToggleRow(brush) { next -> doc.paint.updateBrush { next } }
        }
    }
}

@Composable
private fun PaintSymmetrySection(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    val active = brush.effectiveSymmetry(doc.state.sceneSymmetry)
    SymmetryInspectorSection(
        doc = doc,
        linkMode = brush.symmetryLink,
        onChangeLinkMode = { mode -> doc.paint.updateBrush { it.copy(symmetryLink = mode) } },
        activeSettings = active,
        onUpdateSettings = { transform ->
            if (brush.symmetryLink == SymmetryLinkMode.Linked) {
                doc.state = doc.state.copy(sceneSymmetry = transform(doc.state.sceneSymmetry))
            } else {
                doc.paint.updateBrush { it.copy(customSymmetry = transform(it.customSymmetry)) }
            }
        },
    )
}

private const val ALL_PBR_CHANNELS_MASK = 0x1F
private const val BIT_BASE = 1
private const val BIT_METALLIC = 2
private const val BIT_ROUGHNESS = 4
private const val BIT_HEIGHT = 8
private const val BIT_EMISSIVE = 16
private const val CH_BASE = 0
private const val CH_METALLIC = 1
private const val CH_ROUGHNESS = 2
private const val CH_HEIGHT = 3
private const val CH_EMISSIVE = 5

@Composable
private fun LayerChannelToggleRow(doc: Ditto3dDocument, layerId: Int) {
    val colors = LocalColors.current
    val mask = doc.layerChannelMasks[layerId] ?: ALL_PBR_CHANNELS_MASK
    fun toggle(bit: Int, channelId: Int) {
        val nextOn = (mask and bit) == 0
        doc.layerChannelMasks[layerId] = if (nextOn) mask or bit else mask and bit.inv()
        Ditto3dRound2Actions.setPaintLayerChannel(doc, layerId, channelId, nextOn)
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label(Ditto3dStrings.paintLayerChannels(), style = LocalType.current.small, color = colors.textSecondary)
        ChannelToggleChips(
            items = listOf(
                ChannelChipItem(Ditto3dStrings.channelBaseColor(), (mask and BIT_BASE) != 0, colors.accent) { toggle(BIT_BASE, CH_BASE) },
                ChannelChipItem(Ditto3dStrings.channelRoughness(), (mask and BIT_ROUGHNESS) != 0, colors.axisY) {
                    toggle(BIT_ROUGHNESS, CH_ROUGHNESS)
                },
                ChannelChipItem(Ditto3dStrings.channelMetallic(), (mask and BIT_METALLIC) != 0, colors.axisZ) {
                    toggle(BIT_METALLIC, CH_METALLIC)
                },
                ChannelChipItem(Ditto3dStrings.channelHeight(), (mask and BIT_HEIGHT) != 0, colors.warning) {
                    toggle(BIT_HEIGHT, CH_HEIGHT)
                },
                ChannelChipItem(Ditto3dStrings.channelEmissive(), (mask and BIT_EMISSIVE) != 0, colors.axisX) {
                    toggle(BIT_EMISSIVE, CH_EMISSIVE)
                },
            ),
        )
    }
}

@Composable
private fun ChannelToggleRow(brush: PaintBrushState, onUpdate: (PaintBrushState) -> Unit) {
    val colors = LocalColors.current
    ChannelToggleChips(
        items = listOf(
            ChannelChipItem(Ditto3dStrings.channelBaseColor(), brush.paintBaseColor, colors.accent) {
                onUpdate(brush.copy(paintBaseColor = !brush.paintBaseColor))
            },
            ChannelChipItem(Ditto3dStrings.channelRoughness(), brush.paintRoughness, colors.axisY) {
                onUpdate(brush.copy(paintRoughness = !brush.paintRoughness))
            },
            ChannelChipItem(Ditto3dStrings.channelMetallic(), brush.paintMetallic, colors.axisZ) {
                onUpdate(brush.copy(paintMetallic = !brush.paintMetallic))
            },
            ChannelChipItem(Ditto3dStrings.channelHeight(), brush.paintHeight, colors.warning) {
                onUpdate(brush.copy(paintHeight = !brush.paintHeight))
            },
        ),
    )
}

private fun brushAlignmentLabel(mode: BrushAlignmentMode): String = when (mode) {
    BrushAlignmentMode.MaterialDefault -> Ditto3dStrings.paintAlignDefault()
    BrushAlignmentMode.BrushAligned -> Ditto3dStrings.paintAlignBrush()
    BrushAlignmentMode.ModelAligned -> Ditto3dStrings.paintAlignModel()
    BrushAlignmentMode.WorldAligned -> Ditto3dStrings.paintAlignWorld()
    BrushAlignmentMode.Uv -> Ditto3dStrings.paintAlignUv()
}
