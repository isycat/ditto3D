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
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Dropdown
import toolkit.ui.FieldRow
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.Metrics
import toolkit.ui.Separator
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

private val BLEND_MODE_NAMES = listOf("Normal", "Multiply", "Screen", "Overlay", "Add")

/**
 * Substance Painter-grade Paint Mode Inspector: strictly **Layers Stack** (Fill/Paint layers,
 * blend modes, opacity, smart masks, custom channels) + **Paint Brush** PBR channel controls.
 * No Material Library clutter or Readouts in the Inspector.
 */
@Composable
internal fun PaintStudioSections(doc: Ditto3dDocument) {
    PaintLayersSection(doc)
    PaintBrushSection(doc)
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
                enabled =
                selectedLayer != null,
            ) {
                selectedLayer?.let { doc.paint.removeLayer(it.id) }
            }
        }
        Separator()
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
        Separator(Modifier.padding(vertical = 4.dp))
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
    val colors = LocalColors.current
    val brush = doc.state.paintBrush
    InspectorSection(title = Ditto3dStrings.paintSectionBrush(), icon = Icons.Paint) {
        FieldRow(Ditto3dStrings.brushRadius()) {
            DpiMatchedSlider(brush.radius, 0.03..2.5, { v -> doc.paint.updateBrush { it.copy(radius = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.brushStrength()) {
            DpiMatchedSlider(brush.strength, 0.05..1.0, { v -> doc.paint.updateBrush { it.copy(strength = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.paintChannelBase()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(brush.baseR, brush.baseG, brush.baseB))
                    .border(1.dp, colors.borderStrong, RoundedCornerShape(4.dp)),
            )
        }
        FieldRow(Ditto3dStrings.paintChannelRgb()) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DpiMatchedSlider(brush.baseR, 0.0..1.0, { v ->
                    doc.paint.updateBrush { it.copy(baseR = v) }
                }, Modifier.weight(1f), colors.axisX)
                DpiMatchedSlider(brush.baseG, 0.0..1.0, { v ->
                    doc.paint.updateBrush { it.copy(baseG = v) }
                }, Modifier.weight(1f), colors.axisY)
                DpiMatchedSlider(brush.baseB, 0.0..1.0, { v ->
                    doc.paint.updateBrush { it.copy(baseB = v) }
                }, Modifier.weight(1f), colors.axisZ)
            }
        }
        FieldRow(Ditto3dStrings.paintChannelRoughness()) {
            DpiMatchedSlider(brush.roughness, 0.02..1.0, { v -> doc.paint.updateBrush { it.copy(roughness = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.paintChannelMetallic()) {
            DpiMatchedSlider(brush.metallic, 0.0..1.0, { v -> doc.paint.updateBrush { it.copy(metallic = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.paintChannelHeight()) {
            DpiMatchedSlider(brush.height, 0.0..1.0, { v -> doc.paint.updateBrush { it.copy(height = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.paintChannels()) {
            ChannelToggleRow(brush) { next -> doc.paint.updateBrush { next } }
        }
        FieldRow(Ditto3dStrings.brushSymmetryX()) {
            Checkbox(brush.symmetryX, onChange = { on -> doc.paint.updateBrush { it.copy(symmetryX = on) } })
        }
    }
}

@Composable
private fun ChannelToggleRow(brush: PaintBrushState, onUpdate: (PaintBrushState) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button("C", primary = brush.paintBaseColor) { onUpdate(brush.copy(paintBaseColor = !brush.paintBaseColor)) }
        Button("M", primary = brush.paintMetallic) { onUpdate(brush.copy(paintMetallic = !brush.paintMetallic)) }
        Button("R", primary = brush.paintRoughness) { onUpdate(brush.copy(paintRoughness = !brush.paintRoughness)) }
        Button("H", primary = brush.paintHeight) { onUpdate(brush.copy(paintHeight = !brush.paintHeight)) }
    }
}
