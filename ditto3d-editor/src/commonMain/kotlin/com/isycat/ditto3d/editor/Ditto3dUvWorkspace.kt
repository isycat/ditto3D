package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvPreferencesState
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.core.UvTransformStep
import com.isycat.ditto3d.core.UvUnwrapMethod
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.UvCanvasInteractions
import com.isycat.ditto3d.viewport.UvEditorCanvas
import com.isycat.ditto3d.viewport.ViewportHudInsets
import toolkit.ui.FieldRow
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import toolkit.ui.Separator

/**
 * Full RizomUV-grade interactive UV workspace:
 * - Left pane: Interactive 2D [UvEditorCanvas] (click/marquee island selection, Move/Rotate/Scale
 *   island dragging, pan/zoom toward cursor, checker or live painted texture backdrop) + floating
 *   bottom UV Action Bar (Select/Move/Rotate/Scale | Mark/Clear/Auto Seams | SLIM/LSCM/Smart/Project
 *   | Orient/Equalize/Pack/Relax).
 * - Right pane: Live 3D viewport in Edge Selection mode so seams can be cut directly on the 3D mesh.
 */
@Composable
internal fun UvWorkspaceContent(doc: Ditto3dDocument, leftClearance: Dp, hudInsets: ViewportHudInsets) {
    val uvPrefs = doc.state.uvPrefs
    val activeId = doc.state.activeObjectId
    val texSet = activeId?.let { doc.texturesByMesh[it]?.firstOrNull() }
    val backdropTex = texSet?.baseColor

    val interactions = remember(doc) {
        UvCanvasInteractions(
            onClickSelect = { u, v, add -> doc.selectUvIslandAt(u, v, add) },
            onBoxSelect = { minU, minV, maxU, maxV, add ->
                doc.selectUvBox(minU, minV, maxU, maxV, add)
            },
            onTransformStep = { du, dv, rot, su, sv, recordUndo ->
                doc.transformSelectedUvs(UvTransformStep(du, dv, rot, su, sv, recordUndo))
            },
            onTransformFinish = { doc.finishUvTransform() },
            onUvSculptDab = { kind, u, v, du, dv ->
                doc.runUvSculptDab(UvSculptDabSpec(kind, u, v, du, dv))
            },
        )
    }
    val contextMenuProvider = remember(doc) { { uvCanvasContextMenu(doc) } }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1.25f)
                    .fillMaxHeight()
                    .background(LocalColors.current.window),
            ) {
                UvEditorCanvas(
                    snapshot = doc.uvOverlaySnapshot,
                    backdropTexture = backdropTex,
                    textureRevision = doc.textureRevision,
                    texUdimCols = texSet?.udimCols ?: 1,
                    texUdimRows = texSet?.udimRows ?: 1,
                    backdropMode = uvPrefs.backdrop,
                    activeTool = uvPrefs.activeTool,
                    udimTiles = uvPrefs.udimTiles,
                    interactions = interactions,
                    contextMenuItems = contextMenuProvider,
                    leftClearance = leftClearance,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Separator(vertical = true)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                SharedViewportArea(doc, showHandles = false, showActionBar = false, hudInsets = hudInsets)
            }
        }
        UvFloatingActionBar(
            doc = doc,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = FLOATING_PANEL_GAP),
        )
    }
}

private fun uvUnwrapMenuItems(doc: Ditto3dDocument): List<MenuItem> {
    val active = doc.state.uvPrefs.unwrapMethod
    return listOf(
        MenuItem(Ditto3dStrings.uvUnwrapPelt(), checked = active == UvUnwrapMethod.Pelt) {
            doc.runUvUnwrap(UvUnwrapMethod.Pelt)
        },
        MenuItem(Ditto3dStrings.uvUnwrapSlim(), checked = active == UvUnwrapMethod.MinimumStretch) {
            doc.runUvUnwrap(UvUnwrapMethod.MinimumStretch)
        },
        MenuItem(Ditto3dStrings.uvUnwrapLscm(), checked = active == UvUnwrapMethod.AngleBased) {
            doc.runUvUnwrap(UvUnwrapMethod.AngleBased)
        },
        MenuItem(Ditto3dStrings.uvSmartProject(), checked = active == UvUnwrapMethod.SmartProject) {
            doc.runUvUnwrap(UvUnwrapMethod.SmartProject)
        },
        MenuItem(Ditto3dStrings.uvFollowQuads(), checked = active == UvUnwrapMethod.FollowActiveQuads) {
            doc.runUvUnwrap(UvUnwrapMethod.FollowActiveQuads)
        },
        MenuItem.SEPARATOR,
        MenuItem(Ditto3dStrings.uvProjectBox(), checked = active == UvUnwrapMethod.Cube) {
            doc.runUvUnwrap(UvUnwrapMethod.Cube)
        },
        MenuItem(Ditto3dStrings.uvProjectCyl(), checked = active == UvUnwrapMethod.Cylinder) {
            doc.runUvUnwrap(UvUnwrapMethod.Cylinder)
        },
        MenuItem(Ditto3dStrings.uvProjectSph(), checked = active == UvUnwrapMethod.Sphere) {
            doc.runUvUnwrap(UvUnwrapMethod.Sphere)
        },
        MenuItem.SEPARATOR,
        MenuItem(Ditto3dStrings.uvMirrorU()) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0) },
        MenuItem(Ditto3dStrings.uvMirrorV()) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1) },
        MenuItem(Ditto3dStrings.uvReset()) { doc.runUvAction("reset") },
    )
}

private fun uvCanvasContextMenu(doc: Ditto3dDocument): List<MenuItem> = listOf(
    MenuItem(Ditto3dStrings.actionSelectAll(), shortcut = "Ctrl+A") { doc.actions.selectAllInContext() },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.uvMarkSeam(), shortcut = "C") { doc.runUvAction("mark-seam") },
    MenuItem(Ditto3dStrings.uvClearSeam(), shortcut = "Del") { doc.runUvAction("clear-seam") },
    MenuItem(Ditto3dStrings.uvAutoSeams()) { doc.runUvAction("seams") },
    MenuItem.SEPARATOR,
    MenuItem("${Ditto3dStrings.uvUnwrap()} (${uvUnwrapMethodLabel(doc.state.uvPrefs.unwrapMethod)})", shortcut = "U") {
        doc.runUvUnwrap()
    },
    MenuItem(label = Ditto3dStrings.uvUnwrapMethod(), children = uvUnwrapMenuItems(doc)),
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.uvOrient()) { doc.runUvAction("orient") },
    MenuItem(Ditto3dStrings.uvEqualize()) { doc.runUvAction("avg-scale") },
    MenuItem(Ditto3dStrings.uvPackUdim(), shortcut = "P") { doc.runUvAction("pack") },
    MenuItem(Ditto3dStrings.uvRelax()) { doc.runUvAction("relax") },
)

private val UV_SCULPT_TOOLS = setOf(UvToolKind.SculptGrab, UvToolKind.SculptRelax, UvToolKind.SculptPinch)

@Composable
private fun UvFloatingActionBar(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val prefs = doc.state.uvPrefs
    val hasActive = doc.state.activeObject() != null
    val hasMeshSelection = doc.state.canSubEdit

    FloatingActionBarRow(modifier = modifier) {
        BarIcon(Ditto3dActionIcons.selectTool, Ditto3dStrings.uvToolSelect(), prefs.activeTool == UvToolKind.Select) {
            doc.updateUvPrefs { it.copy(activeTool = UvToolKind.Select) }
        }
        BarIcon(Icons.Move, Ditto3dStrings.uvToolMove(), prefs.activeTool == UvToolKind.Move) {
            doc.updateUvPrefs { it.copy(activeTool = UvToolKind.Move) }
        }
        BarIcon(Icons.Rotate, Ditto3dStrings.uvToolRotate(), prefs.activeTool == UvToolKind.Rotate) {
            doc.updateUvPrefs { it.copy(activeTool = UvToolKind.Rotate) }
        }
        BarIcon(Icons.Scale, Ditto3dStrings.uvToolScale(), prefs.activeTool == UvToolKind.Scale) {
            doc.updateUvPrefs { it.copy(activeTool = UvToolKind.Scale) }
        }
        val uvSculptActive = prefs.activeTool in UV_SCULPT_TOOLS
        HoldMenuBarButton(
            icon = Icons.Pen,
            tooltip = Ditto3dStrings.uvToolSculptRelax(),
            selected = uvSculptActive,
            onClick = { doc.updateUvPrefs { it.copy(activeTool = UvToolKind.SculptRelax) } },
            items = {
                listOf(
                    MenuItem(Ditto3dStrings.uvToolSculptGrab(), checked = prefs.activeTool == UvToolKind.SculptGrab) {
                        doc.updateUvPrefs { it.copy(activeTool = UvToolKind.SculptGrab) }
                    },
                    MenuItem(Ditto3dStrings.uvToolSculptRelax(), checked = prefs.activeTool == UvToolKind.SculptRelax) {
                        doc.updateUvPrefs { it.copy(activeTool = UvToolKind.SculptRelax) }
                    },
                    MenuItem(Ditto3dStrings.uvToolSculptPinch(), checked = prefs.activeTool == UvToolKind.SculptPinch) {
                        doc.updateUvPrefs { it.copy(activeTool = UvToolKind.SculptPinch) }
                    },
                )
            },
        )
        BarDivider()
        BarIcon(
            Ditto3dActionIcons.domainVertex,
            Ditto3dStrings.editDomainVertex(),
            selected = hasMeshSelection && doc.state.editContext == EditContext.Vertex,
            enabled = hasMeshSelection,
        ) {
            doc.view.setEditContext(EditContext.Vertex)
        }
        BarIcon(
            Ditto3dActionIcons.domainEdge,
            Ditto3dStrings.editDomainEdge(),
            selected = hasMeshSelection && doc.state.editContext == EditContext.Edge,
            enabled = hasMeshSelection,
        ) {
            doc.view.setEditContext(EditContext.Edge)
        }
        BarIcon(
            Ditto3dActionIcons.domainFace,
            Ditto3dStrings.editDomainFace(),
            selected = hasMeshSelection && doc.state.editContext == EditContext.Face,
            enabled = hasMeshSelection,
        ) {
            doc.view.setEditContext(EditContext.Face)
        }
        BarDivider()
        val seamToolActive = prefs.activeTool == UvToolKind.CutSeam || prefs.activeTool == UvToolKind.WeldSeam
        HoldMenuBarButton(
            icon = if (prefs.activeTool == UvToolKind.WeldSeam) Ditto3dActionIcons.weldSeam else Ditto3dActionIcons.cutSeam,
            tooltip = if (prefs.activeTool == UvToolKind.WeldSeam) {
                Ditto3dStrings.uvToolWeldSeam()
            } else {
                Ditto3dStrings.uvToolCutSeam()
            },
            selected = seamToolActive,
            enabled = hasActive,
            onClick = {
                doc.view.setEditContext(EditContext.Edge)
                val next = if (seamToolActive) UvToolKind.Select else UvToolKind.CutSeam
                doc.updateUvPrefs { it.copy(activeTool = next) }
            },
            items = {
                listOf(
                    MenuItem(Ditto3dStrings.uvToolCutSeam(), checked = prefs.activeTool == UvToolKind.CutSeam) {
                        doc.view.setEditContext(EditContext.Edge)
                        doc.updateUvPrefs { it.copy(activeTool = UvToolKind.CutSeam) }
                    },
                    MenuItem(Ditto3dStrings.uvToolWeldSeam(), checked = prefs.activeTool == UvToolKind.WeldSeam) {
                        doc.view.setEditContext(EditContext.Edge)
                        doc.updateUvPrefs { it.copy(activeTool = UvToolKind.WeldSeam) }
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Ditto3dStrings.uvMarkSeam(), shortcut = "C") { doc.runUvAction("mark-seam") },
                    MenuItem(Ditto3dStrings.uvClearSeam(), shortcut = "Del") { doc.runUvAction("clear-seam") },
                )
            },
        )
        if (Ditto3dPreferencesPages.accessibilityPrefs.actionBar.isEnabled(BasicQuickAction.Delete)) {
            BarIcon(Ditto3dActionIcons.weldSeam, "${Ditto3dStrings.uvClearSeam()} (Del)", enabled = hasActive) {
                doc.runUvAction("clear-seam")
            }
        }
        BarIcon(Icons.Spline, Ditto3dStrings.uvAutoSeams(), enabled = hasActive) {
            doc.runUvAction("seams")
        }
        BarDivider()
        HoldMenuBarButton(
            icon = Icons.Grid,
            tooltip = "${Ditto3dStrings.uvUnwrap()} (${uvUnwrapMethodLabel(prefs.unwrapMethod)})",
            selected = false,
            enabled = hasActive,
            onClick = { doc.runUvUnwrap() },
            items = { uvUnwrapMenuItems(doc) },
        )
        BarDivider()
        BarIcon(Icons.Orbit, Ditto3dStrings.uvOrient(), enabled = hasActive) {
            doc.runUvAction("orient")
        }
        BarIcon(Ditto3dActionIcons.subdivide, Ditto3dStrings.uvEqualize(), enabled = hasActive) {
            doc.runUvAction("avg-scale")
        }
        BarIcon(Icons.Layers, Ditto3dStrings.uvPackUdim(), enabled = hasActive) {
            doc.runUvAction("pack")
        }
        BarIcon(Icons.Smooth, Ditto3dStrings.uvRelax(), enabled = hasActive) {
            doc.runUvAction("relax")
        }
    }
}

/**
 * Settings-only UV Inspector shown in the right floating panel when in UV mode (zero operations).
 */
@Composable
internal fun UvInspectorSections(doc: Ditto3dDocument) {
    val prefs: UvPreferencesState = doc.state.uvPrefs
    InspectorSection(title = Ditto3dStrings.uvSectionSettings(), icon = Icons.Grid) {
        FieldRow(Ditto3dStrings.uvUnwrapMethod()) {
            DittoDropdown(
                selected = prefs.unwrapMethod,
                options = UvUnwrapMethod.entries,
                label = ::uvUnwrapMethodLabel,
                onSelect = { method -> doc.updateUvPrefs { it.copy(unwrapMethod = method) } },
                modifier = Modifier.weight(1f),
            )
        }
        if (prefs.unwrapMethod == UvUnwrapMethod.Pelt) {
            FieldRow(Ditto3dStrings.uvPeltTension()) {
                DpiMatchedSlider(
                    value = prefs.peltTension * PELT_TENSION_PERCENT,
                    range = 0.0..100.0,
                    onChange = { v ->
                        doc.updateUvPrefs { it.copy(peltTension = (v / PELT_TENSION_PERCENT).coerceIn(0f, 1f)) }
                    },
                    modifier = Modifier.weight(1f),
                    decimals = 0,
                    suffix = "%",
                )
            }
        }
        FieldRow(Ditto3dStrings.uvBackdrop()) {
            DittoDropdown(
                selected = prefs.backdrop,
                options = UvBackdropMode.entries,
                label = { mode ->
                    when (mode) {
                        UvBackdropMode.Checker -> Ditto3dStrings.uvBackdropChecker()
                        UvBackdropMode.Texture -> Ditto3dStrings.uvBackdropTexture()
                        UvBackdropMode.Stretch -> Ditto3dStrings.uvBackdropStretch()
                        UvBackdropMode.None -> Ditto3dStrings.uvBackdropNone()
                    }
                },
                onSelect = { mode -> doc.updateUvPrefs { it.copy(backdrop = mode) } },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.uvAngleLimit()) {
            DpiMatchedSlider(
                value = prefs.angleLimitDeg,
                range = 15.0..89.0,
                onChange = { v -> doc.updateUvPrefs { it.copy(angleLimitDeg = v) } },
                modifier = Modifier.weight(1f),
                decimals = 0,
                suffix = "°",
            )
        }
        FieldRow(Ditto3dStrings.uvMargin()) {
            DpiMatchedSlider(
                value = prefs.islandMargin,
                range = 0.002..0.10,
                onChange = { v -> doc.updateUvPrefs { it.copy(islandMargin = v) } },
                modifier = Modifier.weight(1f),
                decimals = 3,
            )
        }
        FieldRow(Ditto3dStrings.uvRelaxIters()) {
            DpiMatchedSlider(
                value = prefs.relaxIterations.toFloat(),
                range = 1.0..24.0,
                onChange = { v -> doc.updateUvPrefs { it.copy(relaxIterations = v.toInt().coerceIn(1, 24)) } },
                modifier = Modifier.weight(1f),
                decimals = 0,
            )
        }
        FieldRow(Ditto3dStrings.uvUdimTiles()) {
            DpiMatchedSlider(
                value = prefs.udimTiles.toFloat(),
                range = 1.0..4.0,
                onChange = { v ->
                    val nextTiles = v.toInt().coerceIn(1, 4)
                    doc.updateUvPrefs { it.copy(udimTiles = nextTiles) }
                    doc.syncPaintUdimGrid()
                },
                modifier = Modifier.weight(1f),
                decimals = 0,
            )
        }
    }
}

private const val PELT_TENSION_PERCENT = 100f

internal fun uvUnwrapMethodLabel(method: UvUnwrapMethod): String = when (method) {
    UvUnwrapMethod.Pelt -> Ditto3dStrings.uvUnwrapPelt()
    UvUnwrapMethod.MinimumStretch -> Ditto3dStrings.uvUnwrapSlim()
    UvUnwrapMethod.AngleBased -> Ditto3dStrings.uvUnwrapLscm()
    UvUnwrapMethod.SmartProject -> Ditto3dStrings.uvSmartProject()
    UvUnwrapMethod.FollowActiveQuads -> Ditto3dStrings.uvFollowQuads()
    UvUnwrapMethod.Cube -> Ditto3dStrings.uvProjectBox()
    UvUnwrapMethod.Cylinder -> Ditto3dStrings.uvProjectCyl()
    UvUnwrapMethod.Sphere -> Ditto3dStrings.uvProjectSph()
}
