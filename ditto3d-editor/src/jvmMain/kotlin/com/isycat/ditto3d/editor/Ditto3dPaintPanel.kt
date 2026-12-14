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
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintAlphaPreset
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
import com.isycat.ditto3d.viewport.onSecondaryClick
import com.isycat.ditto3d.viewport.trackFocusedInput
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.TextInput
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
    InspectorSection(title = "Dynamics", icon = Icons.Smooth, defaultCollapsed = true) {
        PaintBrushDynamicsRows(doc)
    }
    PaintBrushMaterialSection(doc)
}

@Composable
internal fun PaintLayersPanelSections(doc: Ditto3dDocument) {
    PaintLayersSection(doc)
    val selectedLayer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }
    if (selectedLayer != null && selectedLayer.kind == "Fill") {
        FillLayerPropertiesSection(doc, selectedLayer.id)
    }
    FaceGroupsSection(doc, ModelToolMode.Paint)
    TextureSetAndSeamlessSection(doc)
}

private val TEXTURE_RES_OPTIONS = listOf(512, 1024, 2048)

@Composable
private fun TextureSetAndSeamlessSection(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    val activeId = doc.state.activeObjectId
    val texSet = activeId?.let { doc.texturesByMesh[it]?.firstOrNull() }
    val sectionTitle = if ((texSet?.udimCols ?: 1) * (texSet?.udimRows ?: 1) > 1) {
        "Texture Set · ${texSet?.udimCols}x${texSet?.udimRows} UDIM"
    } else {
        "Texture Set"
    }
    InspectorSection(title = sectionTitle, icon = Icons.Grid, defaultCollapsed = true) {
        TippedFieldRow(
            "Resolution",
            "Pixel dimensions of each UDIM texture tile. Changing resolution re-projects all recorded paint strokes non-destructively.",
        ) {
            DittoDropdown(
                selected = brush.textureResolution,
                options = TEXTURE_RES_OPTIONS,
                label = { "${it}px" },
                onSelect = { res -> doc.paint.reprojectActiveResolution(res) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(
            "Seam Blend",
            "Number of pixels padded and blended across UV island borders so texture seams stay invisible at all mip levels.",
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
            "Strokes",
            "Resolution-independent 3D strokes stored for this mesh. Re-Project replays them cleanly onto new UVs or resolutions.",
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("${doc.paintStrokeCount} projected", style = LocalType.current.small, color = LocalColors.current.textMuted)
                Button("Re-Project") { doc.paint.reprojectActiveResolution(brush.textureResolution) }
            }
        }
        TippedFieldRow(
            "Displace",
            "World-space displacement scale applied along welded seam normals when baking the Height channel into geometry.",
        ) {
            DpiMatchedSlider(
                value = brush.displacementStrength,
                range = -0.5..0.5,
                onChange = { v -> doc.paint.updateBrush { it.copy(displacementStrength = v) } },
                modifier = Modifier.weight(1f),
            )
        }
        Button("Apply Height Displacement") { doc.paint.applyCrackFreeDisplacement() }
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
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PaintLayersToolbar(doc = doc, selectedLayer = selectedLayer)
        PaintLayerList(doc = doc, layers = doc.materialLayers)
        if (selectedLayer != null) {
            TippedFieldRow(Ditto3dStrings.paintBlendMode(), "How this layer combines with the composite of all layers underneath it.") {
                DittoDropdown(
                    selected = PaintBlendMode.fromCode(selectedLayer.blendMode),
                    options = PaintBlendMode.entries,
                    label = { it.label },
                    onSelect = { mode -> doc.paint.updateLayerProps(selectedLayer.id, selectedLayer.opacity, mode.code) },
                    modifier = Modifier.weight(1f),
                )
            }
            TippedFieldRow(Ditto3dStrings.paintOpacity(), "Overall transparency of the selected layer across all its enabled channels.") {
                DpiPercentSlider(
                    value = selectedLayer.opacity,
                    onChange = { op -> doc.paint.updateLayerProps(selectedLayer.id, op, selectedLayer.blendMode) },
                    modifier = Modifier.weight(1f),
                )
            }
            LayerChannelToggleRow(doc, selectedLayer)
        }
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
        TippedFieldRow(
            Ditto3dStrings.paintProjection(),
            "How this fill layer maps onto the mesh: standard UV coordinates or seamless 3D Triplanar projection.",
        ) {
            DittoDropdown(
                selected = cfg.projection,
                options = FillProjectionKind.entries,
                label = { it.name },
                onSelect = { proj -> doc.paint.updateFillLayer(layerId) { it.copy(projection = proj) } },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.paintTiling(), "Number of times the procedural material repeats across the UV or Triplanar space.") {
            DpiMatchedSlider(cfg.tiling, 0.25..16.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(tiling = v) }
            }, Modifier.weight(1f))
        }
        TippedFieldRow("UV Offset U", "Horizontal texture shift in normalized UV units.") {
            DpiMatchedSlider(cfg.offsetU, -1.0..1.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(offsetU = v) }
            }, Modifier.weight(1f))
        }
        TippedFieldRow("UV Offset V", "Vertical texture shift in normalized UV units.") {
            DpiMatchedSlider(cfg.offsetV, -1.0..1.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(offsetV = v) }
            }, Modifier.weight(1f))
        }
        TippedFieldRow("UV Rotation", "Rotates the fill layer pattern around the UV center in degrees.") {
            DpiMatchedSlider(cfg.rotationDeg, -180.0..180.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(rotationDeg = v) }
            }, Modifier.weight(1f), decimals = 0, suffix = "°")
        }
        if (cfg.projection == FillProjectionKind.Triplanar) {
            TippedFieldRow(
                "Triplanar Blend",
                "Sharpness of transitions between the X, Y, and Z triplanar projections. Higher values blend more tightly.",
            ) {
                DpiMatchedSlider(cfg.triplanarHardness, 0.5..16.0, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(triplanarHardness = v) }
                }, Modifier.weight(1f), decimals = 1)
            }
        }
        TippedFieldRow("Edge Blend", "Soft cross-fade band around tile borders to hide repeating seams on non-tileable materials.") {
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
                tooltip = "OpenPBR base albedo color (diffuse color for dielectrics, reflectance tint for metals).",
            )
            TippedFieldRow(
                Ditto3dStrings.channelRoughness(),
                "Microsurface roughness (0% = mirror polish, 100% = completely matte OpenPBR diffuse).",
            ) {
                DpiPercentSlider(cfg.roughness, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(roughness = v) }
                }, Modifier.weight(1f), 0.02..1.0)
            }
            TippedFieldRow(
                Ditto3dStrings.channelMetallic(),
                "Conductor metalness (0% = dielectric like plastic/stone, 100% = raw metal with F82-tint Fresnel).",
            ) {
                DpiPercentSlider(cfg.metallic, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(metallic = v) }
                }, Modifier.weight(1f))
            }
            TippedFieldRow(
                Ditto3dStrings.channelHeight(),
                "Relative surface elevation (-1 recessed, 0 neutral, +1 raised); derives normal detail automatically.",
            ) {
                DpiMatchedSlider(cfg.height, -1.0..1.0, { v ->
                    doc.paint.updateFillLayer(layerId) { it.copy(height = v) }
                }, Modifier.weight(1f))
            }
            TippedFieldRow(
                Ditto3dStrings.paintOpacity(),
                "Surface translucency written by this fill layer when its Opacity channel is active (0 = glass clear, 1 = solid).",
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
            tooltip = "Self-illuminating light emission color added independently of scene lighting.",
        )
        TippedFieldRow("Glow", "Intensity multiplier for emissive light output (0 disables emission, >1 creates HDR glow).") {
            DpiMatchedSlider(cfg.emissiveStrength, 0.0..4.0, { v ->
                doc.paint.updateFillLayer(layerId) { it.copy(emissiveStrength = v) }
            }, Modifier.weight(1f))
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
    val selected = doc.activePaintLayerId == layer.id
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
                            doc.activePaintLayerId = layer.id
                        }
                    },
                )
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
            if (layer.hasMask) {
                PaintLayerMaskThumbnail(doc, layer, selected)
            }
            Label(layer.name, color = if (layer.visible) colors.text else colors.textMuted, modifier = Modifier.weight(1f))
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
    var exportMenuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Icons.Plus, Ditto3dStrings.paintAddFill(), size = 24.dp) { doc.paint.addFillLayer() }
        IconButton(Icons.Paint, Ditto3dStrings.paintAddPaint(), size = 24.dp) { doc.paint.addPaintLayer() }
        Box {
            IconButton(Icons.Layers, "Smart Materials", size = 24.dp, selected = smartMatMenuOpen) {
                smartMatMenuOpen = true
            }
            if (smartMatMenuOpen) {
                ActionBarPopupMenu(
                    onDismiss = { smartMatMenuOpen = false },
                    items = SmartMaterialPreset.entries.map { preset ->
                        MenuItem(preset.label) { Ditto3dSubstanceParity.applySmartMaterial(doc, preset) }
                    },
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
        IconButton(Icons.Tools, Ditto3dStrings.materialBakeMaps(), size = 24.dp) { doc.studio.bakeMaterialMaps() }
        Box {
            IconButton(Icons.Link, Ditto3dStrings.paintExportMaps(), size = 24.dp, selected = exportMenuOpen) {
                exportMenuOpen = true
            }
            if (exportMenuOpen) {
                ActionBarPopupMenu(
                    onDismiss = { exportMenuOpen = false },
                    items = PbrExportPreset.entries.map { preset ->
                        MenuItem(preset.label) { Ditto3dSubstanceParity.exportWithPreset(doc, preset) }
                    },
                )
            }
        }
    }
}

private fun paintMaskMenuItems(doc: Ditto3dDocument, layerId: Int): List<MenuItem> = listOf(
    MenuItem(Ditto3dStrings.paintMaskWhite()) { doc.paint.addMaskFill(layerId, white = true) },
    MenuItem(Ditto3dStrings.paintMaskBlack()) { doc.paint.addMaskFill(layerId, white = false) },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.paintAddCurvatureMask()) { doc.paint.addSmartMask(layerId, "curvature") },
    MenuItem(Ditto3dStrings.paintAddAoMask()) { doc.paint.addSmartMask(layerId, "ao") },
    MenuItem("Top-Down Mask (World Normal)") { Ditto3dSubstanceParity.addWorldNormalMask(doc, layerId) },
    MenuItem("Ground-Up Mask (Position)") { Ditto3dSubstanceParity.addPositionMask(doc, layerId) },
    MenuItem(Ditto3dStrings.paintMaskNoise()) { Ditto3dRound3Actions.addNoiseMask(doc, layerId) },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.paintMaskInvert()) { doc.paint.invertLayerMask(layerId) },
    MenuItem(Ditto3dStrings.paintMaskClear()) { doc.paint.clearLayerMask(layerId) },
)

private fun paintFilterMenuItems(doc: Ditto3dDocument, layerId: Int): List<MenuItem> = listOf(
    MenuItem(Ditto3dStrings.paintFilterLevels()) { Ditto3dRound3Actions.applyLayerFilter(doc, layerId, FILTER_LEVELS) },
    MenuItem(Ditto3dStrings.paintFilterHsl()) { Ditto3dRound3Actions.applyLayerFilter(doc, layerId, FILTER_HSL) },
    MenuItem(Ditto3dStrings.paintFilterBlur()) { Ditto3dRound3Actions.applyLayerFilter(doc, layerId, FILTER_BLUR) },
    MenuItem(Ditto3dStrings.paintFilterSharpen()) { Ditto3dRound3Actions.applyLayerFilter(doc, layerId, FILTER_SHARPEN) },
    MenuItem(Ditto3dStrings.paintFilterInvert()) { Ditto3dRound3Actions.applyLayerFilter(doc, layerId, FILTER_INVERT) },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.paintFilterClear()) { Ditto3dRound3Actions.applyLayerFilter(doc, layerId, FILTER_CLEAR) },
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
    add(
        MenuItem(if (layer.visible) Ditto3dStrings.actionHide() else Ditto3dStrings.actionShow()) {
            doc.paint.toggleLayerVisible(layer.id)
        },
    )
    add(MenuItem(Ditto3dStrings.paintLayerDuplicate()) { doc.paint.duplicateActiveLayer(layer.id) })
    add(MenuItem("Add Anchor Point") { Ditto3dSubstanceParity.tagAnchorPoint(doc, layer.id, layer.name) })
    add(MenuItem(label = Ditto3dStrings.paintToolMask(), children = paintMaskMenuItems(doc, layer.id)))
    add(MenuItem(label = Ditto3dStrings.paintLayerFilters(), children = paintFilterMenuItems(doc, layer.id)))
    if (canMoveUp || canMoveDown) add(MenuItem.SEPARATOR)
    if (canMoveUp) add(MenuItem("Move Up") { doc.paint.moveLayer(stackIndex, stackIndex + 1) })
    if (canMoveDown) add(MenuItem("Move Down") { doc.paint.moveLayer(stackIndex, stackIndex - 1) })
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

    InspectorSection(title = "Brush", icon = Icons.Paint) {
        BrushPresetShelfFieldRow(doc)
        if (brush.tool == PaintToolKind.PolygonFill) {
            TippedFieldRow(
                "Fill Scope",
                "Choose whether Polygon Fill paints a single triangle, a UV island, a face group, or the whole mesh.",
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
            TippedFieldRow(Ditto3dStrings.paintToolMask(), "White reveals the active layer; Black hides it (press X to swap).") {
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
        TippedFieldRow(Ditto3dStrings.brushRadius(), "World-space radius of the paint brush ([ / ] or Ctrl+Alt drag).") {
            DpiMatchedSlider(
                brush.radius,
                0.002..2.5,
                { v -> doc.paint.updateBrush { it.copy(radius = v) } },
                Modifier.weight(1f),
                decimals = 3,
            )
        }
        TippedFieldRow(Ditto3dStrings.brushStrength(), "Maximum opacity applied by a single stroke before overlapping dabs saturate.") {
            DpiPercentSlider(brush.strength, { v -> doc.paint.updateBrush { it.copy(strength = v) } }, Modifier.weight(1f), 0.05..1.0)
        }
        TippedFieldRow(Ditto3dStrings.brushFlow(), "Amount of paint deposited per stamp; lower flow builds up smoothly like an airbrush.") {
            DpiPercentSlider(brush.flow, { v -> doc.paint.updateBrush { it.copy(flow = v) } }, Modifier.weight(1f), 0.05..1.0)
        }
        TippedFieldRow(Ditto3dStrings.brushFalloff(), "Falloff curve and hardness (0% soft taper to 100% hard edge).") {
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
            "Gap between brush stamps as a percentage of radius. Lower values make continuous strokes smoother.",
        ) {
            DpiPercentSlider(brush.spacing, { v -> doc.paint.updateBrush { it.copy(spacing = v) } }, Modifier.weight(1f), 0.03..0.60)
        }
        TippedFieldRow("Alpha", "Brush tip shape mask: pick a preset or load any PNG, WebP, or TGA alpha image.") {
            val customAlpha = brush.customAlphaName
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (customAlpha != null) {
                    Label(
                        text = customAlpha,
                        style = LocalType.current.small,
                        color = LocalColors.current.text,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(Icons.Close, "Clear custom alpha", size = 20.dp, iconSize = 10.dp) {
                        Ditto3dImageCodec.clearCustomPaintAlpha(doc)
                    }
                } else {
                    DittoDropdown(
                        selected = brush.alphaPreset,
                        options = PaintAlphaPreset.entries,
                        label = { it.label },
                        onSelect = { preset -> Ditto3dSubstanceParity.applyPaintAlpha(doc, preset) },
                        modifier = Modifier.weight(1f),
                    )
                }
                IconButton(Icons.Directory, "Load custom PNG / WebP / TGA alpha image", size = Metrics.fieldHeight, iconSize = 12.dp) {
                    Ditto3dImageCodec.pickAndLoadPaintAlpha(doc)
                }
            }
        }
        if (brush.alphaPreset != PaintAlphaPreset.None || brush.customAlphaName != null) {
            TippedFieldRow("Angle", "Rotation angle of the brush alpha stamp in degrees.") {
                DpiMatchedSlider(
                    value = brush.angleDeg,
                    range = 0.0..360.0,
                    onChange = { deg ->
                        if (brush.customAlphaName != null) {
                            Ditto3dImageCodec.reapplyCustomPaintAlphaAngle(doc, deg)
                        } else {
                            Ditto3dSubstanceParity.applyPaintAlpha(doc, brush.alphaPreset, deg)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    decimals = 0,
                    suffix = "°",
                )
            }
        }
        TippedFieldRow(
            "Lazy Mouse",
            "Trails the brush smoothly behind your pointer to remove hand wobble on crisp lines and curves (0% = off).",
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
            "Only paint faces facing the camera so strokes do not bleed through onto back sides.",
        ) {
            Checkbox(brush.frontFacesOnly, onChange = { on -> doc.paint.updateBrush { it.copy(frontFacesOnly = on) } })
        }
    }
}

@Composable
private fun PaintBrushMaterialSection(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush

    InspectorSection(title = "Material", icon = Icons.Layers) {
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
            TippedFieldRow(Ditto3dStrings.paintTiling(), "Repeat frequency of the procedural material painted by the brush.") {
                DpiMatchedSlider(brush.materialTiling, 0.25..16.0, { v ->
                    doc.paint.updateBrush { it.copy(materialTiling = v) }
                }, Modifier.weight(1f))
            }
            TippedFieldRow(
                Ditto3dStrings.paintAlignment(),
                "Coordinate frame used to align the painted material pattern (Brush, Model, World, or UV).",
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
            tooltip = "OpenPBR base albedo color painted onto the active layer.",
        )
        TippedFieldRow(
            Ditto3dStrings.channelRoughness(),
            "Microsurface roughness painted by the brush (0% = mirror glossy, 100% = fully matte OpenPBR diffuse).",
        ) {
            DpiPercentSlider(brush.roughness, { v -> doc.paint.updateBrush { it.copy(roughness = v) } }, Modifier.weight(1f), 0.02..1.0)
        }
        TippedFieldRow(
            Ditto3dStrings.channelMetallic(),
            "Metallic factor painted by the brush (0% = dielectric, 100% = raw conductor metal).",
        ) {
            DpiPercentSlider(brush.metallic, { v -> doc.paint.updateBrush { it.copy(metallic = v) } }, Modifier.weight(1f))
        }
        TippedFieldRow(
            Ditto3dStrings.channelHeight(),
            "Relative surface height painted by the brush (-1 engraved, 0 flat neutral, +1 embossed).",
        ) {
            DpiMatchedSlider(brush.height, -1.0..1.0, { v -> doc.paint.updateBrush { it.copy(height = v) } }, Modifier.weight(1f))
        }
        if (brush.paintOpacity) {
            TippedFieldRow(
                Ditto3dStrings.paintOpacity(),
                "Target surface opacity painted onto the mesh (0% = fully transparent, 100% = fully opaque).",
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
                tooltip = "Self-illuminating emission color painted onto the surface.",
            )
            TippedFieldRow("Glow", "Emission intensity multiplier painted into the emissive channel.") {
                DpiMatchedSlider(
                    brush.emissiveStrength,
                    0.0..4.0,
                    { v -> doc.paint.updateBrush { it.copy(paintEmissive = true, emissiveStrength = v) } },
                    Modifier.weight(1f),
                )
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

@Composable
private fun LayerChannelToggleRow(doc: Ditto3dDocument, layer: MaterialLayerItem) {
    val colors = LocalColors.current
    val mask = layer.channelMask
    fun toggle(bit: Int) {
        doc.paint.toggleLayerChannel(layer.id, bit)
    }
    fun builtInMenu(channelId: String, solo: PbrChannelSolo?): () -> List<MenuItem> = {
        buildList {
            add(MenuItem("Channel Settings...") { doc.openChannelSettings(channelId) })
            if (solo != null) {
                add(MenuItem("Solo in Viewport", checked = doc.channelSolo == solo) { doc.view.setChannelSolo(solo) })
            }
        }
    }
    val customItems = doc.state.projectSettings.customChannels().map { ch ->
        ChannelChipItem(
            label = ch.name,
            enabled = true,
            dotColor = colors.accent,
            onToggle = { doc.openChannelSettings(ch.id) },
            onRemove = { doc.pendingDeleteChannel = ch.name },
            contextMenuItems = {
                listOf(
                    MenuItem("Channel Settings...") { doc.openChannelSettings(ch.id) },
                    MenuItem.SEPARATOR,
                    MenuItem("Delete Channel...") { doc.pendingDeleteChannel = ch.name },
                )
            },
        )
    }
    val items = listOf(
        ChannelChipItem(
            Ditto3dStrings.channelBaseColor(),
            (mask and BIT_BASE) != 0,
            colors.accent,
            onToggle = { toggle(BIT_BASE) },
            contextMenuItems = builtInMenu(CHANNEL_ID_BASE_COLOR, PbrChannelSolo.BaseColor),
        ),
        ChannelChipItem(
            Ditto3dStrings.channelRoughness(),
            (mask and BIT_ROUGHNESS) != 0,
            colors.axisY,
            onToggle = { toggle(BIT_ROUGHNESS) },
            contextMenuItems = builtInMenu(CHANNEL_ID_ROUGHNESS, PbrChannelSolo.Roughness),
        ),
        ChannelChipItem(
            Ditto3dStrings.channelMetallic(),
            (mask and BIT_METALLIC) != 0,
            colors.axisZ,
            onToggle = { toggle(BIT_METALLIC) },
            contextMenuItems = builtInMenu(CHANNEL_ID_METALLIC, PbrChannelSolo.Metallic),
        ),
        ChannelChipItem(
            Ditto3dStrings.channelHeight(),
            (mask and BIT_HEIGHT) != 0,
            colors.warning,
            onToggle = { toggle(BIT_HEIGHT) },
            contextMenuItems = builtInMenu(CHANNEL_ID_HEIGHT, PbrChannelSolo.Normal),
        ),
        ChannelChipItem(
            Ditto3dStrings.channelEmissive(),
            (mask and BIT_EMISSIVE) != 0,
            colors.axisX,
            onToggle = { toggle(BIT_EMISSIVE) },
            contextMenuItems = builtInMenu(CHANNEL_ID_EMISSIVE, PbrChannelSolo.Emissive),
        ),
        ChannelChipItem(
            Ditto3dStrings.paintOpacity(),
            (mask and BIT_OPACITY) != 0,
            colors.textSecondary,
            onToggle = { toggle(BIT_OPACITY) },
            contextMenuItems = builtInMenu(CHANNEL_ID_OPACITY, null),
        ),
    ) + customItems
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
    fun settingsMenu(channelId: String): () -> List<MenuItem> = {
        listOf(MenuItem("Channel Settings...") { doc.openChannelSettings(channelId) })
    }
    ChannelToggleChips(
        items = listOf(
            ChannelChipItem(
                Ditto3dStrings.channelBaseColor(),
                brush.paintBaseColor,
                colors.accent,
                onToggle = { onUpdate(brush.copy(paintBaseColor = !brush.paintBaseColor)) },
                contextMenuItems = settingsMenu(CHANNEL_ID_BASE_COLOR),
            ),
            ChannelChipItem(
                Ditto3dStrings.channelRoughness(),
                brush.paintRoughness,
                colors.axisY,
                onToggle = { onUpdate(brush.copy(paintRoughness = !brush.paintRoughness)) },
                contextMenuItems = settingsMenu(CHANNEL_ID_ROUGHNESS),
            ),
            ChannelChipItem(
                Ditto3dStrings.channelMetallic(),
                brush.paintMetallic,
                colors.axisZ,
                onToggle = { onUpdate(brush.copy(paintMetallic = !brush.paintMetallic)) },
                contextMenuItems = settingsMenu(CHANNEL_ID_METALLIC),
            ),
            ChannelChipItem(
                Ditto3dStrings.channelHeight(),
                brush.paintHeight,
                colors.warning,
                onToggle = { onUpdate(brush.copy(paintHeight = !brush.paintHeight)) },
                contextMenuItems = settingsMenu(CHANNEL_ID_HEIGHT),
            ),
            ChannelChipItem(
                Ditto3dStrings.channelEmissive(),
                brush.paintEmissive,
                colors.axisX,
                onToggle = { onUpdate(brush.copy(paintEmissive = !brush.paintEmissive)) },
                contextMenuItems = settingsMenu(CHANNEL_ID_EMISSIVE),
            ),
            ChannelChipItem(
                Ditto3dStrings.paintOpacity(),
                brush.paintOpacity,
                colors.textSecondary,
                onToggle = { onUpdate(brush.copy(paintOpacity = !brush.paintOpacity)) },
                contextMenuItems = settingsMenu(CHANNEL_ID_OPACITY),
            ),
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
