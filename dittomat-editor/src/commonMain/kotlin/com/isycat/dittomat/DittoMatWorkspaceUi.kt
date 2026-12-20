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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.flown
import com.isycat.ditto3d.core.lookFrom
import com.isycat.ditto3d.core.spinQuarter
import com.isycat.ditto3d.viewport.ChannelChipItem
import com.isycat.ditto3d.viewport.ChannelToggleChips
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoFloatingPanel
import com.isycat.ditto3d.viewport.DittoFloatingTopPill
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.FloatingPanelSide
import com.isycat.ditto3d.viewport.HsvColorFieldRow
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.ViewportInteractions
import com.isycat.dittomat.i18n.DittoMatStrings
import toolkit.ui.Checkbox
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
import toolkit.ui.ScrollColumn
import toolkit.ui.Section
import toolkit.ui.Separator
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

private val LAYER_PANEL_WIDTH = 272.dp
private val INSPECTOR_PANEL_WIDTH = 324.dp
private val MAT_HEADS_UP_TOP = 54.dp
private const val GRAPH_PREVIEW_WEIGHT = 0.45f
private const val GRAPH_CANVAS_WEIGHT = 0.55f
private val GRAPH_MODE_OPTIONS = listOf(false, true)

@Composable
internal fun DittoMatWorkspace(doc: DittoMatDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    var leftWidth by remember { mutableStateOf(LAYER_PANEL_WIDTH) }
    var leftCollapsed by remember { mutableStateOf(false) }
    var rightWidth by remember { mutableStateOf(INSPECTOR_PANEL_WIDTH) }
    var rightCollapsed by remember { mutableStateOf(false) }

    val useGraph = doc.data.useGraph
    val leftInset = if (leftCollapsed || useGraph) FLOATING_PANEL_GAP else leftWidth + FLOATING_PANEL_GAP * 2
    val rightInset = if (rightCollapsed) FLOATING_PANEL_GAP else rightWidth + FLOATING_PANEL_GAP * 2
    val stats = if (useGraph) {
        "${doc.activeGraph().nodes.size} nodes · ${DittoMatEvaluator.DEFAULT_PREVIEW_SIZE} px"
    } else {
        "${doc.data.layers.size} layers · " +
            "${doc.data.customChannels.size} custom · " +
            "${DittoMatEvaluator.DEFAULT_PREVIEW_SIZE} px"
    }

    val cameraProvider = remember(doc) { { doc.camera } }
    Box(modifier.fillMaxSize().background(colors.window)) {
        Column(Modifier.fillMaxSize()) {
            Ditto3dViewport(
                frameBitmap = null,
                directViewport = doc.directViewport,
                cameraProvider = cameraProvider,
                headsUpText = doc.statusText,
                viewportStats = stats,
                hudInsets = ViewportHudInsets(
                    headsUpTop = MAT_HEADS_UP_TOP,
                    topEnd = rightInset,
                    bottomStart = leftInset,
                    bottomEnd = rightInset,
                ),
                interactions = ViewportInteractions(
                    onViewportResize = doc::onPreviewResize,
                    onOrbit = { dy, dp -> doc.updateCamera { it.orbit(dy, dp) } },
                    onPan = { dx, dy -> doc.updateCamera { it.pan(dx, dy) } },
                    onZoom = { f -> doc.updateCamera { it.zoom(f) } },
                    onSpaceMouseFly = { motion, seconds, pivot, flight ->
                        doc.updateCamera { it.flown(motion, seconds, pivot, flight) }
                    },
                    onLookFrom = { v -> doc.updateCamera { it.lookFrom(v.x.toFloat(), v.y.toFloat(), v.z.toFloat()) } },
                    onSpinQuarter = { q -> doc.updateCamera { it.spinQuarter(q) } },
                ),
                modifier = if (useGraph) Modifier.weight(GRAPH_PREVIEW_WEIGHT).fillMaxWidth() else Modifier.fillMaxSize(),
            )
            if (useGraph) {
                Separator()
                DittoMatGraphPanel(
                    doc = doc,
                    modifier = Modifier.weight(GRAPH_CANVAS_WEIGHT).fillMaxWidth().padding(end = rightInset),
                )
            }
        }

        DittoMatTopPill(
            doc = doc,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = FLOATING_PANEL_GAP),
        )

        if (!useGraph) {
            DittoFloatingPanel(
                title = DittoMatStrings.matLayersTitle(),
                side = FloatingPanelSide.Left,
                width = leftWidth,
                collapsed = leftCollapsed,
                onToggleCollapsed = { leftCollapsed = !leftCollapsed },
                onResizeWidth = { leftWidth = it },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(FLOATING_PANEL_GAP)
                    .then(if (leftCollapsed) Modifier else Modifier.fillMaxHeight()),
            ) {
                MaterialLayerBody(doc, Modifier.weight(1f).fillMaxWidth())
            }
        }

        DittoFloatingPanel(
            title = DittoMatStrings.matInspectorTitle(),
            side = FloatingPanelSide.Right,
            width = rightWidth,
            collapsed = rightCollapsed,
            onToggleCollapsed = { rightCollapsed = !rightCollapsed },
            onResizeWidth = { rightWidth = it },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(FLOATING_PANEL_GAP)
                .then(if (rightCollapsed) Modifier else Modifier.fillMaxHeight()),
        ) {
            if (useGraph) {
                MaterialGraphInspectorBody(doc, Modifier.weight(1f).fillMaxWidth())
            } else {
                MaterialPropertiesBody(doc, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun DittoMatTopPill(doc: DittoMatDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val soloOptions = listOf(
        PbrChannelSolo.Lit,
        PbrChannelSolo.BaseColor,
        PbrChannelSolo.Normal,
        PbrChannelSolo.Roughness,
        PbrChannelSolo.Metallic,
        PbrChannelSolo.AmbientOcclusion,
        PbrChannelSolo.Emissive,
        PbrChannelSolo.Height,
        PbrChannelSolo.Opacity,
    )
    DittoFloatingTopPill(modifier = modifier) {
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Layers, size = 14.dp, tint = colors.accent)
        Spacer(Modifier.width(6.dp))
        Label(doc.data.name, style = LocalType.current.heading, color = colors.text)
        Spacer(Modifier.width(6.dp))
        DittoPillSegmented(
            selected = doc.data.useGraph,
            options = GRAPH_MODE_OPTIONS,
            label = { if (it) DittoMatStrings.matModeGraph() else DittoMatStrings.matModeLayers() },
            onSelect = doc::setUseGraph,
        )
        Spacer(Modifier.width(6.dp))
        Separator(Modifier.height(16.dp), vertical = true)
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
        Spacer(Modifier.width(4.dp))
        DittoDropdown(
            selected = doc.channelSolo,
            options = soloOptions,
            label = ::matChannelLabel,
            onSelect = doc::setSolo,
            modifier = Modifier.width(124.dp),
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
private fun MaterialLayerBody(doc: DittoMatDocument, modifier: Modifier) {
    val hasSelected = doc.selectedLayer() != null
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            IconButton(Icons.Plus, DittoMatStrings.matAddFill(), size = 24.dp) { doc.addLayer(MatLayerKind.Fill) }
            IconButton(Icons.Paint, DittoMatStrings.matAddPaint(), size = 24.dp) { doc.addLayer(MatLayerKind.Paint) }
            IconButton(Icons.Spline, DittoMatStrings.matAddGenerator(), size = 24.dp) { doc.addLayer(MatLayerKind.Generator) }
            IconButton(Icons.Filter, DittoMatStrings.matAddAdjustment(), size = 24.dp) { doc.addLayer(MatLayerKind.Adjustment) }
            IconButton(Icons.Layers, DittoMatStrings.matAddSmartGroup(), size = 24.dp) { doc.addLayer(MatLayerKind.SmartGroup) }
            Spacer(Modifier.weight(1f))
            IconButton(Icons.Duplicate, DittoMatStrings.matDuplicateLayer(), size = 24.dp, enabled = hasSelected) {
                doc.duplicateSelectedLayer()
            }
            IconButton(Icons.Trash, DittoMatStrings.matDeleteLayer(), size = 24.dp, enabled = hasSelected) {
                doc.removeSelectedLayer()
            }
        }
        if (doc.data.layers.isEmpty()) {
            EmptyMessage(DittoMatStrings.matLayerEmpty(), Modifier.fillMaxSize().padding(16.dp))
        } else {
            ScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                val topLayers = doc.data.layers
                for (revIdx in topLayers.indices.reversed()) {
                    val layer = topLayers[revIdx]
                    MaterialLayerRow(
                        doc = doc,
                        layer = layer,
                        depth = 0,
                        stackIndex = revIdx,
                        canMoveUp = revIdx < topLayers.lastIndex,
                        canMoveDown = revIdx > 0,
                    )
                    for (child in layer.children.reversed()) {
                        MaterialLayerRow(doc = doc, layer = child, depth = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialLayerRow(
    doc: DittoMatDocument,
    layer: MatLayer,
    depth: Int,
    stackIndex: Int = -1,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
) {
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
            .height(Metrics.rowHeight + 2.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null) { doc.selectedLayerId = layer.id }
            .padding(start = (6 + depth * 14).dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(
            icon = if (layer.visible) Icons.Eye else Icons.EyeOff,
            tooltip = null,
            tint = if (layer.visible) colors.textSecondary else colors.textDisabled,
            size = 20.dp,
            iconSize = 12.dp,
            onClick = { doc.toggleLayerVisible(layer.id) },
        )
        Box(
            Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(layer.baseR, layer.baseG, layer.baseB))
                .border(1.dp, if (layer.kind == MatLayerKind.Paint) colors.accent else colors.border, RoundedCornerShape(3.dp)),
        )
        Label(layer.name, color = if (layer.visible) colors.text else colors.textMuted, modifier = Modifier.weight(1f))
        Label(layer.kind.name, style = LocalType.current.small, color = colors.textMuted)
        if (depth == 0 && stackIndex >= 0) {
            IconButton(Icons.Up, DittoMatStrings.matMoveLayerUp(), size = 18.dp, iconSize = 11.dp, enabled = canMoveUp) {
                doc.moveTopLayer(stackIndex, stackIndex + 1)
            }
            IconButton(Icons.ChevronDown, DittoMatStrings.matMoveLayerDown(), size = 18.dp, iconSize = 11.dp, enabled = canMoveDown) {
                doc.moveTopLayer(stackIndex, stackIndex - 1)
            }
        }
    }
}

@Composable
private fun MaterialPropertiesBody(doc: DittoMatDocument, modifier: Modifier) {
    var labelWidth by remember { mutableStateOf(112.dp) }
    val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 96.0..180.0) { labelWidth = it } }
    val selected = doc.selectedLayer()

    CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
        ScrollColumn(modifier, Modifier.padding(top = 0.dp, bottom = 8.dp)) {
            MaterialSettingsSection(doc)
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
private fun MaterialSettingsSection(doc: DittoMatDocument) {
    MatSection(DittoMatStrings.matSectionSettings(), Icons.Settings) {
        FieldRow(DittoMatStrings.matFieldAlignment()) {
            DittoDropdown(
                selected = doc.data.alignment,
                options = MatAlignment.entries,
                label = ::matAlignmentLabel,
                onSelect = doc::setAlignment,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun matAlignmentLabel(alignment: MatAlignment): String = when (alignment) {
    MatAlignment.BrushAligned -> DittoMatStrings.matAlignBrush()
    MatAlignment.ModelAligned -> DittoMatStrings.matAlignModel()
    MatAlignment.WorldAligned -> DittoMatStrings.matAlignWorld()
    MatAlignment.Uv -> DittoMatStrings.matAlignUv()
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
            DittoDropdown(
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
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label(DittoMatStrings.matFieldChannels(), style = LocalType.current.small, color = colors.textSecondary)
            ChannelToggleChips(
                items = listOf(
                    ChannelChipItem(DittoMatStrings.matChannelBase(), layer.enableBaseColor, colors.accent) {
                        doc.updateSelectedLayer { it.copy(enableBaseColor = !it.enableBaseColor) }
                    },
                    ChannelChipItem(DittoMatStrings.matChannelRoughness(), layer.enableRoughness, colors.axisY) {
                        doc.updateSelectedLayer { it.copy(enableRoughness = !it.enableRoughness) }
                    },
                    ChannelChipItem(DittoMatStrings.matChannelMetallic(), layer.enableMetallic, colors.axisZ) {
                        doc.updateSelectedLayer { it.copy(enableMetallic = !it.enableMetallic) }
                    },
                    ChannelChipItem(DittoMatStrings.matFieldHeight(), layer.enableHeight, colors.warning) {
                        doc.updateSelectedLayer { it.copy(enableHeight = !it.enableHeight) }
                    },
                    ChannelChipItem(DittoMatStrings.matChannelEmissive(), layer.enableEmissive, colors.axisX) {
                        doc.updateSelectedLayer { it.copy(enableEmissive = !it.enableEmissive) }
                    },
                ),
            )
        }
        HsvColorFieldRow(
            label = DittoMatStrings.matChannelBase(),
            r = layer.baseR,
            g = layer.baseG,
            b = layer.baseB,
            onChange = { r, g, b -> doc.updateSelectedLayer { it.copy(baseR = r, baseG = g, baseB = b) } },
        )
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
            DittoDropdown(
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
            DittoDropdown(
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
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextInput(
                    value = ch.name,
                    onCommit = { next -> doc.renameCustomChannel(ch.name, next) },
                    modifier = Modifier.weight(0.85f),
                )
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
                IconButton(
                    icon = Icons.Trash,
                    tooltip = DittoMatStrings.matDeleteCustom(),
                    size = 20.dp,
                    iconSize = 12.dp,
                    onClick = { doc.removeCustomChannel(ch.name) },
                )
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
    modifier: Modifier = Modifier.fillMaxWidth(),
    onChange: (Float) -> Unit,
) {
    DittoSliderField(
        value = value,
        range = range.start.toFloat()..range.endInclusive.toFloat(),
        onChange = onChange,
        modifier = modifier,
    )
}

private fun matChannelLabel(solo: PbrChannelSolo): String = when (solo) {
    PbrChannelSolo.Lit -> DittoMatStrings.matChannelLit()
    PbrChannelSolo.BaseColor -> DittoMatStrings.matChannelBase()
    PbrChannelSolo.Normal -> DittoMatStrings.matChannelNormal()
    PbrChannelSolo.Roughness -> DittoMatStrings.matChannelRoughness()
    PbrChannelSolo.Metallic -> DittoMatStrings.matChannelMetallic()
    PbrChannelSolo.AmbientOcclusion -> DittoMatStrings.matChannelAo()
    PbrChannelSolo.Emissive -> DittoMatStrings.matChannelEmissive()
    PbrChannelSolo.Height -> DittoMatStrings.matChannelHeight()
    PbrChannelSolo.Opacity -> DittoMatStrings.matChannelOpacity()
}
