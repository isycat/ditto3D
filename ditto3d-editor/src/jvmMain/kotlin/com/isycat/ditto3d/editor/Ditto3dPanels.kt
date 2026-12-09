package com.isycat.ditto3d.editor

import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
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
import toolkit.ui.ScrollColumn
import toolkit.ui.SearchField
import toolkit.ui.Section
import toolkit.ui.Separator
import toolkit.ui.Shape
import toolkit.ui.rememberHover

class SceneHierarchyPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.hierarchy"
    override val title: String get() = Ditto3dStrings.panelHierarchy()
    override val icon: ImageVector get() = Icons.Scene
    override val side: PanelSide = PanelSide.LEFT

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        val doc = place.front as? Ditto3dDocument ?: return
        val colors = LocalColors.current
        var query by remember { mutableStateOf("") }

        Column(modifier = modifier.fillMaxSize().background(colors.panel)) {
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
                            name = obj.name,
                            selected = id in doc.state.selectedIds,
                            visible = obj.visible,
                            locked = obj.locked,
                            onSelect = { doc.actions.selectObject(id) },
                            onToggleVisible = { doc.actions.toggleVisibility(id) },
                            onToggleLock = { doc.actions.toggleLock(id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HierarchyObjectRow(
    name: String,
    selected: Boolean,
    visible: Boolean,
    locked: Boolean,
    onSelect: () -> Unit,
    onToggleVisible: () -> Unit,
    onToggleLock: () -> Unit,
) {
    val colors = LocalColors.current
    val hover = rememberHover()
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(Metrics.rowHeight + 2.dp)
            .background(bg)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onSelect)
            .padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Model,
            size = 14.dp,
            tint = if (selected) colors.accent else colors.textSecondary,
        )
        Spacer(Modifier.width(7.dp))
        Label(
            text = name,
            color = if (visible) colors.text else colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            icon = if (visible) Icons.Eye else Icons.EyeOff,
            tooltip = null,
            tint = if (visible) colors.textSecondary else colors.textDisabled,
            size = 22.dp,
            iconSize = 13.dp,
            onClick = onToggleVisible,
        )
        IconButton(
            icon = Icons.Lock,
            tooltip = null,
            tint = if (locked) colors.accent else colors.textDisabled,
            size = 22.dp,
            iconSize = 12.dp,
            onClick = onToggleLock,
        )
    }
}

/**
 * Inspector panel following strict "controls before calculations" ordering using `toolkit.ui`
 * `Section`, `FieldRow`, `Dropdown`, `Checkbox`, `NumberField`, and `Button`.
 */
class InspectorPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.inspector"
    override val title: String get() = Ditto3dStrings.panelInspector()
    override val icon: ImageVector get() = Icons.Tools
    override val side: PanelSide = PanelSide.RIGHT

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        val doc = place.front as? Ditto3dDocument ?: return
        val colors = LocalColors.current
        var labelWidth by remember { mutableStateOf(Metrics.labelWidth) }
        val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 72.0..180.0) { labelWidth = it } }

        CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
            ScrollColumn(modifier.fillMaxSize().background(colors.panel)) {
                if (doc.state.activeTool.isOpen) {
                    ToolApplyHeader(doc)
                }
                DisplaySection(doc)
                SculptBrushSection(doc)
                TransformAndReadoutsSections(doc)
            }
        }
    }

    companion object {
        val SECTION_ORDER: List<String> = listOf("controls", "readouts")
    }
}

@Composable
private fun ToolApplyHeader(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.header)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(Ditto3dStrings.toolSculpt(), style = LocalType.current.heading, modifier = Modifier.weight(1f))
        Button(Ditto3dStrings.toolApply(), primary = true) { doc.studio.toggleSculptTool() }
        Button(Ditto3dStrings.toolCancel()) { doc.studio.toggleSculptTool() }
    }
    Separator()
}

@Composable
private fun CollapsibleSection(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    var collapsed by remember { mutableStateOf(false) }
    Section(title = title, icon = icon, collapsed = collapsed, onToggle = { collapsed = !collapsed }) {
        content()
    }
}

@Composable
private fun DisplaySection(doc: Ditto3dDocument) {
    val prefs = doc.state.viewportPrefs
    CollapsibleSection(title = Ditto3dStrings.inspectorSectionDisplay(), icon = Icons.Camera) {
        FieldRow(Ditto3dStrings.inspectorFieldShading()) {
            Dropdown(
                selected = prefs.shading,
                options = ShadingMode.entries,
                label = ::shadingLabel,
                onSelect = doc.view::updateShading,
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.inspectorFieldGrid()) {
            Checkbox(checked = prefs.showGrid, onChange = { doc.view.toggleGrid() })
        }
        FieldRow(Ditto3dStrings.inspectorFieldWireframe()) {
            Checkbox(checked = prefs.showWireframeOverlay, onChange = { doc.view.toggleWireframeOverlay() })
        }
    }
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
            NumberField(
                value = prefs.radius.toDouble(),
                onChange = { v -> doc.updateBrushPrefs { it.copy(radius = v.toFloat()) } },
                step = 0.02,
                range = 0.05..3.0,
                fill = ((prefs.radius - 0.05f) / 2.95f).coerceIn(0f, 1f),
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.brushStrength()) {
            NumberField(
                value = prefs.strength.toDouble(),
                onChange = { v -> doc.updateBrushPrefs { it.copy(strength = v.toFloat()) } },
                step = 0.02,
                range = 0.05..2.0,
                fill = ((prefs.strength - 0.05f) / 1.95f).coerceIn(0f, 1f),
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
private fun TransformAndReadoutsSections(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    val active = doc.state.activeObject()
    if (active == null) {
        EmptyMessage(Ditto3dStrings.inspectorNoSelection(), Modifier.fillMaxWidth().padding(20.dp))
        return
    }
    CollapsibleSection(title = Ditto3dStrings.inspectorSectionTransform(), icon = Icons.Move) {
        FieldRow(Ditto3dStrings.inspectorFieldLocation()) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                NumberField(
                    value = active.location.x.toDouble(),
                    onChange = {},
                    accent = colors.axisX,
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    value = active.location.y.toDouble(),
                    onChange = {},
                    accent = colors.axisY,
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    value = active.location.z.toDouble(),
                    onChange = {},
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
                        MenuItem(Ditto3dStrings.modDecimate()) { doc.actions.applyModifier("decimate") },
                        MenuItem(Ditto3dStrings.modSolidify()) { doc.actions.applyModifier("solidify") },
                        MenuItem(Ditto3dStrings.modMirror()) { doc.actions.applyModifier("mirror") },
                        MenuItem(Ditto3dStrings.modSmooth()) { doc.actions.applyModifier("smooth") },
                        MenuItem.SEPARATOR,
                        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDuplicate()), icon = Icons.Duplicate) {
                            doc.actions.duplicateActive()
                        },
                    )
                },
            )
        }
    }
    // Read-only telemetry strictly after editable controls.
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

class MaterialLayersPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.materials"
    override val title: String get() = Ditto3dStrings.panelMaterials()
    override val icon: ImageVector get() = Icons.Layers
    override val side: PanelSide = PanelSide.RIGHT

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        val doc = place.front as? Ditto3dDocument ?: return
        val colors = LocalColors.current
        Column(modifier.fillMaxSize().background(colors.panel)) {
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldRow(Ditto3dStrings.inspectorFieldShading()) {
                    Dropdown(
                        selected = doc.channelSolo,
                        options = PbrChannelSolo.entries,
                        label = ::channelLabel,
                        onSelect = doc.view::setChannelSolo,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(Ditto3dStrings.materialAddFill(), icon = Icons.Plus) { doc.studio.addMaterialLayer(fill = true) }
                    Button(Ditto3dStrings.materialAddPaint(), icon = Icons.Paint) { doc.studio.addMaterialLayer(fill = false) }
                    IconButton(Icons.Tools, Ditto3dStrings.materialBakeMaps()) { doc.studio.bakeMaterialMaps() }
                }
            }
            Separator()
            if (doc.materialLayers.isEmpty()) {
                EmptyMessage(Ditto3dStrings.materialsEmpty(), Modifier.fillMaxSize().padding(16.dp))
            } else {
                ScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(vertical = 4.dp)) {
                    for (layer in doc.materialLayers) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(Metrics.rowHeight + 4.dp).padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Layers, size = 14.dp, tint = colors.accent)
                            Spacer(Modifier.width(8.dp))
                            Label(layer.name, Modifier.weight(1f), color = if (layer.visible) colors.text else colors.textMuted)
                            IconButton(
                                icon = if (layer.visible) Icons.Eye else Icons.EyeOff,
                                tooltip = null,
                                tint = if (layer.visible) colors.textSecondary else colors.textDisabled,
                                size = 22.dp,
                                iconSize = 13.dp,
                                onClick = { doc.studio.toggleMaterialLayer(layer.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

class HistoryPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.history"
    override val title: String get() = Ditto3dStrings.panelHistory()
    override val icon: ImageVector get() = Icons.Clock
    override val side: PanelSide = PanelSide.RIGHT

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        val doc = place.front as? Ditto3dDocument ?: return
        val colors = LocalColors.current
        val steps = doc.undo.history

        if (steps.isEmpty()) {
            EmptyMessage(Ditto3dStrings.historyEmpty(), modifier.fillMaxSize().background(colors.panel).padding(16.dp))
        } else {
            ScrollColumn(modifier.fillMaxSize().background(colors.panel), Modifier.padding(vertical = 4.dp)) {
                steps.forEachIndexed { idx, edit ->
                    val hover = rememberHover()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(Metrics.rowHeight + 2.dp)
                            .background(if (hover.hovered) colors.hover else Color.Transparent)
                            .hoverable(hover.source)
                            .clickable(hover.source, indication = null) { doc.undo.jumpTo(idx + 1) }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label("${idx + 1}.", style = LocalType.current.mono, color = colors.textMuted)
                        Spacer(Modifier.width(8.dp))
                        Label(edit.name, color = colors.text)
                    }
                }
            }
        }
    }
}

class UvViewportPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.uv"
    override val title: String get() = Ditto3dStrings.panelUv()
    override val icon: ImageVector get() = Icons.Texture
    override val side: PanelSide = PanelSide.BOTTOM

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        val doc = place.front as? Ditto3dDocument ?: return
        val colors = LocalColors.current
        Row(
            modifier = modifier.fillMaxSize().background(colors.panel).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val bmp = doc.uvBitmap
            if (bmp != null) {
                Box(Modifier.size(164.dp).clip(Shape).border(1.dp, colors.borderStrong, Shape)) {
                    Image(bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
            } else {
                EmptyMessage(Ditto3dStrings.uvEmpty(), Modifier.weight(1f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(Ditto3dStrings.uvAutoSeams()) { doc.studio.runUvAction("seams") }
                Button(Ditto3dStrings.uvUnwrap()) { doc.studio.runUvAction("unwrap") }
                Button(Ditto3dStrings.uvSmartProject()) { doc.studio.runUvAction("smart") }
                Button(Ditto3dStrings.uvPackUdim()) { doc.studio.runUvAction("pack") }
            }
        }
    }
}

class TimelineNlaPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.timeline"
    override val title: String get() = Ditto3dStrings.panelTimeline()
    override val icon: ImageVector get() = Icons.Animation
    override val side: PanelSide = PanelSide.BOTTOM

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        val doc = place.front as? Ditto3dDocument ?: return
        val colors = LocalColors.current
        Column(modifier.fillMaxSize().background(colors.panel)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(Ditto3dStrings.skelAddBone(), icon = Icons.Plus) { doc.studio.addSkeletonBone() }
                Button(Ditto3dStrings.skelBindWeights(), icon = Icons.Link) { doc.studio.bindSkinWeights() }
                Spacer(Modifier.weight(1f))
                Label("${Ditto3dStrings.skelFrame()} ${doc.currentFrame}", style = LocalType.current.mono, color = colors.textSecondary)
            }
            Separator()
            if (doc.skeletonBones.isEmpty()) {
                EmptyMessage(Ditto3dStrings.timelineEmpty(), Modifier.fillMaxSize().padding(16.dp))
            } else {
                ScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                    for (bone in doc.skeletonBones) {
                        Row(Modifier.fillMaxWidth().height(Metrics.rowHeight), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Animation, size = 13.dp, tint = colors.accent)
                            Spacer(Modifier.width(8.dp))
                            Label(bone.name, color = colors.text)
                        }
                    }
                }
            }
        }
    }
}

class NodeGraphPanel : EditorPanel<PanelPlace> {
    override val id: String = "ditto3d.nodes"
    override val title: String get() = Ditto3dStrings.panelNodes()
    override val icon: ImageVector get() = Icons.Spline
    override val side: PanelSide = PanelSide.BOTTOM

    override fun showsBeside(front: EditorDocument): Boolean = front is Ditto3dDocument

    @Composable
    override fun Content(place: PanelPlace, modifier: Modifier) {
        val doc = place.front as? Ditto3dDocument ?: return
        val colors = LocalColors.current
        Column(modifier.fillMaxSize().background(colors.panel)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(Ditto3dStrings.nodeNoiseSphere(), icon = Icons.Sphere) { doc.studio.evaluateNodePreset("noise") }
                Button(Ditto3dStrings.nodeHelixPipe(), icon = Icons.Spline) { doc.studio.evaluateNodePreset("helix") }
                Button(Ditto3dStrings.nodeScatterCubes(), icon = Icons.BoxCollider) { doc.studio.evaluateNodePreset("scatter") }
            }
            Separator()
            EmptyMessage(Ditto3dStrings.nodesEmpty(), Modifier.fillMaxSize().padding(16.dp))
        }
    }
}

private fun shadingLabel(mode: ShadingMode): String = when (mode) {
    ShadingMode.StudioPbr -> Ditto3dStrings.shadingStudio()
    ShadingMode.MatCap -> Ditto3dStrings.shadingMatcap()
    ShadingMode.Wireframe -> Ditto3dStrings.shadingWireframe()
    ShadingMode.XRay -> Ditto3dStrings.shadingXray()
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
