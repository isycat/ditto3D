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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.onSecondaryClick
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.AddMenu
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
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.NumberField
import toolkit.ui.PopupMenu
import toolkit.ui.ScrollColumn
import toolkit.ui.SearchField
import toolkit.ui.Section
import toolkit.ui.Separator
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

/**
 * Scene Hierarchy sidebar used inside `Model` macro mode.
 * Supports filtering, adding primitives, visibility/lock marks, and row action menus.
 */
@Composable
internal fun SceneHierarchyContent(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    var query by remember { mutableStateOf("") }

    Column(modifier = modifier.background(colors.panel)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SearchField(
                query = query,
                onQuery = { query = it },
                placeholder = Ditto3dStrings.hierarchySearch(),
                modifier = Modifier.weight(1f),
            )
            AddMenu(
                tooltip = Ditto3dStrings.actionAddMenu(),
                items = {
                    listOf(
                        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddCube()), icon = Icons.BoxCollider) {
                            doc.actions.addPrimitive("cube")
                        },
                        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddSphere()), icon = Icons.Sphere) {
                            doc.actions.addPrimitive("sphere")
                        },
                        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddCylinder()), icon = Icons.Model) {
                            doc.actions.addPrimitive("cylinder")
                        },
                        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddTorus()), icon = Icons.Orbit) {
                            doc.actions.addPrimitive("torus")
                        },
                        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddSculptGrid()), icon = Icons.Grid) {
                            doc.actions.addPrimitive("grid")
                        },
                    )
                },
            )
        }
        Separator()
        val visibleIds = doc.state.order.filter { id ->
            val obj = doc.state.objectById(id) ?: return@filter false
            query.isBlank() || obj.name.contains(query, ignoreCase = true)
        }
        if (visibleIds.isEmpty()) {
            EmptyMessage(Ditto3dStrings.hierarchyEmpty(), Modifier.fillMaxSize().padding(16.dp))
        } else {
            ScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(vertical = 4.dp)) {
                for (id in visibleIds) {
                    val obj = doc.state.objectById(id) ?: continue
                    HierarchyObjectRow(
                        doc = doc,
                        id = id,
                        name = obj.name,
                        selected = id in doc.state.selectedIds,
                        visible = obj.visible,
                        locked = obj.locked,
                    )
                }
            }
        }
    }
}

@Composable
private fun HierarchyObjectRow(doc: Ditto3dDocument, id: Long, name: String, selected: Boolean, visible: Boolean, locked: Boolean) {
    val colors = LocalColors.current
    val hover = rememberHover()
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Metrics.rowHeight + 2.dp)
                .background(bg)
                .hoverable(hover.source)
                .onSecondaryClick {
                    doc.actions.selectObject(id)
                    menuOpen = true
                }
                .clickable(hover.source, indication = null) { doc.actions.selectObject(id) }
                .padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Model, size = 14.dp, tint = if (selected) colors.accent else colors.textSecondary)
            Spacer(Modifier.width(7.dp))
            if (renaming) {
                TextInput(
                    value = name,
                    onCommit = { next ->
                        doc.actions.renameObject(id, next)
                        renaming = false
                    },
                    selectOnFocus = true,
                    onEscape = { renaming = false },
                    modifier = Modifier.weight(1f),
                )
            } else {
                Label(
                    text = name,
                    color = if (visible) colors.text else colors.textMuted,
                    modifier = Modifier.weight(1f),
                )
            }
            IconButton(
                icon = if (visible) Icons.Eye else Icons.EyeOff,
                tooltip = null,
                tint = if (visible) colors.textSecondary else colors.textDisabled,
                size = 22.dp,
                iconSize = 13.dp,
                onClick = { doc.actions.toggleVisibility(id) },
            )
            IconButton(
                icon = Icons.Lock,
                tooltip = null,
                tint = if (locked) colors.accent else colors.textDisabled,
                size = 22.dp,
                iconSize = 12.dp,
                onClick = { doc.actions.toggleLock(id) },
            )
        }
        if (menuOpen) {
            PopupMenu(
                onDismiss = { menuOpen = false },
                items = listOf(
                    MenuItem(Ditto3dStrings.actionRename(), shortcut = "F2") { renaming = true },
                    MenuItem(
                        Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionFrameSelection()),
                        shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection),
                    ) { doc.view.frameSelection() },
                    MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDuplicate()), shortcut = "Ctrl+D") {
                        doc.actions.duplicateActive()
                    },
                    MenuItem(if (visible) Ditto3dStrings.actionHide() else Ditto3dStrings.actionShow()) {
                        doc.actions.toggleVisibility(id)
                    },
                    MenuItem(if (locked) Ditto3dStrings.actionUnlock() else Ditto3dStrings.actionLock()) {
                        doc.actions.toggleLock(id)
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()), shortcut = "Del") {
                        doc.actions.deleteActive()
                    },
                ),
            )
        }
    }
}

/**
 * Mode-gated Inspector strictly ordering editable controls before readouts.
 * - Zero Display section (those live in bottom-right `ViewportViewMenu`).
 * - Sculpt Brush controls appear ONLY in `ModelToolMode.Sculpt`.
 * - Paint Material Library & `.dittomat` bridge appear ONLY in `ModelToolMode.Paint`.
 */
@Composable
internal fun InspectorContent(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    var labelWidth by remember { mutableStateOf(86.dp) }
    val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 72.0..170.0) { labelWidth = it } }

    CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
        ScrollColumn(modifier.background(colors.panel)) {
            when (doc.state.toolMode) {
                ModelToolMode.MeshEdit -> MeshEditInspectorSections(doc)
                ModelToolMode.Sculpt -> SculptBrushSection(doc)
                ModelToolMode.Paint -> PaintMaterialSection(doc)
            }
            // Read-only telemetry strictly after editable controls.
            MeshReadoutsSection(doc)
        }
    }
}

object InspectorPanel {
    val SECTION_ORDER: List<String> = listOf("controls", "readouts")
}

@Composable
private fun CollapsibleSection(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    var collapsed by remember { mutableStateOf(false) }
    Section(title = title, icon = icon, collapsed = collapsed, onToggle = { collapsed = !collapsed }) {
        content()
    }
}

@Composable
private fun DpiMatchedNumberField(
    value: Float,
    range: ClosedFloatingPointRange<Double>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableIntStateOf(120) }
    val span = (range.endInclusive - range.start).coerceAtLeast(1e-4)
    val fill = ((value.toDouble() - range.start) / span).toFloat().coerceIn(0f, 1f)
    // toolkit.ui.NumberField adds `travelledPx / 4.0 * step`, so `step = span * 4.0 / widthPx`
    // matches the cursor 1:1 to the fill bar across every Windows DPI scale (100%..200%).
    val stepPerUnit = (span * 4.0) / widthPx.coerceAtLeast(60).toDouble()
    NumberField(
        value = value.toDouble(),
        onChange = { onChange(it.toFloat()) },
        step = stepPerUnit,
        range = range,
        fill = fill,
        modifier = modifier.onSizeChanged { widthPx = it.width },
    )
}

@Composable
private fun SculptBrushSection(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    val brushes = remember {
        listOf(BrushKind.Draw, BrushKind.Clay, BrushKind.Inflate, BrushKind.Smooth, BrushKind.Grab, BrushKind.Crease)
    }
    CollapsibleSection(title = Ditto3dStrings.inspectorSectionSculpt(), icon = Icons.Raise) {
        FieldRow(Ditto3dStrings.brushType()) {
            Dropdown(
                selected = doc.activeBrush,
                options = brushes,
                label = ::brushLabel,
                onSelect = doc.studio::selectBrush,
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.brushRadius()) {
            DpiMatchedNumberField(
                value = prefs.radius,
                range = 0.05..3.0,
                onChange = { v -> doc.updateBrushPrefs { it.copy(radius = v) } },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.brushStrength()) {
            DpiMatchedNumberField(
                value = prefs.strength,
                range = 0.05..1.0,
                onChange = { v -> doc.updateBrushPrefs { it.copy(strength = v) } },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.brushDyntopo()) {
            Checkbox(
                checked = prefs.dyntopoEnabled,
                onChange = { on -> doc.updateBrushPrefs { it.copy(dyntopoEnabled = on) } },
            )
        }
        FieldRow(Ditto3dStrings.brushSymmetryX()) {
            Checkbox(
                checked = prefs.symmetryX,
                onChange = { on -> doc.updateBrushPrefs { it.copy(symmetryX = on) } },
            )
        }
    }
}

@Composable
private fun PaintMaterialSection(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    CollapsibleSection(title = Ditto3dStrings.paintSectionMaterials(), icon = Icons.Layers) {
        FieldRow(Ditto3dStrings.inspectorFieldShading()) {
            Dropdown(
                selected = doc.channelSolo,
                options = PbrChannelSolo.entries,
                label = ::channelLabel,
                onSelect = doc.view::setChannelSolo,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        for (mat in DittoMatRegistry.library) {
            val active = doc.state.activeMaterialName.equals(mat.name, ignoreCase = true)
            val firstLayer = mat.layers.firstOrNull()
            val swatch = if (firstLayer != null) Color(firstLayer.baseR, firstLayer.baseG, firstLayer.baseB) else colors.accent
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Metrics.rowHeight + 2.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (active) colors.selection else Color.Transparent)
                    .clickable { doc.studio.applyMaterialPreset(mat) }
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(13.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(swatch)
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(3.dp)),
                )
                Label(mat.name, color = colors.text, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(Ditto3dStrings.paintEditMaterial(), icon = Icons.Layers, primary = true) {
                doc.studio.openActiveMaterialInEditor()
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(Ditto3dStrings.paintExportSmartGroup(), icon = Icons.Duplicate) {
                    doc.studio.exportSmartGroupToMaterialEditor()
                }
                IconButton(Icons.Tools, Ditto3dStrings.materialBakeMaps()) {
                    doc.studio.bakeMaterialMaps()
                }
            }
        }
    }
}

@Composable
private fun MeshEditInspectorSections(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val active = doc.state.activeObject()
    if (active == null) {
        EmptyMessage(Ditto3dStrings.inspectorNoSelection(), Modifier.fillMaxWidth().padding(20.dp))
        return
    }
    CollapsibleSection(title = Ditto3dStrings.inspectorSectionTransform(), icon = Icons.Move) {
        FieldRow(Ditto3dStrings.inspectorFieldName()) {
            TextInput(
                value = active.name,
                onCommit = { next -> doc.actions.renameObject(active.id, next) },
                selectOnFocus = true,
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.inspectorFieldLocation()) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                NumberField(
                    value = active.location.x.toDouble(),
                    onChange = { v -> doc.actions.translateActiveTo(v.toFloat(), active.location.y, active.location.z) },
                    step = 0.05,
                    decimals = 2,
                    accent = colors.axisX,
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    value = active.location.y.toDouble(),
                    onChange = { v -> doc.actions.translateActiveTo(active.location.x, v.toFloat(), active.location.z) },
                    step = 0.05,
                    decimals = 2,
                    accent = colors.axisY,
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    value = active.location.z.toDouble(),
                    onChange = { v -> doc.actions.translateActiveTo(active.location.x, active.location.y, v.toFloat()) },
                    step = 0.05,
                    decimals = 2,
                    accent = colors.axisZ,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionSubdivide())) { doc.actions.subdivideActive() }
            Button(Ditto3dStrings.modVoxelRemesh()) { doc.actions.applyModifier("voxel") }
            AddMenu(
                tooltip = Ditto3dStrings.actionModelingOps(),
                items = {
                    listOf(
                        MenuItem(Ditto3dStrings.actionSmoothSubdivide()) { doc.actions.smoothSubdivideActive() },
                        MenuItem(Ditto3dStrings.actionExtrude(), shortcut = "E") { doc.actions.extrudeActive() },
                        MenuItem(Ditto3dStrings.actionInset()) { doc.actions.insetActive() },
                        MenuItem(Ditto3dStrings.actionBevel()) { doc.actions.bevelActive() },
                        MenuItem.SEPARATOR,
                        MenuItem(Ditto3dStrings.modDecimate()) { doc.actions.applyModifier("decimate") },
                        MenuItem(Ditto3dStrings.modSolidify()) { doc.actions.applyModifier("solidify") },
                        MenuItem(Ditto3dStrings.modMirror()) { doc.actions.applyModifier("mirror") },
                        MenuItem(Ditto3dStrings.modSmooth()) { doc.actions.applyModifier("smooth") },
                    )
                },
            )
        }
    }
}

@Composable
private fun MeshReadoutsSection(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    val active = doc.state.activeObject() ?: return
    CollapsibleSection(title = Ditto3dStrings.inspectorSectionReadouts(), icon = Icons.Section) {
        FieldRow(Ditto3dStrings.inspectorReadoutVertices()) {
            Label(NumberFormatter.count(active.vertexCount), style = type.mono, color = colors.text)
        }
        FieldRow(Ditto3dStrings.inspectorReadoutTriangles()) {
            Label(NumberFormatter.count(active.triangleCount), style = type.mono, color = colors.text)
        }
        FieldRow(Ditto3dStrings.inspectorReadoutEdges()) {
            Label(NumberFormatter.count(active.edgeCount), style = type.mono, color = colors.text)
        }
    }
}

private fun brushLabel(kind: BrushKind): String = when (kind) {
    BrushKind.Draw -> Ditto3dStrings.brushDraw()
    BrushKind.Clay -> Ditto3dStrings.brushClay()
    BrushKind.Inflate -> Ditto3dStrings.brushInflate()
    BrushKind.Smooth -> Ditto3dStrings.brushSmooth()
    BrushKind.Grab -> Ditto3dStrings.brushGrab()
    BrushKind.Crease -> Ditto3dStrings.brushCrease()
    else -> kind.name
}

private fun channelLabel(solo: PbrChannelSolo): String = when (solo) {
    PbrChannelSolo.Lit -> Ditto3dStrings.channelLit()
    PbrChannelSolo.BaseColor -> Ditto3dStrings.channelBaseColor()
    PbrChannelSolo.Normal -> Ditto3dStrings.channelNormal()
    PbrChannelSolo.Roughness -> Ditto3dStrings.channelRoughness()
    PbrChannelSolo.Metallic -> Ditto3dStrings.channelMetallic()
    PbrChannelSolo.AmbientOcclusion -> Ditto3dStrings.channelAo()
    PbrChannelSolo.Emissive -> Ditto3dStrings.channelEmissive()
}
