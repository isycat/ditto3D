package com.isycat.dittomat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.lookFrom
import com.isycat.ditto3d.core.spinQuarter
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.ViewportInteractions
import com.isycat.dittomat.i18n.DittoMatStrings
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Dropdown
import toolkit.ui.EmptyMessage
import toolkit.ui.FieldRow
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LabelColumn
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.LocalType
import toolkit.ui.Metrics
import toolkit.ui.NumberField
import toolkit.ui.ScrollColumn
import toolkit.ui.Section
import toolkit.ui.Separator
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

private val LAYER_SIDEBAR_WIDTH = 272.dp
private val INSPECTOR_SIDEBAR_WIDTH = 316.dp

@Composable
internal fun DittoMatWorkspace(doc: DittoMatDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val stats = "${doc.data.layers.size} layers · " +
        "${doc.data.customChannels.size} custom · " +
        "${DittoMatEvaluator.DEFAULT_PREVIEW_SIZE} px"
    Column(modifier.fillMaxSize().background(colors.window)) {
        DittoMatTopBar(doc)
        Separator()
        Row(Modifier.weight(1f).fillMaxWidth()) {
            MaterialLayerSidebar(doc, Modifier.width(LAYER_SIDEBAR_WIDTH).fillMaxHeight())
            Separator(vertical = true)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Ditto3dViewport(
                    frameBitmap = doc.previewBitmap,
                    camera = doc.camera,
                    headsUpText = doc.statusText,
                    viewportStats = stats,
                    interactions = ViewportInteractions(
                        onViewportResize = doc::onPreviewResize,
                        onOrbit = { dy, dp -> doc.updateCamera { it.orbit(dy, dp) } },
                        onPan = { dx, dy -> doc.updateCamera { it.pan(dx, dy) } },
                        onZoom = { f -> doc.updateCamera { it.zoom(f) } },
                        onLookFrom = { v -> doc.updateCamera { it.lookFrom(v.x.toFloat(), v.y.toFloat(), v.z.toFloat()) } },
                        onSpinQuarter = { q -> doc.updateCamera { it.spinQuarter(q) } },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Separator(vertical = true)
            MaterialPropertiesSidebar(doc, Modifier.width(INSPECTOR_SIDEBAR_WIDTH).fillMaxHeight())
        }
    }
}

@Composable
private fun DittoMatTopBar(doc: DittoMatDocument) {
    val colors = LocalColors.current
    val soloOptions = listOf(
        PbrChannelSolo.Lit,
        PbrChannelSolo.BaseColor,
        PbrChannelSolo.Roughness,
        PbrChannelSolo.Metallic,
        PbrChannelSolo.AmbientOcclusion,
        PbrChannelSolo.Emissive,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .background(colors.header)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Layers, size = 14.dp, tint = colors.accent)
        Label(doc.data.name, style = LocalType.current.heading, color = colors.text)
        Spacer(Modifier.width(4.dp))
        IconButton(
            icon = Icons.Sphere,
            tooltip = DittoMatStrings.matPreviewSphere(),
            selected = doc.previewShape == MatPreviewShape.Sphere,
            size = 24.dp,
            iconSize = 14.dp,
        ) { doc.setShape(MatPreviewShape.Sphere) }
        IconButton(
            icon = Icons.Orbit,
            tooltip = DittoMatStrings.matPreviewTorus(),
            selected = doc.previewShape == MatPreviewShape.Torus,
            size = 24.dp,
            iconSize = 14.dp,
        ) { doc.setShape(MatPreviewShape.Torus) }
        Spacer(Modifier.weight(1f))
        Dropdown(
            selected = doc.channelSolo,
            options = soloOptions,
            label = ::matChannelLabel,
            onSelect = doc::setSolo,
            modifier = Modifier.width(120.dp),
        )
        IconButton(
            icon = Icons.Duplicate,
            tooltip = DittoMatStrings.matExportSmartGroup(),
            size = 24.dp,
            iconSize = 14.dp,
        ) { doc.exportSelectedSmartGroup() }
    }
}

@Composable
private fun MaterialLayerSidebar(doc: DittoMatDocument, modifier: Modifier) {
    val colors = LocalColors.current
    val hasSelected = doc.selectedLayer() != null
    Column(modifier.background(colors.panel)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Label(DittoMatStrings.matLayersTitle(), style = LocalType.current.heading, modifier = Modifier.weight(1f))
            IconButton(Icons.Plus, DittoMatStrings.matAddFill(), size = 22.dp) { doc.addLayer(MatLayerKind.Fill) }
            IconButton(Icons.Paint, DittoMatStrings.matAddPaint(), size = 22.dp) { doc.addLayer(MatLayerKind.Paint) }
            IconButton(Icons.Spline, DittoMatStrings.matAddGenerator(), size = 22.dp) { doc.addLayer(MatLayerKind.Generator) }
            IconButton(Icons.Filter, DittoMatStrings.matAddAdjustment(), size = 22.dp) { doc.addLayer(MatLayerKind.Adjustment) }
            IconButton(Icons.Layers, DittoMatStrings.matAddSmartGroup(), size = 22.dp) { doc.addLayer(MatLayerKind.SmartGroup) }
            IconButton(Icons.Duplicate, DittoMatStrings.matDuplicateLayer(), size = 22.dp, enabled = hasSelected) {
                doc.duplicateSelectedLayer()
            }
            IconButton(Icons.Trash, DittoMatStrings.matDeleteLayer(), size = 22.dp, enabled = hasSelected) {
                doc.removeSelectedLayer()
            }
        }
        Separator()
        if (doc.data.layers.isEmpty()) {
            EmptyMessage(DittoMatStrings.matLayerEmpty(), Modifier.fillMaxSize().padding(16.dp))
        } else {
            ScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(vertical = 4.dp)) {
                for (layer in doc.data.layers.reversed()) {
                    MaterialLayerRow(doc, layer, depth = 0)
                    for (child in layer.children.reversed()) {
                        MaterialLayerRow(doc, child, depth = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialLayerRow(doc: DittoMatDocument, layer: MatLayer, depth: Int) {
    val colors = LocalColors.current
    val hover = rememberHover()
    val selected = doc.selectedLayerId == layer.id
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(Metrics.rowHeight + 4.dp)
            .background(bg)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null) { doc.selectedLayerId = layer.id }
            .padding(start = (10 + depth * 16).dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(layer.baseR, layer.baseG, layer.baseB))
                .border(1.dp, colors.borderStrong, RoundedCornerShape(3.dp)),
        )
        Label(layer.name, color = if (layer.visible) colors.text else colors.textMuted, modifier = Modifier.weight(1f))
        Label(layer.blendMode.name.take(4), style = LocalType.current.small, color = colors.textMuted)
        IconButton(
            icon = if (layer.visible) Icons.Eye else Icons.EyeOff,
            tooltip = null,
            tint = if (layer.visible) colors.textSecondary else colors.textDisabled,
            size = 22.dp,
            iconSize = 13.dp,
            onClick = { doc.toggleLayerVisible(layer.id) },
        )
    }
}

@Composable
private fun MaterialPropertiesSidebar(doc: DittoMatDocument, modifier: Modifier) {
    val colors = LocalColors.current
    var labelWidth by remember { mutableStateOf(112.dp) }
    val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 96.0..180.0) { labelWidth = it } }
    val selected = doc.selectedLayer()

    CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
        ScrollColumn(modifier.background(colors.panel), Modifier.padding(top = 0.dp, bottom = 8.dp)) {
            if (selected == null) {
                EmptyMessage(DittoMatStrings.matSelectLayer(), Modifier.fillMaxWidth().padding(20.dp))
            } else {
                SurfaceChannelControls(doc, selected)
                LayerMaskControls(doc, selected)
                if (selected.kind == MatLayerKind.Generator || selected.kind == MatLayerKind.Mask) {
                    GeneratorControls(doc, selected)
                }
                CustomChannelsSection(doc, selected)
            }
        }
    }
}

@Composable
private fun MatSection(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable () -> Unit) {
    var collapsed by remember { mutableStateOf(false) }
    Section(title, icon, collapsed = collapsed, onToggle = { collapsed = !collapsed }) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SurfaceChannelControls(doc: DittoMatDocument, layer: MatLayer) {
    val colors = LocalColors.current
    MatSection(DittoMatStrings.matSectionSurface(), Icons.Layers) {
        FieldRow(DittoMatStrings.matFieldBlend()) {
            Dropdown(
                selected = layer.blendMode,
                options = MatBlendMode.entries,
                label = { it.name },
                onSelect = { m -> doc.updateSelectedLayer { it.copy(blendMode = m) } },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(DittoMatStrings.matFieldOpacity()) {
            ChannelSliderField(layer.opacity, 0.0..1.0) { v -> doc.updateSelectedLayer { it.copy(opacity = v) } }
        }
        FieldRow(DittoMatStrings.matFieldChannels()) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button("C", primary = layer.enableBaseColor) {
                    doc.updateSelectedLayer { it.copy(enableBaseColor = !it.enableBaseColor) }
                }
                Button("R", primary = layer.enableRoughness) {
                    doc.updateSelectedLayer { it.copy(enableRoughness = !it.enableRoughness) }
                }
                Button("M", primary = layer.enableMetallic) {
                    doc.updateSelectedLayer { it.copy(enableMetallic = !it.enableMetallic) }
                }
                Button("H", primary = layer.enableHeight) {
                    doc.updateSelectedLayer { it.copy(enableHeight = !it.enableHeight) }
                }
                Button("E", primary = layer.enableEmissive) {
                    doc.updateSelectedLayer { it.copy(enableEmissive = !it.enableEmissive) }
                }
            }
        }
        FieldRow(DittoMatStrings.matFieldRed()) {
            ChannelSliderField(layer.baseR, 0.0..1.0, colors.axisX) { v -> doc.updateSelectedLayer { it.copy(baseR = v) } }
        }
        FieldRow(DittoMatStrings.matFieldGreen()) {
            ChannelSliderField(layer.baseG, 0.0..1.0, colors.axisY) { v -> doc.updateSelectedLayer { it.copy(baseG = v) } }
        }
        FieldRow(DittoMatStrings.matFieldBlue()) {
            ChannelSliderField(layer.baseB, 0.0..1.0, colors.axisZ) { v -> doc.updateSelectedLayer { it.copy(baseB = v) } }
        }
        FieldRow(DittoMatStrings.matFieldRoughness()) {
            ChannelSliderField(layer.roughness, 0.02..1.0) { v -> doc.updateSelectedLayer { it.copy(roughness = v) } }
        }
        FieldRow(DittoMatStrings.matFieldMetallic()) {
            ChannelSliderField(layer.metallic, 0.0..1.0) { v -> doc.updateSelectedLayer { it.copy(metallic = v) } }
        }
        FieldRow(DittoMatStrings.matFieldHeight()) {
            ChannelSliderField(layer.height, -1.0..1.0) { v -> doc.updateSelectedLayer { it.copy(height = v) } }
        }
        FieldRow(DittoMatStrings.matFieldEmissive()) {
            ChannelSliderField(layer.emissive, 0.0..2.0) { v -> doc.updateSelectedLayer { it.copy(emissive = v) } }
        }
    }
}

@Composable
private fun LayerMaskControls(doc: DittoMatDocument, layer: MatLayer) {
    MatSection(DittoMatStrings.matSectionMask(), Icons.Filter) {
        FieldRow(DittoMatStrings.matFieldMask()) {
            Dropdown(
                selected = layer.maskKind,
                options = MatMaskKind.entries,
                label = { it.name },
                onSelect = { k -> doc.updateSelectedLayer { it.copy(maskKind = k) } },
                modifier = Modifier.weight(1f),
            )
        }
        if (layer.maskKind != MatMaskKind.None) {
            FieldRow(DittoMatStrings.matFieldBalance()) {
                ChannelSliderField(layer.maskBalance, 0.0..1.0) { v -> doc.updateSelectedLayer { it.copy(maskBalance = v) } }
            }
            FieldRow(DittoMatStrings.matFieldContrast()) {
                ChannelSliderField(layer.maskContrast, 0.0..1.0) { v -> doc.updateSelectedLayer { it.copy(maskContrast = v) } }
            }
            FieldRow(DittoMatStrings.matFieldInvert()) {
                Checkbox(layer.maskInvert, onChange = { inv -> doc.updateSelectedLayer { it.copy(maskInvert = inv) } })
            }
        }
    }
}

@Composable
private fun GeneratorControls(doc: DittoMatDocument, layer: MatLayer) {
    MatSection(DittoMatStrings.matSectionGenerator(), Icons.Spline) {
        FieldRow(DittoMatStrings.matFieldPattern()) {
            Dropdown(
                selected = layer.generator,
                options = MatGeneratorKind.entries,
                label = { it.name },
                onSelect = { gen -> doc.updateSelectedLayer { it.copy(generator = gen) } },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(DittoMatStrings.matFieldScale()) {
            ChannelSliderField(layer.scale, 1.0..32.0) { v -> doc.updateSelectedLayer { it.copy(scale = v) } }
        }
    }
}

@Composable
private fun CustomChannelsSection(doc: DittoMatDocument, layer: MatLayer) {
    var draftName by remember { mutableStateOf("") }
    MatSection(DittoMatStrings.matSectionCustom(), Icons.Material) {
        for (ch in doc.data.customChannels) {
            val curVal = layer.customValues[ch.name] ?: ch.defaultValue
            val soloed = doc.customSoloChannel == ch.name
            FieldRow(ch.name) {
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChannelSliderField(curVal, 0.0..1.0, modifier = Modifier.weight(1f)) { v ->
                        doc.updateSelectedLayer { it.copy(customValues = it.customValues + (ch.name to v)) }
                    }
                    IconButton(
                        icon = Icons.Eye,
                        tooltip = ch.name,
                        selected = soloed,
                        size = 20.dp,
                        iconSize = 12.dp,
                        onClick = { doc.setCustomSolo(if (soloed) null else ch.name) },
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextInput(
                value = draftName,
                onCommit = { name ->
                    if (name.isNotBlank()) {
                        doc.addCustomChannel(name)
                        draftName = ""
                    }
                },
                placeholder = DittoMatStrings.matCustomPlaceholder(),
                modifier = Modifier.weight(1f),
            )
            IconButton(Icons.Plus, DittoMatStrings.matAddCustom(), size = 22.dp) {
                if (draftName.isNotBlank()) {
                    doc.addCustomChannel(draftName)
                    draftName = ""
                } else {
                    doc.addCustomChannel("Custom ${doc.data.customChannels.size + 1}")
                }
            }
        }
    }
}

@Composable
private fun ChannelSliderField(
    value: Float,
    range: ClosedFloatingPointRange<Double>,
    accent: Color? = null,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onChange: (Float) -> Unit,
) {
    var widthPx by remember { mutableIntStateOf(120) }
    val span = (range.endInclusive - range.start).coerceAtLeast(1e-4)
    val fill = ((value.toDouble() - range.start) / span).toFloat().coerceIn(0f, 1f)
    val stepPerUnit = (span * 4.0) / widthPx.coerceAtLeast(60).toDouble()
    NumberField(
        value = value.toDouble(),
        onChange = { onChange(it.toFloat()) },
        step = stepPerUnit,
        range = range,
        fill = fill,
        accent = accent,
        modifier = modifier.onSizeChanged { widthPx = it.width },
    )
}

private fun matChannelLabel(solo: PbrChannelSolo): String = when (solo) {
    PbrChannelSolo.Lit -> DittoMatStrings.matChannelLit()
    PbrChannelSolo.BaseColor -> DittoMatStrings.matChannelBase()
    PbrChannelSolo.Roughness -> DittoMatStrings.matChannelRoughness()
    PbrChannelSolo.Metallic -> DittoMatStrings.matChannelMetallic()
    PbrChannelSolo.AmbientOcclusion -> DittoMatStrings.matChannelAo()
    PbrChannelSolo.Emissive -> DittoMatStrings.matChannelEmissive()
    PbrChannelSolo.Normal -> DittoMatStrings.matChannelLit()
}
