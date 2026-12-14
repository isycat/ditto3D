package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.BrushPreset
import com.isycat.ditto3d.core.ParticleBrushKind
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.rememberHover

private const val MAX_JITTER_ANGLE = 180.0
private const val PRESET_CHIP_CORNER = 4

private enum class PhysicsSimOption(val label: String, val kind: ParticleBrushKind?) {
    Off("Off", null),
    RainDrips("Rain Drips", ParticleBrushKind.RainDrips),
    Leaks("Leaks", ParticleBrushKind.Leaks),
    Dust("Dust", ParticleBrushKind.Dust),
    Fracture("Fracture", ParticleBrushKind.Fracture),
}

@Composable
internal fun BrushPresetShelfFieldRow(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    val activePresetName = doc.activeBrushPresetName
    val activePreset = doc.brushPresets.presets.firstOrNull { it.name == activePresetName }
    var menuOpen by remember { mutableStateOf(false) }
    val hover = rememberHover()
    val shape = RoundedCornerShape(PRESET_CHIP_CORNER.dp)

    TippedFieldRow(
        "Brush Preset",
        "Select a saved brush preset (with alpha, dynamics, and optional linked material) or save the current brush.",
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                val dotColor = when {
                    activePreset?.emissionMode == BrushEmissionMode.Particle -> colors.warning
                    activePreset?.materialRef != null -> colors.axisZ
                    else -> colors.accent
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Metrics.fieldHeight)
                        .clip(shape)
                        .background(if (hover.hovered || menuOpen) colors.hover else colors.field)
                        .border(1.dp, if (menuOpen) colors.accent else colors.border, shape)
                        .hoverable(hover.source)
                        .clickable(hover.source, indication = null) { menuOpen = true }
                        .pointerHoverIcon(PointerIcon.Hand)
                        .padding(horizontal = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                    Label(
                        text = activePresetName ?: "Custom Brush",
                        style = type.small,
                        color = if (activePresetName != null) colors.text else colors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(Icons.ChevronDown, size = 10.dp, tint = colors.textMuted)
                }
                if (menuOpen) {
                    val items = buildList {
                        for (preset in doc.brushPresets.presets) {
                            add(
                                MenuItem(
                                    label = preset.name,
                                    checked = activePresetName == preset.name,
                                ) { applyBrushPreset(doc, preset) },
                            )
                        }
                        if (activePreset != null && !activePreset.builtIn) {
                            add(MenuItem.SEPARATOR)
                            add(
                                MenuItem(label = "Delete \"${activePreset.name}\"", icon = Icons.Trash) {
                                    doc.brushPresets.deletePreset(activePreset.name)
                                    doc.activeBrushPresetName = null
                                },
                            )
                        }
                    }
                    ActionBarPopupMenu(
                        onDismiss = { menuOpen = false },
                        preferAbove = false,
                        items = items,
                    )
                }
            }
            IconButton(
                icon = Icons.Plus,
                tooltip = "Save current brush as preset",
                size = Metrics.fieldHeight,
                iconSize = 12.dp,
            ) { doc.saveBrushDialogOpen = true }
        }
    }
}

@Composable
internal fun PaintBrushDynamicsRows(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    TippedFieldRow("Size Jitter", "Randomizes brush radius per stamp for organic variation.") {
        DpiPercentSlider(brush.sizeJitter, { v -> doc.paint.updateBrush { it.copy(sizeJitter = v) } }, Modifier.weight(1f))
    }
    TippedFieldRow("Flow Jitter", "Randomizes paint flow per stamp for textured build-up.") {
        DpiPercentSlider(brush.flowJitter, { v -> doc.paint.updateBrush { it.copy(flowJitter = v) } }, Modifier.weight(1f))
    }
    TippedFieldRow("Angle Jitter", "Randomizes brush alpha rotation per stamp in degrees.") {
        DpiMatchedSlider(
            value = brush.angleJitter,
            range = 0.0..MAX_JITTER_ANGLE,
            onChange = { v -> doc.paint.updateBrush { it.copy(angleJitter = v) } },
            modifier = Modifier.weight(1f),
            decimals = 0,
            suffix = "°",
        )
    }
    TippedFieldRow("Scatter", "Scatters stamps randomly around the stroke path proportional to brush radius.") {
        DpiPercentSlider(brush.scatter, { v -> doc.paint.updateBrush { it.copy(scatter = v) } }, Modifier.weight(1f))
    }
    val curPhysics = if (brush.emissionMode == BrushEmissionMode.Particle) {
        PhysicsSimOption.entries.firstOrNull { it.kind == brush.particleKind } ?: PhysicsSimOption.RainDrips
    } else {
        PhysicsSimOption.Off
    }
    TippedFieldRow(
        "Physics Sim",
        "Optional surface physics simulation (Rain Drips, Leaks, Dust, Fracture) driven by gravity and surface normals.",
    ) {
        DittoDropdown(
            selected = curPhysics,
            options = PhysicsSimOption.entries,
            label = { it.label },
            onSelect = { opt ->
                if (opt.kind == null) {
                    doc.paint.updateBrush { it.copy(emissionMode = BrushEmissionMode.Standard) }
                } else {
                    doc.paint.updateBrush { it.copy(emissionMode = BrushEmissionMode.Particle, particleKind = opt.kind) }
                }
            },
            modifier = Modifier.weight(1f),
        )
    }
}

internal fun applyBrushPreset(doc: Ditto3dDocument, preset: BrushPreset) {
    doc.activeBrushPresetName = preset.name
    doc.paint.updateBrush { preset.applyTo(it) }
    doc.paint.applyPaintAlpha(preset.stroke.alphaPreset, preset.stroke.angleDeg)
    preset.materialRef?.let { matName ->
        doc.paint.loadPresetIntoBrush(DittoMatRegistry.findByName(matName))
    }
    doc.announce("Brush: ${preset.name}")
}
