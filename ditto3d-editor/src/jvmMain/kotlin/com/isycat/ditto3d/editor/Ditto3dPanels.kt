package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.SymmetryLinkMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoNumberField
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.ditto3d.viewport.onModifiedPrimaryClick
import com.isycat.ditto3d.viewport.onSecondaryClick
import com.isycat.ditto3d.viewport.trackFocusedInput
import toolkit.ui.Checkbox
import toolkit.ui.EmptyMessage
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LabelColumn
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.SearchField
import toolkit.ui.Section
import toolkit.ui.TextInput
import toolkit.ui.rememberHover
import kotlin.math.sqrt

/**
 * Scene Hierarchy sidebar kept persistently visible across Model, UV, Nodes, and Rig modes.
 */
@Composable
internal fun SceneHierarchyContent(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    var query by remember { mutableStateOf("") }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SearchField(
                query = query,
                onQuery = { query = it },
                placeholder = Ditto3dStrings.hierarchySearch(),
                modifier = Modifier.weight(1f).trackFocusedInput(),
            )
            HierarchyAddButton(doc)
        }
        val visibleIds = doc.state.order.filter { id ->
            val obj = doc.state.objectById(id) ?: return@filter false
            query.isBlank() || obj.name.contains(query, ignoreCase = true)
        }
        if (visibleIds.isEmpty()) {
            EmptyMessage(Ditto3dStrings.hierarchyEmpty(), Modifier.fillMaxSize().padding(16.dp))
        } else {
            HintedScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(vertical = 4.dp)) {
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
private fun HierarchyAddButton(doc: Ditto3dDocument) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(
            icon = Icons.Plus,
            tooltip = Ditto3dStrings.actionAddMenu(),
            selected = open,
            size = 24.dp,
            iconSize = 14.dp,
            onClick = { open = true },
        )
        if (open) {
            ActionBarPopupMenu(
                onDismiss = { open = false },
                alignEnd = true,
                preferAbove = false,
                items = listOf(
                    MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddCube()), icon = Icons.BoxCollider) {
                        doc.actions.addPrimitive("cube")
                    },
                    MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddQuadSphere()), icon = Icons.Sphere) {
                        doc.actions.addPrimitive("quadsphere")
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
                    MenuItem.SEPARATOR,
                    MenuItem("Import File (glTF, USD, FBX, OBJ, 3MF, STL)...", icon = Icons.Directory) {
                        doc.actions.importMeshFile()
                    },
                ),
            )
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
                    if (id !in doc.state.selectedIds) doc.actions.selectObject(id)
                    menuOpen = true
                }
                .onModifiedPrimaryClick { shift, ctrl ->
                    doc.interaction.selectObjectWithModifiers(id, shift = shift, ctrl = ctrl)
                }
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
                    modifier = Modifier.weight(1f).trackFocusedInput(),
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
            ActionBarPopupMenu(
                onDismiss = { menuOpen = false },
                preferAbove = false,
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
    var labelWidth by remember { mutableStateOf(112.dp) }
    val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 96.0..180.0) { labelWidth = it } }

    CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
        HintedScrollColumn(modifier, Modifier.padding(top = 0.dp, bottom = 8.dp)) {
            when (doc.state.macroMode) {
                MacroMode.Uv -> UvInspectorSections(doc)
                MacroMode.Rig -> RigInspectorSections(doc)
                else -> when (doc.state.toolMode) {
                    ModelToolMode.MeshEdit -> MeshEditInspectorSections(doc)
                    ModelToolMode.Sculpt -> SculptBrushSection(doc)
                    ModelToolMode.Paint -> PaintStudioSections(doc)
                }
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
    decimals: Int = 2,
    suffix: String = "",
    logScale: Boolean = false,
) {
    DittoSliderField(
        value = value,
        range = range.start.toFloat()..range.endInclusive.toFloat(),
        onChange = onChange,
        modifier = modifier,
        decimals = decimals,
        suffix = suffix,
        logScale = logScale,
    )
}

private const val EQUILATERAL_DENSITY_NUM = 4.0
private const val SQRT_3 = 1.7320508075688772
private const val MIN_DYNTOPO_EDGE_M = 0.0005f
private const val MAX_DYNTOPO_EDGE_M = 0.40f

private fun edgeMetersToDensity(edgeMeters: Float, unit: LengthUnit): Float {
    val eUnit = (edgeMeters / unit.metersPerUnit.toFloat()).coerceAtLeast(1e-5f)
    return (EQUILATERAL_DENSITY_NUM / (SQRT_3 * eUnit * eUnit)).toFloat()
}

private fun densityToEdgeMeters(density: Float, unit: LengthUnit): Float {
    val eUnit = sqrt(EQUILATERAL_DENSITY_NUM / (SQRT_3 * density.toDouble().coerceAtLeast(1e-8)))
    return (eUnit * unit.metersPerUnit).toFloat().coerceIn(MIN_DYNTOPO_EDGE_M, MAX_DYNTOPO_EDGE_M)
}

private fun densityRangeFor(unit: LengthUnit): ClosedFloatingPointRange<Double> =
    edgeMetersToDensity(MAX_DYNTOPO_EDGE_M, unit).toDouble()..edgeMetersToDensity(MIN_DYNTOPO_EDGE_M, unit).toDouble()

/**
 * Sculpt brush settings ONLY (brush selection lives in the ActionBar; mesh operations live in the
 * top-bar Sculpt menu). Dynamic Detail appears only on brushes that support topology refinement and
 * uses absolute world-space surface density (`tris/mm²`, `tris/cm²`, `tris/m²`, `tris/in²`).
 */
@Composable
private fun SculptBrushSection(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    val unit = doc.state.viewportPrefs.lengthUnit
    val canDyntopo = supportsDynamicDetail(doc.activeBrush)
    InspectorSection(title = brushDisplayName(doc.activeBrush), icon = Icons.Raise) {
        TippedFieldRow(Ditto3dStrings.brushRadius(), "World-space influence radius of the sculpt brush ([ / ] or Ctrl+Alt drag).") {
            DpiMatchedSlider(prefs.radius, 0.05..3.0, { v -> doc.updateBrushPrefs { it.copy(radius = v) } }, Modifier.weight(1f))
        }
        TippedFieldRow(Ditto3dStrings.brushStrength(), "Intensity of each brush dab; hold Shift to smooth or Ctrl to invert.") {
            DpiMatchedSlider(prefs.strength, 0.05..1.0, { v -> doc.updateBrushPrefs { it.copy(strength = v) } }, Modifier.weight(1f))
        }
        TippedFieldRow(Ditto3dStrings.brushFalloff(), "Profile curve controlling how brush strength tapers from center to edge.") {
            DittoDropdown(
                selected = FalloffCurve.entries.getOrElse(prefs.falloffOrdinal) { FalloffCurve.Smooth },
                options = FalloffCurve.entries,
                label = { it.name },
                onSelect = { curve -> doc.updateBrushPrefs { it.copy(falloffOrdinal = curve.ordinal) } },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(
            Ditto3dStrings.brushSpacing(),
            "Distance between consecutive brush dabs as a fraction of brush radius. Lower values are smoother.",
        ) {
            DpiMatchedSlider(prefs.strokeSpacing, 0.02..0.60, { v ->
                doc.updateBrushPrefs { it.copy(strokeSpacing = v) }
            }, Modifier.weight(1f))
        }
        TippedFieldRow(
            Ditto3dStrings.brushFrontFaces(),
            "Restrict sculpting to faces pointing toward the camera so thin walls do not pull through.",
        ) {
            Checkbox(prefs.frontFacesOnly, onChange = { on -> doc.updateBrushPrefs { it.copy(frontFacesOnly = on) } })
        }
        if (canDyntopo) {
            TippedFieldRow(
                Ditto3dStrings.brushDyntopo(),
                "Automatically subdivides or collapses triangles under the brush to maintain a fixed world-space polygon density.",
            ) {
                Checkbox(prefs.dyntopoEnabled, onChange = { on -> doc.updateBrushPrefs { it.copy(dyntopoEnabled = on) } })
            }
            if (prefs.dyntopoEnabled) {
                val density = edgeMetersToDensity(prefs.dyntopoDetailSize, unit)
                TippedFieldRow(
                    "Detail Density",
                    "Absolute world-space triangle density (independent of camera zoom) in triangles per square ${unit.suffix}.",
                ) {
                    DpiMatchedSlider(
                        value = density,
                        range = densityRangeFor(unit),
                        onChange = { nextDensity ->
                            doc.updateBrushPrefs { it.copy(dyntopoDetailSize = densityToEdgeMeters(nextDensity, unit)) }
                        },
                        modifier = Modifier.weight(1f),
                        suffix = " tris/${unit.suffix}²",
                        logScale = true,
                    )
                }
                TippedFieldRow(
                    "Align Edges",
                    "Aligns newly created Dynamic Detail edges along the brush stroke direction to reduce jagged ridges.",
                ) {
                    DpiMatchedSlider(
                        value = prefs.topologyRake,
                        range = 0.0..1.0,
                        onChange = { v -> doc.updateBrushPrefs { it.copy(topologyRake = v) } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        TippedFieldRow(
            Ditto3dStrings.sculptAlphaStencil(),
            "Grayscale stamp mask modulating the brush shape for pores, rivets, cracks, and surface grain.",
        ) {
            DittoDropdown(
                selected = prefs.alphaPreset,
                options = SculptAlphaPreset.entries,
                label = { it.name },
                onSelect = { preset -> Ditto3dRound2Actions.applyAlphaPreset(doc, preset) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("Lazy Mouse", "Trails the brush smoothly behind your pointer to eliminate hand jitter on long curves.") {
            Checkbox(prefs.lazyMouse, onChange = { on -> doc.updateBrushPrefs { it.copy(lazyMouse = on) } })
        }
        if (prefs.lazyMouse) {
            TippedFieldRow(
                "Stabilizer",
                "Smoothing weight for Lazy Mouse. Higher values produce steadier strokes with more trailing lag.",
            ) {
                DpiMatchedSlider(
                    value = prefs.lazyMouseSmoothing,
                    range = 0.1..0.85,
                    onChange = { v -> doc.updateBrushPrefs { it.copy(lazyMouseSmoothing = v) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    FaceGroupsSection(doc, ModelToolMode.Sculpt)
    ZbrushSculptLayersSection(doc)
    SymmetryInspectorSection(
        doc = doc,
        linkMode = prefs.symmetryLink,
        onChangeLinkMode = { mode -> doc.updateBrushPrefs { it.copy(symmetryLink = mode) } },
        activeSettings = prefs.effectiveSymmetry(doc.state.sceneSymmetry),
        onUpdateSettings = { transform ->
            if (prefs.symmetryLink == SymmetryLinkMode.Linked) {
                doc.state = doc.state.copy(sceneSymmetry = transform(doc.state.sceneSymmetry))
            } else {
                doc.updateBrushPrefs { it.copy(customSymmetry = transform(it.customSymmetry)) }
            }
        },
    )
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
        TippedFieldRow(Ditto3dStrings.inspectorFieldName(), "Display name of the selected object in the scene hierarchy.") {
            TextInput(
                value = active.name,
                onCommit = { next -> doc.actions.renameObject(active.id, next) },
                selectOnFocus = true,
                modifier = Modifier.weight(1f).trackFocusedInput(),
            )
        }
        TippedFieldRow(
            Ditto3dStrings.inspectorFieldLocation(),
            "World-space center position (X, Y, Z). Drag to scrub or click to type an exact value.",
        ) {
            XyzNumberRow(
                x = active.location.x,
                y = active.location.y,
                z = active.location.z,
                step = 0.05,
                onChange = { nx, ny, nz -> doc.actions.translateActiveTo(nx, ny, nz) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(
            Ditto3dStrings.inspectorFieldRotation(),
            "Object orientation in degrees (X, Y, Z). Drag to scrub or click to type.",
        ) {
            XyzNumberRow(
                x = active.rotationDeg.x,
                y = active.rotationDeg.y,
                z = active.rotationDeg.z,
                step = 1.0,
                onChange = { rx, ry, rz -> doc.actions.rotateActiveTo(rx, ry, rz) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.inspectorFieldScale(), "Object scale multipliers along X, Y, and Z.") {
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
internal fun MeshEditToolSections(doc: Ditto3dDocument) {
    InspectorSection(title = "Selection", icon = Ditto3dActionIcons.selectTool) {
        TippedFieldRow(
            "Select Through",
            "Include back-facing and occluded vertices, edges, and faces inside Box, Circle, and Lasso selections.",
        ) {
            Checkbox(doc.state.viewportPrefs.xraySelection, onChange = { on ->
                doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(xraySelection = on))
                doc.requestRender()
            })
        }
        if (doc.state.selectTool == SelectToolKind.Circle) {
            TippedFieldRow(Ditto3dStrings.selectBrushRadius(), "Screen-space radius of the Circle Select brush ([ / ]).") {
                DpiMatchedSlider(
                    value = doc.state.viewportPrefs.brushSelectRadiusPx,
                    range = 8.0..200.0,
                    onChange = { v ->
                        doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(brushSelectRadiusPx = v))
                    },
                    modifier = Modifier.weight(1f),
                    decimals = 0,
                    suffix = " px",
                )
            }
        }
    }
    FaceGroupsSection(doc, ModelToolMode.MeshEdit)
    val prop = doc.state.proportionalEdit
    InspectorSection(title = Ditto3dStrings.editSectionProportional(), icon = Icons.Smooth) {
        TippedFieldRow(
            Ditto3dStrings.editPropEnabled(),
            "Smoothly pull neighboring unselected geometry when transforming in Edit mode (O).",
        ) {
            Checkbox(prop.enabled, onChange = { on ->
                doc.state = doc.state.copy(proportionalEdit = prop.copy(enabled = on))
            })
        }
        if (prop.enabled) {
            TippedFieldRow(Ditto3dStrings.editPropRadius(), "World-space falloff radius for proportional editing.") {
                DpiMatchedSlider(prop.radius, 0.1..4.0, { v ->
                    doc.state = doc.state.copy(proportionalEdit = prop.copy(radius = v))
                }, Modifier.weight(1f))
            }
            TippedFieldRow(Ditto3dStrings.brushFalloff(), "Falloff curve shaping how strongly neighbors follow the selection.") {
                DittoDropdown(
                    selected = FalloffCurve.entries.getOrElse(prop.falloffOrdinal) { FalloffCurve.Smooth },
                    options = FalloffCurve.entries,
                    label = { it.name },
                    onSelect = { c -> doc.state = doc.state.copy(proportionalEdit = prop.copy(falloffOrdinal = c.ordinal)) },
                    modifier = Modifier.weight(1f),
                )
            }
            TippedFieldRow(
                Ditto3dStrings.editPropConnected(),
                "Restrict proportional falloff to topologically connected mesh islands only.",
            ) {
                Checkbox(prop.connectedOnly, onChange = { on ->
                    doc.state = doc.state.copy(proportionalEdit = prop.copy(connectedOnly = on))
                })
            }
        }
    }
    SymmetryInspectorSection(
        doc = doc,
        activeSettings = doc.state.sceneSymmetry,
        onUpdateSettings = { transform ->
            doc.state = doc.state.copy(sceneSymmetry = transform(doc.state.sceneSymmetry))
        },
    )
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
    val stepF = step.toFloat()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DittoNumberField(value = x, onChange = {
            onChange(it, y, z)
        }, step = stepF, decimals = 2, accent = colors.axisX, modifier = Modifier.weight(1f))
        DittoNumberField(value = y, onChange = {
            onChange(x, it, z)
        }, step = stepF, decimals = 2, accent = colors.axisY, modifier = Modifier.weight(1f))
        DittoNumberField(value = z, onChange = {
            onChange(x, y, it)
        }, step = stepF, decimals = 2, accent = colors.axisZ, modifier = Modifier.weight(1f))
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
