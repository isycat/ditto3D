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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.CHANNEL_ID_BASE_COLOR
import com.isycat.ditto3d.core.CHANNEL_ID_EMISSIVE
import com.isycat.ditto3d.core.CHANNEL_ID_HEIGHT
import com.isycat.ditto3d.core.CHANNEL_ID_METALLIC
import com.isycat.ditto3d.core.CHANNEL_ID_OPACITY
import com.isycat.ditto3d.core.CHANNEL_ID_ROUGHNESS
import com.isycat.ditto3d.core.ChannelSettings
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.core.PolygonFillModeKind
import com.isycat.ditto3d.core.SmartMaterialPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.ChannelChipItem
import com.isycat.ditto3d.viewport.ChannelToggleChips
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.FlatSegmentItem
import com.isycat.ditto3d.viewport.FlatSegmentedRail
import com.isycat.ditto3d.viewport.HsvColorFieldRow
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.ditto3d.viewport.canvasPointerDrag
import com.isycat.ditto3d.viewport.onModifiedPrimaryClick
import com.isycat.ditto3d.viewport.onSecondaryClick
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.EditorColors
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.Separator
import toolkit.ui.rememberHover
import kotlin.math.abs
import kotlin.math.roundToInt

private const val FILTER_CLEAR = -1
private const val FILTER_LEVELS = 0
private const val FILTER_HSL = 1
private const val FILTER_BLUR = 2
private const val FILTER_SHARPEN = 3
private const val FILTER_INVERT = 4
private const val LAYER_DRAG_SLOP_PX = 6f
private const val LAYER_DRAG_Z = 4f
private const val LAYER_DRAG_ALPHA = 0.88f
private const val STENCIL_SCALE_MIN = 0.05
private const val STENCIL_SCALE_MAX = 4.0
private const val EMISSIVE_TOGGLE_EPS = 0.001f
private const val DEFAULT_EMISSIVE_G = 0.45f
private const val DEFAULT_EMISSIVE_B = 0.12f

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
    PaintBrushMaterialSection(doc)
}

@Composable
internal fun PaintLayersPanelSections(doc: Ditto3dDocument) {
    PaintLayersSection(doc)
    FaceGroupsSection(doc, ModelToolMode.Paint)
    TextureSetAndSeamlessSection(doc)
}

private val TEXTURE_RES_OPTIONS = listOf(512, 1024, 2048, 4096)

@Composable
private fun TextureSetAndSeamlessSection(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    val activeId = doc.state.activeObjectId
    val texSet = activeId?.let { doc.texturesByMesh[it]?.firstOrNull() }
    val sectionTitle = if ((texSet?.udimCols ?: 1) * (texSet?.udimRows ?: 1) > 1) {
        Ditto3dStrings.paintTextureTiles(cols = texSet?.udimCols ?: 1, rows = texSet?.udimRows ?: 1)
    } else {
        Ditto3dStrings.paintTextureSet()
    }
    InspectorSection(title = sectionTitle, icon = Icons.Grid, defaultCollapsed = true) {
        TippedFieldRow(
            Ditto3dStrings.paintResolution(),
            Ditto3dStrings.paintResolutionTip(),
        ) {
            DittoDropdown(
                selected = brush.textureResolution,
                options = TEXTURE_RES_OPTIONS,
                label = { Ditto3dStrings.paintPixels(it) },
                onSelect = { res -> doc.paint.reprojectActiveResolution(res) },
                modifier = Modifier.weight(1f),
            )
        }
        PaintColorAndUdimRows(doc)
        TippedFieldRow(
            Ditto3dStrings.paintSeamBlend(),
            Ditto3dStrings.paintSeamTip(),
        ) {
            DpiMatchedSlider(
                value = brush.seamBlendPx.toFloat(),
                range = 0.0..8.0,
                onChange = { v -> doc.paint.setSeamBlendPx(v.roundToInt()) },
                modifier = Modifier.weight(1f),
                decimals = 0,
                suffix = " px",
            )
        }
        TippedFieldRow(
            Ditto3dStrings.paintStrokes(),
            Ditto3dStrings.paintStrokesTip(),
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(
                    Ditto3dStrings.paintProjected(doc.paintStrokeCount),
                    style = LocalType.current.small,
                    color = LocalColors.current.textMuted,
                )
                Button(Ditto3dStrings.paintReproject()) { doc.paint.reprojectActiveResolution(brush.textureResolution) }
            }
        }
        HeightDisplacementControls(doc)
        TippedFieldRow(
            Ditto3dStrings.paintDisplace(),
            Ditto3dStrings.paintDisplaceTip(),
        ) {
            DpiMatchedSlider(
                value = brush.displacementStrength,
                range = -0.5..0.5,
                onChange = { v -> doc.paint.updateBrush { it.copy(displacementStrength = v) } },
                modifier = Modifier.weight(1f),
            )
        }
        Button(Ditto3dStrings.paintApplyDisplacement()) { doc.paint.applyCrackFreeDisplacement() }
    }
}

@Composable
private fun HeightDisplacementControls(doc: Ditto3dDocument) {
    val prefs = doc.state.viewportPrefs
    TippedFieldRow(
        "Height Displacement",
        "Deform mesh geometry and parallax live in the viewport from the painted heightmap",
    ) {
        Checkbox(
            prefs.heightDisplacementEnabled,
            onChange = doc::setViewportHeightDisplacementEnabled,
        )
    }
    if (prefs.heightDisplacementEnabled) {
        TippedFieldRow(
            "Displacement Depth",
            "Live height displacement depth in scene units",
        ) {
            DpiMatchedSlider(
                value = prefs.heightDisplacementScale,
                range = 0.0..0.25,
                onChange = doc::setViewportHeightDisplacementScale,
                modifier = Modifier.weight(1f),
                decimals = 3,
            )
        }
    }
}

@Composable
internal fun PaintStudioSections(doc: Ditto3dDocument) {
    PaintBrushPanelSections(doc)
    PaintLayersPanelSections(doc)
}

@Composable
private fun PaintLayersSection(doc: Ditto3dDocument) {
    val selectedLayer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PaintLayersToolbar(doc = doc, selectedLayer = selectedLayer)
        PaintLayerList(doc = doc, layers = doc.materialLayers)
        if (selectedLayer != null) {
            Separator()
            SelectedLayerSettingsCard(doc = doc, layer = selectedLayer)
        }
    }
}

@Composable
private fun SelectedLayerSettingsCard(doc: Ditto3dDocument, layer: MaterialLayerItem) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(8.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.header)
            .border(1.dp, colors.border, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Label("Layer Settings", style = type.heading, color = colors.text, modifier = Modifier.weight(1f))
            Label(layer.kind, style = type.small, color = colors.textMuted)
            IconButton(
                icon = Icons.Settings,
                tooltip = Ditto3dStrings.paintChannelSettings(),
                size = 20.dp,
                iconSize = 12.dp,
            ) { doc.openChannelSettings() }
        }
        Separator()
        TippedFieldRow(Ditto3dStrings.paintBlendMode(), Ditto3dStrings.paintBlendTip()) {
            DittoDropdown(
                selected = PaintBlendMode.fromCode(layer.blendMode),
                options = PaintBlendMode.ordered,
                separatorBefore = { it in PaintBlendMode.categoryStarts },
                label = { it.label },
                onSelect = { mode -> doc.paint.updateLayerProps(layer.id, layer.opacity, mode.code) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.paintOpacity(), Ditto3dStrings.paintOpacityTip()) {
            DpiPercentSlider(
                value = layer.opacity,
                onChange = { op -> doc.paint.updateLayerProps(layer.id, op, layer.blendMode) },
                modifier = Modifier.weight(1f),
            )
        }
        LayerChannelToggleRow(doc, layer)
    }
}

@Composable
internal fun FillLayerPropertiesSection(doc: Ditto3dDocument, layerId: Int) {
    val cfg = doc.paint.fillConfigFor(layerId)

    InspectorSection(
        title = Ditto3dStrings.paintFillProperties(),
        icon = Icons.Layers,
        headerActions = {
            IconButton(
                icon = Ditto3dActionIcons.save,
                tooltip = "Save current material as preset",
                size = 20.dp,
                iconSize = 12.dp,
            ) { doc.saveMaterialDialogOpen = true }
            IconButton(
                icon = Icons.Layers,
                tooltip = Ditto3dStrings.paintEditMaterial(),
                size = 20.dp,
                iconSize = 12.dp,
            ) {
                cfg.materialPresetName?.let { name -> doc.state = doc.state.copy(activeMaterialName = name) }
                doc.paint.openActiveMaterialInEditor()
            }
        },
    ) {
        MaterialShelfFieldRow(
            selectedName = cfg.materialPresetName,
            uniformColor = Color(cfg.baseR.coerceIn(0f, 1f), cfg.baseG.coerceIn(0f, 1f), cfg.baseB.coerceIn(0f, 1f)),
            onSelect = { chosen ->
                if (chosen == null) {
                    doc.paint.updateFillLayer(layerId) { it.copy(materialPresetName = null) }
                } else {
                    val mat = DittoMatRegistry.findByName(chosen)
                    doc.paint.updateFillLayer(layerId, refreshMaterial = true) { fillConfigFromPreset(mat, it) }
                }
            },
            onNewMaterial = { doc.paint.createAndEditNewMaterial() },
            onSaveCurrent = { doc.saveMaterialDialogOpen = true },
        )
        TippedFieldRow(
            Ditto3dStrings.paintProjection(),
            Ditto3dStrings.paintProjectionTip(),
        ) {
            DittoDropdown(
                selected = cfg.projection,
                options = FillProjectionKind.entries,
                label = { it.name },
                onSelect = { proj -> doc.paint.updateFillLayer(layerId) { it.copy(projection = proj) } },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.paintTiling(), Ditto3dStrings.paintTilingTip()) {
            DpiMatchedSlider(cfg.tiling, 0.25..16.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(tiling = v) }
            }, Modifier.weight(1f))
        }
        TippedFieldRow(Ditto3dStrings.paintOffsetU(), Ditto3dStrings.paintOffsetUTip()) {
            DpiMatchedSlider(cfg.offsetU, -1.0..1.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(offsetU = v) }
            }, Modifier.weight(1f))
        }
        TippedFieldRow(Ditto3dStrings.paintOffsetV(), Ditto3dStrings.paintOffsetVTip()) {
            DpiMatchedSlider(cfg.offsetV, -1.0..1.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(offsetV = v) }
            }, Modifier.weight(1f))
        }
        TippedFieldRow(Ditto3dStrings.paintUvRotation(), Ditto3dStrings.paintRotationTip()) {
            DpiMatchedSlider(cfg.rotationDeg, -180.0..180.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(rotationDeg = v) }
            }, Modifier.weight(1f), decimals = 0, suffix = "°")
        }
        if (cfg.projection == FillProjectionKind.Triplanar) {
            TippedFieldRow(
                Ditto3dStrings.paintTriplanarBlend(),
                Ditto3dStrings.paintTriplanarTip(),
            ) {
                DpiMatchedSlider(cfg.triplanarHardness, 0.5..16.0, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(triplanarHardness = v) }
                }, Modifier.weight(1f), decimals = 1)
            }
        }
        TippedFieldRow(Ditto3dStrings.paintEdgeBlend(), Ditto3dStrings.paintEdgeTip()) {
            DpiMatchedSlider(cfg.tileEdgeBlend, 0.0..0.45, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(tileEdgeBlend = v) }
            }, Modifier.weight(1f))
        }
        if (cfg.materialPresetName == null) {
            HsvColorFieldRow(
                label = Ditto3dStrings.channelBaseColor(),
                r = cfg.baseR,
                g = cfg.baseG,
                b = cfg.baseB,
                onChange = { r, g, b -> doc.paint.updateFillLayer(layerId) { it.copy(baseR = r, baseG = g, baseB = b) } },
                tooltip = Ditto3dStrings.paintBaseTip(),
            )
            TippedFieldRow(
                Ditto3dStrings.channelRoughness(),
                Ditto3dStrings.paintRoughnessTip(),
            ) {
                DpiPercentSlider(cfg.roughness, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(roughness = v) }
                }, Modifier.weight(1f), 0.02..1.0)
            }
            TippedFieldRow(
                Ditto3dStrings.channelMetallic(),
                Ditto3dStrings.paintMetallicTip(),
            ) {
                DpiPercentSlider(cfg.metallic, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(metallic = v) }
                }, Modifier.weight(1f))
            }
            TippedFieldRow(
                Ditto3dStrings.channelHeight(),
                Ditto3dStrings.paintHeightTip(),
            ) {
                DpiMatchedSlider(cfg.height, -1.0..1.0, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(height = v) }
                }, Modifier.weight(1f))
            }
            TippedFieldRow(
                Ditto3dStrings.paintOpacity(),
                Ditto3dStrings.paintFillOpacityTip(),
            ) {
                DpiMatchedSlider(cfg.opacity, 0.0..1.0, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(opacity = v) }
                }, Modifier.weight(1f))
            }
        }
        HsvColorFieldRow(
            label = Ditto3dStrings.channelEmissive(),
            r = cfg.emissiveR,
            g = cfg.emissiveG,
            b = cfg.emissiveB,
            onChange = { r, g, b ->
                doc.paint.updateFillLayer(layerId) { it.copy(emissiveR = r, emissiveG = g, emissiveB = b) }
            },
            tooltip = Ditto3dStrings.paintEmissionTip(),
        )
        TippedFieldRow(Ditto3dStrings.paintGlow(), Ditto3dStrings.paintGlowTip()) {
            DpiMatchedSlider(cfg.emissiveStrength, 0.0..4.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(emissiveStrength = v) }
            }, Modifier.weight(1f))
        }
        val customChannels = doc.state.projectSettings.customChannels()
        for (channel in customChannels) {
            val currentVal = cfg.customValues[channel.name] ?: channel.defaultValue
            TippedFieldRow(channel.name, Ditto3dStrings.paintFillCustomTip()) {
                DpiPercentSlider(currentVal, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(customValues = it.customValues + (channel.name to v)) }
                }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PaintLayerList(doc: Ditto3dDocument, layers: List<MaterialLayerItem>) {
    val colors = LocalColors.current
    val density = LocalDensity.current
    val rowPitchPx = with(density) { (Metrics.rowHeight + 4.dp).toPx() }
    var dragFromVisual by remember { mutableIntStateOf(-1) }
    var dragTargetVisual by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val count = layers.size
        for (visualIdx in 0 until count) {
            val stackIdx = count - 1 - visualIdx
            val layer = layers[stackIdx]
            val isDragging = dragFromVisual == visualIdx
            val showInsertAbove = dragFromVisual >= 0 && dragTargetVisual == visualIdx && dragFromVisual > visualIdx
            val showInsertBelow = dragFromVisual >= 0 && dragTargetVisual == visualIdx && dragFromVisual < visualIdx
            if (showInsertAbove) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(colors.accent, RoundedCornerShape(1.dp)))
            }
            PaintLayerRow(
                doc = doc,
                layer = layer,
                stackIndex = stackIdx,
                canMoveUp = stackIdx < layers.lastIndex,
                canMoveDown = stackIdx > 0,
                isDragging = isDragging,
                dragTranslationY = if (isDragging) dragOffsetY else 0f,
                onDragStart = {
                    dragFromVisual = visualIdx
                    dragTargetVisual = visualIdx
                    dragOffsetY = 0f
                },
                onDragOffsetY = { totalDy ->
                    dragOffsetY = totalDy
                    val stepShift = (totalDy / rowPitchPx).roundToInt()
                    dragTargetVisual = (visualIdx + stepShift).coerceIn(0, (count - 1).coerceAtLeast(0))
                },
                onDragEnd = {
                    val fromV = dragFromVisual
                    val toV = dragTargetVisual
                    dragFromVisual = -1
                    dragTargetVisual = -1
                    dragOffsetY = 0f
                    if (fromV >= 0 && toV >= 0 && fromV != toV) {
                        val fromStack = count - 1 - fromV
                        val toStack = count - 1 - toV
                        doc.paint.moveLayer(fromStack, toStack)
                    }
                },
            )
            if (showInsertBelow) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(colors.accent, RoundedCornerShape(1.dp)))
            }
        }
    }
}

@Composable
private fun PaintLayerRow(
    doc: Ditto3dDocument,
    layer: MaterialLayerItem,
    stackIndex: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    isDragging: Boolean,
    dragTranslationY: Float,
    onDragStart: () -> Unit,
    onDragOffsetY: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val colors = LocalColors.current
    val hover = rememberHover()
    var contextMenuOpen by remember { mutableStateOf(false) }
    var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var pressRootY by remember { mutableFloatStateOf(0f) }
    var moved by remember { mutableStateOf(false) }
    var pressShift by remember { mutableStateOf(false) }
    var pressCtrl by remember { mutableStateOf(false) }
    val selected = doc.activePaintLayerId == layer.id || layer.id in doc.selectedPaintLayerIds
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) LAYER_DRAG_Z else 0f)
            .graphicsLayer {
                translationY = dragTranslationY
                alpha = if (isDragging) LAYER_DRAG_ALPHA else 1f
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Metrics.rowHeight + 2.dp)
                .onGloballyPositioned { rowCoords = it }
                .clip(RoundedCornerShape(4.dp))
                .background(bg)
                .hoverable(hover.source)
                .pointerHoverIcon(PointerIcon.Hand)
                .onSecondaryClick {
                    if (layer.id !in doc.selectedPaintLayerIds) doc.selectedPaintLayerIds = setOf(layer.id)
                    doc.activePaintLayerId = layer.id
                    contextMenuOpen = true
                }
                .canvasPointerDrag(
                    onPress = { s ->
                        val rootY = rowCoords?.localToRoot(Offset(s.x, s.y))?.y ?: s.y
                        pressRootY = rootY
                        moved = false
                    },
                    onDrag = { s ->
                        val rootY = rowCoords?.localToRoot(Offset(s.x, s.y))?.y ?: s.y
                        val totalDy = rootY - pressRootY
                        if (!moved && abs(totalDy) > LAYER_DRAG_SLOP_PX) {
                            moved = true
                            doc.activePaintLayerId = layer.id
                            onDragStart()
                        }
                        if (moved) {
                            onDragOffsetY(totalDy)
                        }
                    },
                    onRelease = {
                        if (moved) {
                            moved = false
                            onDragEnd()
                        } else {
                            selectPaintLayer(doc, layer.id, shift = pressShift, ctrl = pressCtrl)
                        }
                    },
                )
                .onModifiedPrimaryClick { shift, ctrl ->
                    pressShift = shift
                    pressCtrl = ctrl
                }
                .padding(start = (6 + layer.depth * 14).dp, end = 6.dp),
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
            if (layer.kind == "Group") {
                Icon(Icons.Directory, size = 14.dp, tint = colors.accent)
            } else {
                PaintLayerSwatch(doc, layer)
            }
            if (layer.hasMask) {
                PaintLayerMaskThumbnail(doc, layer, selected)
            }
            Label(layer.name, color = if (layer.visible) colors.text else colors.textMuted, modifier = Modifier.weight(1f))
            if (!layer.anchorName.isNullOrBlank()) {
                Icon(Icons.Link, size = 11.dp, tint = colors.accent)
            }
            Label(layer.kind, style = LocalType.current.small, color = colors.textMuted)
        }
        if (contextMenuOpen) {
            ActionBarPopupMenu(
                onDismiss = { contextMenuOpen = false },
                preferAbove = false,
                alignEnd = true,
                items = paintLayerContextMenuItems(doc, layer, stackIndex, canMoveUp, canMoveDown),
            )
        }
    }
}

@Composable
private fun PaintLayersToolbar(doc: Ditto3dDocument, selectedLayer: MaterialLayerItem?) {
    var maskMenuOpen by remember { mutableStateOf(false) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var smartMatMenuOpen by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Ditto3dActionIcons.addFill, Ditto3dStrings.paintAddFill(), size = 24.dp) { doc.paint.addFillLayer() }
        IconButton(Ditto3dActionIcons.addPaint, Ditto3dStrings.paintAddPaint(), size = 24.dp) { doc.paint.addPaintLayer() }
        Box {
            IconButton(Icons.Layers, Ditto3dStrings.paintSmartMaterials(), size = 24.dp, selected = smartMatMenuOpen) {
                smartMatMenuOpen = true
            }
            if (smartMatMenuOpen) {
                ActionBarPopupMenu(
                    onDismiss = { smartMatMenuOpen = false },
                    items = smartMaterialMenuItems(doc),
                )
            }
        }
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
                    items = paintMaskMenuItems(doc, selectedLayer.id),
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
                    items = paintFilterMenuItems(doc, selectedLayer.id),
                )
            }
        }
        IconButton(Icons.Duplicate, Ditto3dStrings.paintLayerDuplicate(), size = 24.dp, enabled = selectedLayer != null) {
            selectedLayer?.let { doc.paint.duplicateActiveLayer(it.id) }
        }
        Spacer(Modifier.weight(1f))
        Box {
            IconButton(Ditto3dActionIcons.more, "More", size = 24.dp, selected = moreMenuOpen) { moreMenuOpen = true }
            if (moreMenuOpen) {
                ActionBarPopupMenu(
                    onDismiss = { moreMenuOpen = false },
                    alignEnd = true,
                    items = layersMoreMenuItems(doc),
                )
            }
        }
    }
}

private fun layersMoreMenuItems(doc: Ditto3dDocument): List<MenuItem> = buildList {
    add(MenuItem(Ditto3dStrings.paintAddGroup(), icon = Icons.Directory) { doc.paint.addGroupLayer() })
    if (doc.selectedPaintLayerIds.isNotEmpty()) {
        add(MenuItem("Group Selected Layers", icon = Icons.Directory) { doc.paint.groupSelectedLayers() })
    }
    add(MenuItem.SEPARATOR)
    add(MenuItem("Import Material (.dittomat, .mtlx)\u2026", icon = Icons.File) { doc.paint.pickAndImportMaterialFile() })
    add(MenuItem(Ditto3dStrings.materialBakeMaps(), icon = Icons.Tools) { doc.bakeMapsDialogOpen = true })
    add(
        MenuItem(
            label = Ditto3dStrings.paintExportMaps(),
            icon = Icons.Link,
            children = PbrExportPreset.entries.map { preset ->
                MenuItem(preset.label) { Ditto3dSubstanceParity.exportWithPreset(doc, preset) }
            } + listOf(
                MenuItem.SEPARATOR,
                MenuItem("Export 3MF\u2026") { doc.openExportDialog(com.isycat.ditto3d.kernel.MeshExportFormat.ThreeMf) },
            ),
        ),
    )
}

private fun smartMaterialMenuItems(doc: Ditto3dDocument): List<MenuItem> = buildList {
    DittoMatRegistry.library.forEach { mat ->
        add(MenuItem(mat.name) { doc.paint.addMaterialLayer(mat.name) })
    }
    add(MenuItem.SEPARATOR)
    add(
        MenuItem(
            label = "Procedural Smart Materials",
            children = SmartMaterialPreset.entries.map { preset -> MenuItem(preset.label) { doc.paint.applySmartMaterial(preset) } },
        ),
    )
    add(MenuItem.SEPARATOR)
    add(MenuItem("New Material\u2026", icon = Icons.Plus) { doc.paint.createAndEditNewMaterial() })
    add(MenuItem("Load Material from File\u2026", icon = Icons.Directory) { doc.paint.pickAndImportMaterialFile() })
}

private fun paintMaskMenuItems(doc: Ditto3dDocument, layerId: Int): List<MenuItem> = listOf(
    MenuItem(Ditto3dStrings.paintMaskWhite()) { doc.paint.addMaskFill(layerId, white = true) },
    MenuItem(Ditto3dStrings.paintMaskBlack()) { doc.paint.addMaskFill(layerId, white = false) },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.paintAddCurvatureMask()) { doc.paint.addSmartMask(layerId, "curvature") },
    MenuItem(Ditto3dStrings.paintAddAoMask()) { doc.paint.addSmartMask(layerId, "ao") },
    MenuItem(Ditto3dStrings.paintWorldMask()) { doc.paint.addWorldNormalMask(layerId) },
    MenuItem(Ditto3dStrings.paintPositionMask()) { doc.paint.addPositionMask(layerId) },
    MenuItem(Ditto3dStrings.paintMaskNoise()) { doc.paint.addNoiseMask(layerId) },
) + paintAnchorMaskMenuItems(doc, layerId) + listOf(
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.paintMaskInvert()) { doc.paint.invertLayerMask(layerId) },
    MenuItem(Ditto3dStrings.paintMaskClear()) { doc.paint.clearLayerMask(layerId) },
)

private fun paintFilterMenuItems(doc: Ditto3dDocument, layerId: Int): List<MenuItem> = listOf(
    MenuItem(Ditto3dStrings.paintFilterLevels()) { doc.paint.applyLayerFilter(layerId, FILTER_LEVELS) },
    MenuItem(Ditto3dStrings.paintFilterHsl()) { doc.paint.applyLayerFilter(layerId, FILTER_HSL) },
    MenuItem(Ditto3dStrings.paintFilterBlur()) { doc.paint.applyLayerFilter(layerId, FILTER_BLUR) },
    MenuItem(Ditto3dStrings.paintFilterSharpen()) { doc.paint.applyLayerFilter(layerId, FILTER_SHARPEN) },
    MenuItem(Ditto3dStrings.paintFilterInvert()) { doc.paint.applyLayerFilter(layerId, FILTER_INVERT) },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.paintFilterClear()) { doc.paint.applyLayerFilter(layerId, FILTER_CLEAR) },
)

@Composable
private fun PaintLayerMaskThumbnail(doc: Ditto3dDocument, layer: MaterialLayerItem, layerSelected: Boolean) {
    val colors = LocalColors.current
    val editingMask = layerSelected && doc.state.paintBrush.tool == PaintToolKind.MaskPaint
    Box(
        modifier = Modifier
            .size(14.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xFFD8D8E0))
            .border(
                width = if (editingMask) 1.5.dp else 1.dp,
                color = if (editingMask) colors.accent else colors.borderStrong,
                shape = RoundedCornerShape(3.dp),
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable {
                doc.activePaintLayerId = layer.id
                doc.paint.updateBrush { it.copy(tool = PaintToolKind.MaskPaint) }
            },
    )
}

private fun paintLayerContextMenuItems(
    doc: Ditto3dDocument,
    layer: MaterialLayerItem,
    stackIndex: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
): List<MenuItem> = buildList {
    val multi = doc.selectedPaintLayerIds.size > 1
    add(MenuItem(if (multi) "Group Selected Layers" else "Group Layer", icon = Icons.Directory) { doc.paint.groupSelectedLayers() })
    if (layer.kind == "Group") add(MenuItem("Ungroup") { doc.paint.ungroupLayer(layer.id) })
    add(MenuItem.SEPARATOR)
    add(
        MenuItem(if (layer.visible) Ditto3dStrings.actionHide() else Ditto3dStrings.actionShow()) {
            doc.paint.toggleLayerVisible(layer.id)
        },
    )
    add(MenuItem(Ditto3dStrings.paintLayerDuplicate()) { doc.paint.duplicateActiveLayer(layer.id) })
    add(MenuItem(Ditto3dStrings.paintAddAnchor()) { doc.paint.tagAnchorPoint(layer.id, layer.name) })
    addAll(paintGroupContextItems(doc, layer))
    add(MenuItem(label = Ditto3dStrings.paintToolMask(), children = paintMaskMenuItems(doc, layer.id)))
    add(MenuItem(label = Ditto3dStrings.paintLayerFilters(), children = paintFilterMenuItems(doc, layer.id)))
    if (canMoveUp || canMoveDown) add(MenuItem.SEPARATOR)
    if (canMoveUp) add(MenuItem(Ditto3dStrings.paintMoveUp()) { doc.paint.moveLayer(stackIndex, stackIndex + 1) })
    if (canMoveDown) add(MenuItem(Ditto3dStrings.paintMoveDown()) { doc.paint.moveLayer(stackIndex, stackIndex - 1) })
    add(MenuItem.SEPARATOR)
    add(MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete())) { doc.paint.removeLayer(layer.id) })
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

    InspectorSection(
        title = Ditto3dStrings.paintBrush(),
        icon = Icons.Paint,
        headerActions = {
            IconButton(
                icon = Ditto3dActionIcons.save,
                tooltip = "Save current brush as preset",
                size = 20.dp,
                iconSize = 12.dp,
            ) { doc.saveBrushDialogOpen = true }
        },
    ) {
        BrushPresetShelfFieldRow(doc)
        PaintCloneAndStencilRows(doc)
        if (brush.tool == PaintToolKind.PolygonFill) {
            TippedFieldRow(
                Ditto3dStrings.paintFillScope(),
                Ditto3dStrings.paintFillScopeTip(),
            ) {
                DittoDropdown(
                    selected = brush.polygonFillMode,
                    options = PolygonFillModeKind.entries,
                    label = { it.label },
                    onSelect = { m -> doc.paint.updateBrush { it.copy(polygonFillMode = m) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (brush.tool == PaintToolKind.MaskPaint) {
            TippedFieldRow(Ditto3dStrings.paintToolMask(), Ditto3dStrings.paintMaskTip()) {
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
        TippedFieldRow(Ditto3dStrings.brushRadius(), Ditto3dStrings.paintRadiusTip()) {
            DpiMatchedSlider(
                brush.radius,
                0.002..2.5,
                { v -> doc.paint.updateBrush { it.copy(radius = v) } },
                Modifier.weight(1f),
                decimals = 3,
            )
        }
        TippedFieldRow(Ditto3dStrings.brushStrength(), Ditto3dStrings.paintStrengthTip()) {
            DpiPercentSlider(brush.strength, { v -> doc.paint.updateBrush { it.copy(strength = v) } }, Modifier.weight(1f), 0.05..1.0)
        }
        TippedFieldRow(Ditto3dStrings.brushFlow(), Ditto3dStrings.paintFlowTip()) {
            DpiPercentSlider(brush.flow, { v -> doc.paint.updateBrush { it.copy(flow = v) } }, Modifier.weight(1f), 0.05..1.0)
        }
        TippedFieldRow(Ditto3dStrings.brushFalloff(), Ditto3dStrings.paintFalloffTip()) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                DittoDropdown(
                    selected = FalloffCurve.entries.getOrElse(brush.falloffOrdinal) { FalloffCurve.Smooth },
                    options = FalloffCurve.entries,
                    label = { it.name },
                    onSelect = { curve -> doc.paint.updateBrush { it.copy(falloffOrdinal = curve.ordinal) } },
                    modifier = Modifier.weight(1f),
                )
                DpiPercentSlider(
                    value = brush.falloffHardness,
                    onChange = { h -> doc.paint.updateBrush { it.copy(falloffHardness = h) } },
                    modifier = Modifier.weight(0.75f),
                )
            }
        }
        TippedFieldRow(
            Ditto3dStrings.brushSpacing(),
            Ditto3dStrings.paintSpacingTip(),
        ) {
            DpiPercentSlider(brush.spacing, { v -> doc.paint.updateBrush { it.copy(spacing = v) } }, Modifier.weight(1f), 0.03..0.60)
        }
        val isStencil = brush.tool == PaintToolKind.Stencil
        val alphaLabel = if (isStencil) Ditto3dStrings.paintToolStencil() else Ditto3dStrings.paintAlpha()
        val alphaTip = if (isStencil) {
            "Image projected in camera space as a stencil mask (shares your loaded Alpha images)."
        } else {
            Ditto3dStrings.paintAlphaTip()
        }
        TippedFieldRow(alphaLabel, alphaTip) {
            val customAlpha = brush.customAlphaName
            val loadedNames = doc.paint.loadedAlphas.map { it.fileName }
            val alphaOptions = buildList<String?> {
                add(null)
                addAll(loadedNames)
                if (customAlpha != null && customAlpha !in loadedNames) add(customAlpha)
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                DittoDropdown(
                    selected = customAlpha,
                    options = alphaOptions,
                    label = { it ?: "None" },
                    onSelect = { chosen ->
                        if (chosen == null) {
                            doc.paint.clearPaintAlpha()
                        } else {
                            doc.paint.loadedAlphas.firstOrNull { it.fileName == chosen }?.let {
                                doc.paint.selectLoadedPaintAlpha(it)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                if (customAlpha != null) {
                    IconButton(Icons.Close, Ditto3dStrings.paintClearAlpha(), size = Metrics.fieldHeight, iconSize = 10.dp) {
                        doc.paint.clearPaintAlpha()
                    }
                }
                IconButton(Icons.Directory, Ditto3dStrings.paintLoadAlpha(), size = Metrics.fieldHeight, iconSize = 12.dp) {
                    doc.paint.pickAndLoadPaintAlpha()
                }
            }
        }
        if (brush.customAlphaName != null || isStencil) {
            TippedFieldRow(Ditto3dStrings.paintAngle(), Ditto3dStrings.paintAngleTip()) {
                DpiMatchedSlider(
                    value = brush.angleDeg,
                    range = 0.0..360.0,
                    onChange = { deg ->
                        if (brush.customAlphaName != null) {
                            doc.paint.reapplyCustomPaintAlphaAngle(deg)
                        } else {
                            doc.paint.updateBrush { it.copy(angleDeg = deg) }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    decimals = 0,
                    suffix = "°",
                )
            }
        }
        if (isStencil) {
            TippedFieldRow(Ditto3dStrings.paintStencilScale(), Ditto3dStrings.paintStencilScaleTip()) {
                DpiMatchedSlider(
                    value = brush.stencilScale,
                    range = STENCIL_SCALE_MIN..STENCIL_SCALE_MAX,
                    onChange = { s -> doc.paint.updateBrush { it.copy(stencilScale = s) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        TippedFieldRow(
            Ditto3dStrings.paintLazyMouse(),
            Ditto3dStrings.paintLazyTip(),
        ) {
            DpiPercentSlider(
                value = brush.lazySmoothing,
                onChange = { v -> doc.paint.updateBrush { it.copy(lazySmoothing = v) } },
                modifier = Modifier.weight(1f),
                range = 0.0..0.90,
            )
        }
        TippedFieldRow(
            Ditto3dStrings.brushFrontFaces(),
            Ditto3dStrings.paintFrontTip(),
        ) {
            Checkbox(brush.frontFacesOnly, onChange = { on -> doc.paint.updateBrush { it.copy(frontFacesOnly = on) } })
        }
        InspectorSubsection(title = Ditto3dStrings.paintDynamics()) {
            PaintBrushDynamicsRows(doc)
        }
    }
}

/** Click selects one layer, Ctrl toggles, Shift extends from the active layer in visual order. */
private fun selectPaintLayer(doc: Ditto3dDocument, layerId: Int, shift: Boolean, ctrl: Boolean) {
    val anchor = doc.activePaintLayerId
    doc.selectedPaintLayerIds = when {
        ctrl -> if (layerId in doc.selectedPaintLayerIds) doc.selectedPaintLayerIds - layerId else doc.selectedPaintLayerIds + layerId
        shift && anchor != null -> {
            val order = doc.materialLayers.map { it.id }
            val a = order.indexOf(anchor)
            val b = order.indexOf(layerId)
            if (a < 0 || b < 0) setOf(layerId) else order.subList(minOf(a, b), maxOf(a, b) + 1).toSet()
        }
        else -> setOf(layerId)
    }
    if (!shift) doc.activePaintLayerId = layerId
}

@Composable
private fun PaintBrushMaterialSection(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush

    InspectorSection(
        title = Ditto3dStrings.paintMaterial(),
        icon = Icons.Layers,
        headerActions = {
            IconButton(
                icon = Ditto3dActionIcons.save,
                tooltip = "Save current material as preset",
                size = 20.dp,
                iconSize = 12.dp,
            ) { doc.saveMaterialDialogOpen = true }
            IconButton(
                icon = Icons.Layers,
                tooltip = Ditto3dStrings.paintEditMaterial(),
                size = 20.dp,
                iconSize = 12.dp,
            ) {
                brush.materialPresetName?.let { name -> doc.state = doc.state.copy(activeMaterialName = name) }
                doc.paint.openActiveMaterialInEditor()
            }
        },
    ) {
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
            onNewMaterial = { doc.paint.createAndEditNewMaterial() },
            onSaveCurrent = { doc.saveMaterialDialogOpen = true },
        )
        if (brush.materialPresetName != null) {
            TippedFieldRow(Ditto3dStrings.paintTiling(), Ditto3dStrings.paintBrushTilingTip()) {
                DpiMatchedSlider(brush.materialTiling, 0.25..16.0, { v ->
                    doc.paint.updateBrush { it.copy(materialTiling = v) }
                }, Modifier.weight(1f))
            }
            TippedFieldRow(
                Ditto3dStrings.paintAlignment(),
                Ditto3dStrings.paintAlignmentTip(),
            ) {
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
            tooltip = Ditto3dStrings.paintBrushBaseTip(),
        )
        TippedFieldRow(
            Ditto3dStrings.channelRoughness(),
            Ditto3dStrings.paintBrushRoughnessTip(),
        ) {
            DpiPercentSlider(brush.roughness, { v -> doc.paint.updateBrush { it.copy(roughness = v) } }, Modifier.weight(1f), 0.02..1.0)
        }
        TippedFieldRow(
            Ditto3dStrings.channelMetallic(),
            Ditto3dStrings.paintBrushMetallicTip(),
        ) {
            DpiPercentSlider(brush.metallic, { v -> doc.paint.updateBrush { it.copy(metallic = v) } }, Modifier.weight(1f))
        }
        TippedFieldRow(
            Ditto3dStrings.channelHeight(),
            Ditto3dStrings.paintBrushHeightTip(),
        ) {
            DpiMatchedSlider(brush.height, -1.0..1.0, { v -> doc.paint.updateBrush { it.copy(height = v) } }, Modifier.weight(1f))
        }
        HeightDisplacementControls(doc)
        if (brush.paintOpacity) {
            TippedFieldRow(
                Ditto3dStrings.paintOpacity(),
                Ditto3dStrings.paintBrushOpacityTip(),
            ) {
                DpiPercentSlider(brush.opacity, { v -> doc.paint.updateBrush { it.copy(opacity = v) } }, Modifier.weight(1f))
            }
        }
        if (brush.paintEmissive) {
            HsvColorFieldRow(
                label = Ditto3dStrings.channelEmissive(),
                r = brush.emissiveR,
                g = brush.emissiveG,
                b = brush.emissiveB,
                onChange = { r, g, b ->
                    doc.paint.updateBrush { it.copy(paintEmissive = true, emissiveR = r, emissiveG = g, emissiveB = b) }
                },
                tooltip = Ditto3dStrings.paintBrushEmissionTip(),
            )
            TippedFieldRow(Ditto3dStrings.paintGlow(), Ditto3dStrings.paintBrushGlowTip()) {
                DpiMatchedSlider(
                    brush.emissiveStrength,
                    0.0..4.0,
                    { v -> doc.paint.updateBrush { it.copy(paintEmissive = true, emissiveStrength = v) } },
                    Modifier.weight(1f),
                )
            }
        }
        val customChannels = doc.state.projectSettings.customChannels()
        for (ch in customChannels) {
            val activeCustom = doc.paint.customBrushEnabled[ch.name] == true || doc.customChannelSolo == ch.name
            if (activeCustom) {
                val currentVal = doc.paint.customBrushValues[ch.name] ?: ch.defaultValue
                TippedFieldRow(ch.name, Ditto3dStrings.paintFillCustomTip()) {
                    DpiPercentSlider(currentVal, { v ->
                        doc.paint.customBrushEnabled[ch.name] = true
                        doc.paint.customBrushValues[ch.name] = v
                    }, Modifier.weight(1f))
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label(Ditto3dStrings.paintChannels(), style = LocalType.current.small, color = LocalColors.current.textSecondary)
            ChannelToggleRow(doc, brush) { next -> doc.paint.updateBrush { next } }
        }
    }
}

private const val BIT_BASE = 1 shl 0
private const val BIT_METALLIC = 1 shl 1
private const val BIT_ROUGHNESS = 1 shl 2
private const val BIT_HEIGHT = 1 shl 3
private const val BIT_EMISSIVE = 1 shl 6
private const val BIT_OPACITY = 1 shl 7
private const val CH_CODE_BASE = 0
private const val CH_CODE_METALLIC = 1
private const val CH_CODE_ROUGHNESS = 2
private const val CH_CODE_HEIGHT = 3
private const val CH_CODE_EMISSIVE = 6

private enum class StandardPbrChannel(val id: String, val bit: Int, val blendCode: Int?, val solo: PbrChannelSolo) {
    BaseColor(CHANNEL_ID_BASE_COLOR, BIT_BASE, CH_CODE_BASE, PbrChannelSolo.BaseColor),
    Roughness(CHANNEL_ID_ROUGHNESS, BIT_ROUGHNESS, CH_CODE_ROUGHNESS, PbrChannelSolo.Roughness),
    Metallic(CHANNEL_ID_METALLIC, BIT_METALLIC, CH_CODE_METALLIC, PbrChannelSolo.Metallic),
    Height(CHANNEL_ID_HEIGHT, BIT_HEIGHT, CH_CODE_HEIGHT, PbrChannelSolo.Height),
    Emissive(CHANNEL_ID_EMISSIVE, BIT_EMISSIVE, CH_CODE_EMISSIVE, PbrChannelSolo.Emissive),
    Opacity(CHANNEL_ID_OPACITY, BIT_OPACITY, null, PbrChannelSolo.Opacity),
}

private fun StandardPbrChannel.label(): String = when (this) {
    StandardPbrChannel.BaseColor -> Ditto3dStrings.channelBaseColor()
    StandardPbrChannel.Roughness -> Ditto3dStrings.channelRoughness()
    StandardPbrChannel.Metallic -> Ditto3dStrings.channelMetallic()
    StandardPbrChannel.Height -> Ditto3dStrings.channelHeight()
    StandardPbrChannel.Emissive -> Ditto3dStrings.channelEmissive()
    StandardPbrChannel.Opacity -> Ditto3dStrings.paintOpacity()
}

private fun StandardPbrChannel.chipColor(colors: EditorColors): Color = when (this) {
    StandardPbrChannel.BaseColor -> colors.accent
    StandardPbrChannel.Roughness -> colors.axisY
    StandardPbrChannel.Metallic -> colors.axisZ
    StandardPbrChannel.Height -> colors.warning
    StandardPbrChannel.Emissive -> colors.axisX
    StandardPbrChannel.Opacity -> colors.textSecondary
}

private fun PaintBrushState.isChannelEnabled(channel: StandardPbrChannel): Boolean = when (channel) {
    StandardPbrChannel.BaseColor -> paintBaseColor
    StandardPbrChannel.Roughness -> paintRoughness
    StandardPbrChannel.Metallic -> paintMetallic
    StandardPbrChannel.Height -> paintHeight
    StandardPbrChannel.Emissive -> paintEmissive
    StandardPbrChannel.Opacity -> paintOpacity
}

private fun PaintBrushState.toggledChannel(channel: StandardPbrChannel): PaintBrushState = when (channel) {
    StandardPbrChannel.BaseColor -> copy(paintBaseColor = !paintBaseColor)
    StandardPbrChannel.Roughness -> copy(paintRoughness = !paintRoughness)
    StandardPbrChannel.Metallic -> copy(paintMetallic = !paintMetallic)
    StandardPbrChannel.Height -> copy(paintHeight = !paintHeight)
    StandardPbrChannel.Emissive -> withToggledEmissive()
    StandardPbrChannel.Opacity -> copy(paintOpacity = !paintOpacity)
}

private fun PaintBrushState.withToggledEmissive(): PaintBrushState {
    val enable = !paintEmissive
    val needsDefault = enable &&
        emissiveStrength <= EMISSIVE_TOGGLE_EPS &&
        (emissiveR + emissiveG + emissiveB) <= EMISSIVE_TOGGLE_EPS
    return if (needsDefault) {
        copy(
            paintEmissive = true,
            emissiveR = 1f,
            emissiveG = DEFAULT_EMISSIVE_G,
            emissiveB = DEFAULT_EMISSIVE_B,
            emissiveStrength = 1f,
        )
    } else {
        copy(paintEmissive = enable)
    }
}

private fun standardChannelMenuItems(doc: Ditto3dDocument, ch: StandardPbrChannel, layerIdForBlend: Int?): List<MenuItem> = buildList {
    add(MenuItem(Ditto3dStrings.paintChannelSettings()) { doc.openChannelSettings(ch.id) })
    if (layerIdForBlend != null && ch.blendCode != null) {
        addAll(paintChannelBlendMenuItems(doc, layerIdForBlend, ch.blendCode))
    }
    val isSoloed = doc.customChannelSolo == null && doc.channelSolo == ch.solo
    add(
        MenuItem(Ditto3dStrings.paintSolo(), checked = isSoloed) {
            doc.view.setChannelSolo(if (isSoloed) PbrChannelSolo.Lit else ch.solo)
        },
    )
}

private fun customChannelMenuItems(doc: Ditto3dDocument, ch: ChannelSettings, allowDelete: Boolean): List<MenuItem> = buildList {
    val isSoloed = doc.customChannelSolo == ch.name
    add(MenuItem(Ditto3dStrings.paintChannelSettings()) { doc.openChannelSettings(ch.id) })
    add(
        MenuItem(Ditto3dStrings.paintSolo(), checked = isSoloed) {
            doc.view.setCustomChannelSolo(if (isSoloed) null else ch.name)
        },
    )
    if (allowDelete) {
        add(MenuItem.SEPARATOR)
        add(MenuItem(Ditto3dStrings.paintDeleteChannel()) { doc.pendingDeleteChannel = ch.name })
    }
}

private fun pbrChannelChipItems(
    doc: Ditto3dDocument,
    colors: EditorColors,
    isEnabled: (StandardPbrChannel) -> Boolean,
    onToggleStandard: (StandardPbrChannel) -> Unit,
    onToggleCustom: (ChannelSettings) -> Unit,
    layerIdForBlend: Int? = null,
    isCustomEnabled: (ChannelSettings) -> Boolean = { true },
    allowRemoveCustom: Boolean = false,
): List<ChannelChipItem> {
    val standardItems = StandardPbrChannel.entries.map { ch ->
        ChannelChipItem(
            label = ch.label(),
            enabled = isEnabled(ch),
            dotColor = ch.chipColor(colors),
            onToggle = { onToggleStandard(ch) },
            contextMenuItems = { standardChannelMenuItems(doc, ch, layerIdForBlend) },
        )
    }
    val customItems = doc.state.projectSettings.customChannels().map { ch ->
        ChannelChipItem(
            label = ch.name,
            enabled = isCustomEnabled(ch),
            dotColor = colors.accent,
            onToggle = { onToggleCustom(ch) },
            onRemove = if (allowRemoveCustom) {
                { doc.pendingDeleteChannel = ch.name }
            } else {
                null
            },
            contextMenuItems = { customChannelMenuItems(doc, ch, allowDelete = allowRemoveCustom) },
        )
    }
    return standardItems + customItems
}

@Composable
private fun LayerChannelToggleRow(doc: Ditto3dDocument, layer: MaterialLayerItem) {
    val colors = LocalColors.current
    val items = pbrChannelChipItems(
        doc = doc,
        colors = colors,
        isEnabled = { (layer.channelMask and it.bit) != 0 },
        onToggleStandard = { doc.paint.toggleLayerChannel(layer.id, it.bit) },
        onToggleCustom = { doc.openChannelSettings(it.id) },
        layerIdForBlend = layer.id,
        allowRemoveCustom = true,
    )
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label(Ditto3dStrings.paintLayerChannels(), style = LocalType.current.small, color = colors.textSecondary)
        ChannelToggleChips(
            items = items,
            trailingContent = {
                val addHover = rememberHover()
                val shape = RoundedCornerShape(5.dp)
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(shape)
                        .background(if (addHover.hovered) colors.hover else colors.field)
                        .border(1.dp, if (addHover.hovered) colors.accent else colors.border, shape)
                        .hoverable(addHover.source)
                        .clickable(addHover.source, indication = null) { doc.addChannelDialogOpen = true }
                        .pointerHoverIcon(PointerIcon.Hand),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Plus, size = 11.dp, tint = colors.accent)
                }
            },
        )
    }
}

@Composable
private fun ChannelToggleRow(doc: Ditto3dDocument, brush: PaintBrushState, onUpdate: (PaintBrushState) -> Unit) {
    val colors = LocalColors.current
    ChannelToggleChips(
        items = pbrChannelChipItems(
            doc = doc,
            colors = colors,
            isEnabled = { brush.isChannelEnabled(it) },
            onToggleStandard = { onUpdate(brush.toggledChannel(it)) },
            isCustomEnabled = { doc.paint.customBrushEnabled[it.name] == true },
            onToggleCustom = { ch ->
                val enabled = doc.paint.customBrushEnabled[ch.name] == true
                doc.paint.customBrushEnabled[ch.name] = !enabled
                if (!enabled && ch.name !in doc.paint.customBrushValues) {
                    doc.paint.customBrushValues[ch.name] = 1f
                }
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
