package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.SymmetryLinkMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.ChannelChipItem
import com.isycat.ditto3d.viewport.ChannelToggleChips
import com.isycat.ditto3d.viewport.HsvColorFieldRow
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.Dropdown
import toolkit.ui.FieldRow
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.Metrics
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

private val BLEND_MODE_NAMES = listOf("Normal", "Multiply", "Screen", "Overlay", "Add")

/**
 * Substance Painter-grade Paint Mode Inspector:
 * - **Layers Stack**: Fill/Paint layers, blend modes, opacity, smart masks, custom channels
 * - **Fill Properties** (when a Fill layer is selected): `.dittomat` material picker + Uniform PBR + HSV color picker
 * - **Paint Brush**: `.dittomat` material picker + tiling + working expandable HSV color picker + PBR channels
 * - **Unified Symmetry**: Linked to Scene / Custom / Off with X/Y/Z, Radial, Origin, and Reset
 */
@Composable
internal fun PaintStudioSections(doc: Ditto3dDocument) {
    PaintLayersSection(doc)
    val selectedLayer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }
    if (selectedLayer != null && selectedLayer.kind == "Fill") {
        FillLayerPropertiesSection(doc, selectedLayer.id)
    }
    PaintBrushSection(doc)
    PaintSymmetrySection(doc)
}

@Composable
private fun PaintLayersSection(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    var newChannelName by remember { mutableStateOf("") }
    val selectedLayer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }

    InspectorSection(title = Ditto3dStrings.paintSectionLayers(), icon = Icons.Layers) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(Icons.Plus, Ditto3dStrings.paintAddFill(), size = 24.dp) { doc.paint.addFillLayer() }
            IconButton(Icons.Paint, Ditto3dStrings.paintAddPaint(), size = 24.dp) { doc.paint.addPaintLayer() }
            IconButton(Icons.Spline, Ditto3dStrings.paintAddCurvatureMask(), size = 24.dp, enabled = selectedLayer != null) {
                selectedLayer?.let { doc.paint.addSmartMask(it.id, "curvature") }
            }
            IconButton(Icons.Filter, Ditto3dStrings.paintAddAoMask(), size = 24.dp, enabled = selectedLayer != null) {
                selectedLayer?.let { doc.paint.addSmartMask(it.id, "ao") }
            }
            IconButton(Icons.Tools, Ditto3dStrings.materialBakeMaps(), size = 24.dp) { doc.studio.bakeMaterialMaps() }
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
                Dropdown(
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
                    val chosen = newChannelName.ifBlank { "Custom ${doc.paint.customChannelNames().size + 1}" }
                    doc.paint.registerCustomChannel(chosen)
                    newChannelName = ""
                }
            }
        }
        val custom = doc.paint.customChannelNames()
        if (custom.isNotEmpty()) {
            Label(
                text = custom.joinToString(" · "),
                style = LocalType.current.small,
                color = colors.textMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun FillLayerPropertiesSection(doc: Ditto3dDocument, layerId: Int) {
    val cfg = doc.paint.fillConfigFor(layerId)
    val presetOptions: List<String?> = listOf(null) + DittoMatRegistry.library.map { it.name }

    InspectorSection(title = Ditto3dStrings.paintFillProperties(), icon = Icons.Layers) {
        MaterialPickerRow(
            selectedName = cfg.materialPresetName,
            options = presetOptions,
            onSelect = { chosen ->
                doc.paint.updateFillLayer(layerId) { it.copy(materialPresetName = chosen) }
            },
            onEditMaterial = {
                cfg.materialPresetName?.let { name -> doc.state = doc.state.copy(activeMaterialName = name) }
                doc.studio.openActiveMaterialInEditor()
            },
        )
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
                DpiMatchedSlider(cfg.height, 0.0..1.0, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(height = v) }
                }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MaterialPickerRow(selectedName: String?, options: List<String?>, onSelect: (String?) -> Unit, onEditMaterial: () -> Unit) {
    FieldRow(Ditto3dStrings.paintMaterial()) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Dropdown(
                selected = selectedName,
                options = options,
                label = { it ?: Ditto3dStrings.paintUniformColor() },
                onSelect = onSelect,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                icon = Icons.Layers,
                tooltip = Ditto3dStrings.paintEditMaterial(),
                size = 22.dp,
                iconSize = 14.dp,
                onClick = onEditMaterial,
            )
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
private fun PaintBrushSection(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    val presetOptions: List<String?> = listOf(null) + DittoMatRegistry.library.map { it.name }

    InspectorSection(title = Ditto3dStrings.paintSectionBrush(), icon = Icons.Paint) {
        MaterialPickerRow(
            selectedName = brush.materialPresetName,
            options = presetOptions,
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
        )
        if (brush.materialPresetName != null) {
            FieldRow(Ditto3dStrings.paintTiling()) {
                DpiMatchedSlider(brush.materialTiling, 0.25..16.0, { v ->
                    doc.paint.updateBrush { it.copy(materialTiling = v) }
                }, Modifier.weight(1f))
            }
        }
        FieldRow(Ditto3dStrings.brushRadius()) {
            DpiMatchedSlider(brush.radius, 0.03..2.5, { v -> doc.paint.updateBrush { it.copy(radius = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.brushStrength()) {
            DpiMatchedSlider(brush.strength, 0.05..1.0, { v -> doc.paint.updateBrush { it.copy(strength = v) } }, Modifier.weight(1f))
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
            DpiMatchedSlider(brush.height, 0.0..1.0, { v -> doc.paint.updateBrush { it.copy(height = v) } }, Modifier.weight(1f))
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
