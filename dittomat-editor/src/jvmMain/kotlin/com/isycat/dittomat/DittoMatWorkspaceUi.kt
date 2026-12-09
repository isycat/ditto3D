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
import toolkit.ui.rememberHover

private val LAYER_SIDEBAR_WIDTH = 264.dp
private val INSPECTOR_SIDEBAR_WIDTH = 290.dp

@Composable
internal fun DittoMatWorkspace(doc: DittoMatDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(colors.header)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Layers, size = 15.dp, tint = colors.accent)
        Label(doc.data.name, style = LocalType.current.heading, color = colors.text)
        Spacer(Modifier.width(8.dp))
        Button(
            text = DittoMatStrings.matPreviewSphere(),
            primary = doc.previewShape == MatPreviewShape.Sphere,
        ) { doc.setShape(MatPreviewShape.Sphere) }
        Button(
            text = DittoMatStrings.matPreviewTorus(),
            primary = doc.previewShape == MatPreviewShape.Torus,
        ) { doc.setShape(MatPreviewShape.Torus) }
        Spacer(Modifier.weight(1f))
        Dropdown(
            selected = doc.channelSolo,
            options = listOf(
                PbrChannelSolo.Lit,
                PbrChannelSolo.BaseColor,
                PbrChannelSolo.Roughness,
                PbrChannelSolo.Metallic,
                PbrChannelSolo.AmbientOcclusion,
                PbrChannelSolo.Emissive,
            ),
            label = ::matChannelLabel,
            onSelect = doc::setSolo,
            modifier = Modifier.width(132.dp),
        )
        Button(DittoMatStrings.matExportSmartGroup(), icon = Icons.Duplicate) {
            doc.exportSelectedSmartGroup()
        }
    }
}

@Composable
private fun MaterialLayerSidebar(doc: DittoMatDocument, modifier: Modifier) {
    val colors = LocalColors.current
    Column(modifier.background(colors.panel)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Label(DittoMatStrings.matLayersTitle(), style = LocalType.current.heading, modifier = Modifier.weight(1f))
            IconButton(Icons.Plus, DittoMatStrings.matAddFill(), size = 24.dp) { doc.addLayer(MatLayerKind.Fill) }
            IconButton(Icons.Paint, DittoMatStrings.matAddPaint(), size = 24.dp) { doc.addLayer(MatLayerKind.Paint) }
            IconButton(Icons.Spline, DittoMatStrings.matAddGenerator(), size = 24.dp) { doc.addLayer(MatLayerKind.Generator) }
            IconButton(Icons.Layers, DittoMatStrings.matAddSmartGroup(), size = 24.dp) { doc.addLayer(MatLayerKind.SmartGroup) }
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
        Label(
            text = layer.name,
            color = if (layer.visible) colors.text else colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        Label(layer.kind.name, style = LocalType.current.small, color = colors.textMuted)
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
    var labelWidth by remember { mutableStateOf(Metrics.labelWidth) }
    val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 72.0..170.0) { labelWidth = it } }
    val selected = doc.selectedLayer()

    CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
        ScrollColumn(modifier.background(colors.panel)) {
            if (selected == null) {
                EmptyMessage(DittoMatStrings.matSelectLayer(), Modifier.fillMaxWidth().padding(20.dp))
            } else {
                SurfaceChannelControls(doc, selected)
                if (selected.kind == MatLayerKind.Generator || selected.kind == MatLayerKind.Mask) {
                    GeneratorControls(doc, selected)
                }
            }
            // Readouts strictly after editable controls.
            MaterialReadoutsSection(doc)
        }
    }
}

@Composable
private fun SurfaceChannelControls(doc: DittoMatDocument, layer: MatLayer) {
    val colors = LocalColors.current
    var collapsed by remember { mutableStateOf(false) }
    Section(DittoMatStrings.matSectionSurface(), Icons.Layers, collapsed = collapsed, onToggle = { collapsed = !collapsed }) {
        FieldRow(DittoMatStrings.matFieldOpacity()) {
            ChannelSliderField(layer.opacity, 0.0..1.0) { v -> doc.updateSelectedLayer { it.copy(opacity = v) } }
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
        FieldRow(DittoMatStrings.matFieldEmissive()) {
            ChannelSliderField(layer.emissive, 0.0..2.0) { v -> doc.updateSelectedLayer { it.copy(emissive = v) } }
        }
    }
}

@Composable
private fun GeneratorControls(doc: DittoMatDocument, layer: MatLayer) {
    var collapsed by remember { mutableStateOf(false) }
    Section(DittoMatStrings.matSectionGenerator(), Icons.Spline, collapsed = collapsed, onToggle = { collapsed = !collapsed }) {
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
private fun MaterialReadoutsSection(doc: DittoMatDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    var collapsed by remember { mutableStateOf(false) }
    Section(DittoMatStrings.matSectionReadouts(), Icons.Section, collapsed = collapsed, onToggle = { collapsed = !collapsed }) {
        FieldRow(DittoMatStrings.matReadoutLayers()) {
            Label(doc.data.layers.size.toString(), style = type.mono, color = colors.text)
        }
        FieldRow(DittoMatStrings.matReadoutResolution()) {
            Label("${DittoMatEvaluator.DEFAULT_PREVIEW_SIZE} px", style = type.mono, color = colors.text)
        }
    }
}

@Composable
private fun ChannelSliderField(value: Float, range: ClosedFloatingPointRange<Double>, accent: Color? = null, onChange: (Float) -> Unit) {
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
        modifier = Modifier.fillMaxWidth().onSizeChanged { widthPx = it.width },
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
