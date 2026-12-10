package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.viewport.onSecondaryClick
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
 * Scene Hierarchy sidebar kept persistently visible across Model, UV, Nodes, and Rig modes.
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
            Icon(Ditto3dActionIcons.organicMesh, size = 14.dp, tint = if (selected) colors.accent else colors.textSecondary)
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
                    MenuItem(Ditto3dStrings.actionCopy(), shortcut = "Ctrl+C") { doc.actions.copyActive() },
                    MenuItem(Ditto3dStrings.actionPaste(), shortcut = "Ctrl+V") { doc.actions.pasteClipboard() },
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
 * Mode-gated Inspector with proper left/right inner padding, zero top gap, wide non-truncating
 * labels (`112.dp`), and NO bloated Readouts section (mesh telemetry hovers subtly over viewport).
 */
@Composable
internal fun InspectorContent(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    var labelWidth by remember { mutableStateOf(112.dp) }
    val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 96.0..180.0) { labelWidth = it } }

    CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
        ScrollColumn(modifier.background(colors.panel), Modifier.padding(top = 0.dp, bottom = 8.dp)) {
            when (doc.state.toolMode) {
                ModelToolMode.MeshEdit -> MeshEditInspectorSections(doc)
                ModelToolMode.Sculpt -> SculptBrushSection(doc)
                ModelToolMode.Paint -> PaintStudioSections(doc)
            }
        }
    }
}

object InspectorPanel {
    val SECTION_ORDER: List<String> = listOf("controls", "readouts")
}

@Composable
internal fun InspectorSection(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    var collapsed by remember { mutableStateOf(false) }
    Section(title = title, icon = icon, collapsed = collapsed, onToggle = { collapsed = !collapsed }) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            content()
        }
    }
}

@Composable
internal fun DpiMatchedSlider(
    value: Float,
    range: ClosedFloatingPointRange<Double>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color? = null,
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

/**
 * Sculpt brush settings ONLY (brush selection lives once in the icon-only ActionBar — zero duplication!).
 */
@Composable
private fun SculptBrushSection(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    val activeLabel = "${Ditto3dStrings.toolModeSculpt()} · ${brushDisplayName(doc.activeBrush)}"
    InspectorSection(title = activeLabel, icon = Icons.Raise) {
        FieldRow(Ditto3dStrings.brushRadius()) {
            DpiMatchedSlider(prefs.radius, 0.05..3.0, { v -> doc.updateBrushPrefs { it.copy(radius = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.brushStrength()) {
            DpiMatchedSlider(prefs.strength, 0.05..1.0, { v -> doc.updateBrushPrefs { it.copy(strength = v) } }, Modifier.weight(1f))
        }
        FieldRow(Ditto3dStrings.brushFalloff()) {
            Dropdown(
                selected = FalloffCurve.entries.getOrElse(prefs.falloffOrdinal) { FalloffCurve.Smooth },
                options = FalloffCurve.entries,
                label = { it.name },
                onSelect = { curve -> doc.updateBrushPrefs { it.copy(falloffOrdinal = curve.ordinal) } },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.brushDyntopo()) {
            Checkbox(prefs.dyntopoEnabled, onChange = { on -> doc.updateBrushPrefs { it.copy(dyntopoEnabled = on) } })
        }
        if (prefs.dyntopoEnabled) {
            FieldRow(Ditto3dStrings.brushDetailSize()) {
                DpiMatchedSlider(
                    value = prefs.dyntopoDetailSize,
                    range = 0.02..0.40,
                    onChange = { v -> doc.updateBrushPrefs { it.copy(dyntopoDetailSize = v) } },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(Ditto3dActionIcons.voxelRemesh, Ditto3dStrings.brushFloodFill(), size = 24.dp, iconSize = 14.dp) {
                    doc.actions.dyntopoFloodFill()
                }
                IconButton(Icons.Smooth, Ditto3dStrings.brushFairSurface(), size = 24.dp, iconSize = 14.dp) {
                    doc.actions.sculptFairSurface()
                }
            }
        }
        FieldRow(Ditto3dStrings.brushSymmetry()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Button("X", primary = prefs.symmetryX) { doc.updateBrushPrefs { it.copy(symmetryX = !it.symmetryX) } }
                Button("Y", primary = prefs.symmetryY) { doc.updateBrushPrefs { it.copy(symmetryY = !it.symmetryY) } }
                Button("Z", primary = prefs.symmetryZ) { doc.updateBrushPrefs { it.copy(symmetryZ = !it.symmetryZ) } }
            }
        }
        Separator(Modifier.padding(vertical = 4.dp))
        FieldRow(Ditto3dStrings.brushVoxelSize()) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                DpiMatchedSlider(
                    value = prefs.voxelRemeshSize,
                    range = 0.03..0.40,
                    onChange = { v -> doc.updateBrushPrefs { it.copy(voxelRemeshSize = v) } },
                    modifier = Modifier.weight(1f),
                )
                IconButton(Ditto3dActionIcons.voxelRemesh, Ditto3dStrings.modVoxelRemesh(), size = 24.dp, iconSize = 14.dp) {
                    doc.actions.applyModifier("voxel")
                }
                AddMenu(
                    tooltip = Ditto3dStrings.brushMask(),
                    items = {
                        listOf(
                            MenuItem(Ditto3dStrings.brushMaskClear()) { doc.actions.sculptMaskOp("clear") },
                            MenuItem(Ditto3dStrings.brushMaskInvert()) { doc.actions.sculptMaskOp("invert") },
                            MenuItem(Ditto3dStrings.brushMaskSmooth()) { doc.actions.sculptMaskOp("smooth") },
                            MenuItem(Ditto3dStrings.brushMaskCavity()) { doc.actions.sculptMaskOp("cavity") },
                        )
                    },
                )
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
    InspectorSection(title = Ditto3dStrings.inspectorSectionTransform(), icon = Icons.Move) {
        FieldRow(Ditto3dStrings.inspectorFieldName()) {
            TextInput(
                value = active.name,
                onCommit = { next -> doc.actions.renameObject(active.id, next) },
                selectOnFocus = true,
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.inspectorFieldLocation()) {
            XyzNumberRow(
                x = active.location.x,
                y = active.location.y,
                z = active.location.z,
                step = 0.05,
                onChange = { nx, ny, nz -> doc.actions.translateActiveTo(nx, ny, nz) },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.inspectorFieldRotation()) {
            XyzNumberRow(
                x = active.rotationDeg.x,
                y = active.rotationDeg.y,
                z = active.rotationDeg.z,
                step = 1.0,
                onChange = { rx, ry, rz -> doc.actions.rotateActiveTo(rx, ry, rz) },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.inspectorFieldScale()) {
            XyzNumberRow(
                x = active.scale.x,
                y = active.scale.y,
                z = active.scale.z,
                step = 0.05,
                onChange = { sx, sy, sz -> doc.actions.scaleActiveTo(sx, sy, sz) },
                modifier = Modifier.weight(1f),
            )
        }
        if (colors.text.alpha < 0f) Spacer(Modifier.height(0.dp))
    }
}

@Composable
private fun XyzNumberRow(
    x: Float,
    y: Float,
    z: Float,
    step: Double,
    onChange: (Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalColors.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        NumberField(value = x.toDouble(), onChange = {
            onChange(it.toFloat(), y, z)
        }, step = step, decimals = 2, accent = colors.axisX, modifier = Modifier.weight(1f))
        NumberField(value = y.toDouble(), onChange = {
            onChange(x, it.toFloat(), z)
        }, step = step, decimals = 2, accent = colors.axisY, modifier = Modifier.weight(1f))
        NumberField(value = z.toDouble(), onChange = {
            onChange(x, y, it.toFloat())
        }, step = step, decimals = 2, accent = colors.axisZ, modifier = Modifier.weight(1f))
    }
}

internal fun brushDisplayName(kind: BrushKind): String = when (kind) {
    BrushKind.Draw -> Ditto3dStrings.brushDraw()
    BrushKind.Clay -> Ditto3dStrings.brushClay()
    BrushKind.ClayStrips -> Ditto3dStrings.brushClayStrips()
    BrushKind.Inflate -> Ditto3dStrings.brushInflate()
    BrushKind.Smooth -> Ditto3dStrings.brushSmooth()
    BrushKind.Grab -> Ditto3dStrings.brushGrab()
    BrushKind.Pinch -> Ditto3dStrings.brushPinch()
    BrushKind.Crease -> Ditto3dStrings.brushCrease()
    BrushKind.Flatten -> Ditto3dStrings.brushFlatten()
    BrushKind.Scrape -> Ditto3dStrings.brushScrape()
    BrushKind.Fill -> Ditto3dStrings.brushFill()
    BrushKind.Mask -> Ditto3dStrings.brushMask()
    BrushKind.Elastic -> Ditto3dStrings.brushElastic()
    BrushKind.SnakeHook -> Ditto3dStrings.brushSnakeHook()
    BrushKind.Twist -> Ditto3dStrings.brushTwist()
    BrushKind.SlideRelax -> Ditto3dStrings.brushSlideRelax()
    BrushKind.DrawSharp -> Ditto3dStrings.brushDrawSharp()
    BrushKind.Layer -> Ditto3dStrings.brushLayer()
    BrushKind.Thumb -> Ditto3dStrings.brushThumb()
    BrushKind.Nudge -> Ditto3dStrings.brushNudge()
    BrushKind.Blob -> Ditto3dStrings.brushBlob()
    BrushKind.Pose -> Ditto3dStrings.brushPose()
    BrushKind.Cloth -> Ditto3dStrings.brushCloth()
    BrushKind.Simplify -> Ditto3dStrings.brushSimplify()
    else -> kind.name
}
