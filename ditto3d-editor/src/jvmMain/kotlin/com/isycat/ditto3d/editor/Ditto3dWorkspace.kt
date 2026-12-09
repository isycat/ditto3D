package com.isycat.ditto3d.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.lookFrom
import com.isycat.ditto3d.core.spinQuarter
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.ViewMenuActions
import com.isycat.ditto3d.viewport.ViewMenuLabels
import com.isycat.ditto3d.viewport.ViewportInteractions
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.Button
import toolkit.ui.EmptyMessage
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.ScrollColumn
import toolkit.ui.Separator
import toolkit.ui.Shape

private val LEFT_SIDEBAR_WIDTH = 224.dp
private val RIGHT_SIDEBAR_WIDTH = 304.dp

/**
 * Primary workspace inside [Ditto3dDocument]:
 * - Top Macro Mode bar (`Model | UV | Nodes | Rig`) + Tool Mode toggle (`Mesh Edit | Sculpt | Paint`)
 * - Strict separation: `UV`, `Nodes`, and `Rig` have ONLY their own dedicated tools (no gizmo/sculpt/paint clutter)
 * - Seamless 1dp hairline `Separator()` chrome matching `moonshine` and `EditorColors`
 */
@Composable
internal fun Ditto3dWorkspace(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.window)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { ev -> handleViewportKeyEvent(doc, ev) },
    ) {
        MacroModeTopBar(doc)
        Separator()
        when (doc.state.macroMode) {
            MacroMode.Model -> ModelMacroWorkspace(doc, Modifier.weight(1f).fillMaxWidth())
            MacroMode.Uv -> UvMacroWorkspace(doc, Modifier.weight(1f).fillMaxWidth())
            MacroMode.Nodes -> NodesMacroWorkspace(doc, Modifier.weight(1f).fillMaxWidth())
            MacroMode.Rig -> RigMacroWorkspace(doc, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun MacroModeTopBar(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .background(colors.header)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ModeChip(Ditto3dStrings.macroModel(), doc.state.macroMode == MacroMode.Model) { doc.studio.setMacroMode(MacroMode.Model) }
        ModeChip(Ditto3dStrings.macroUv(), doc.state.macroMode == MacroMode.Uv) { doc.studio.setMacroMode(MacroMode.Uv) }
        ModeChip(Ditto3dStrings.macroNodes(), doc.state.macroMode == MacroMode.Nodes) { doc.studio.setMacroMode(MacroMode.Nodes) }
        ModeChip(Ditto3dStrings.macroRig(), doc.state.macroMode == MacroMode.Rig) { doc.studio.setMacroMode(MacroMode.Rig) }

        if (doc.state.macroMode == MacroMode.Model) {
            Spacer(Modifier.width(8.dp))
            Separator(Modifier.height(16.dp), vertical = true)
            Spacer(Modifier.width(8.dp))
            ModeChip(Ditto3dStrings.toolModeEdit(), doc.state.toolMode == ModelToolMode.MeshEdit) {
                doc.studio.setToolMode(ModelToolMode.MeshEdit)
            }
            ModeChip(Ditto3dStrings.toolModeSculpt(), doc.state.toolMode == ModelToolMode.Sculpt) {
                doc.studio.setToolMode(ModelToolMode.Sculpt)
            }
            ModeChip(Ditto3dStrings.toolModePaint(), doc.state.toolMode == ModelToolMode.Paint) {
                doc.studio.setToolMode(ModelToolMode.Paint)
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Button(text = label, primary = selected, onClick = onClick)
}

@Composable
private fun ModelMacroWorkspace(doc: Ditto3dDocument, modifier: Modifier) {
    Row(modifier) {
        SceneHierarchyContent(doc, Modifier.width(LEFT_SIDEBAR_WIDTH).fillMaxHeight())
        Separator(vertical = true)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            SharedViewportArea(doc, showHandles = true, showActionBar = true)
        }
        Separator(vertical = true)
        InspectorContent(doc, Modifier.width(RIGHT_SIDEBAR_WIDTH).fillMaxHeight())
    }
}

@Composable
private fun UvMacroWorkspace(doc: Ditto3dDocument, modifier: Modifier) {
    val colors = LocalColors.current
    Row(modifier) {
        Column(
            modifier = Modifier.weight(1f).fillMaxHeight().background(colors.panel).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(Ditto3dStrings.uvAutoSeams()) { doc.studio.runUvAction("seams") }
                Button(Ditto3dStrings.uvUnwrap(), primary = true) { doc.studio.runUvAction("unwrap") }
                Button(Ditto3dStrings.uvSmartProject()) { doc.studio.runUvAction("smart") }
                Button(Ditto3dStrings.uvPackUdim()) { doc.studio.runUvAction("pack") }
            }
            Separator()
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().clip(Shape).background(colors.window).border(1.dp, colors.border, Shape),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = doc.uvBitmap
                if (bmp != null) {
                    Image(bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(12.dp))
                } else {
                    EmptyMessage(Ditto3dStrings.uvEmpty(), Modifier.padding(16.dp))
                }
            }
        }
        Separator(vertical = true)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            SharedViewportArea(doc, showHandles = false, showActionBar = false)
        }
    }
}

@Composable
private fun NodesMacroWorkspace(doc: Ditto3dDocument, modifier: Modifier) {
    val colors = LocalColors.current
    Row(modifier) {
        Column(
            modifier = Modifier.weight(1f).fillMaxHeight().background(colors.panel).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(Ditto3dStrings.nodeNoiseSphere(), icon = Icons.Sphere) { doc.studio.evaluateNodePreset("noise") }
                Button(Ditto3dStrings.nodeHelixPipe(), icon = Icons.Spline) { doc.studio.evaluateNodePreset("helix") }
                Button(Ditto3dStrings.nodeScatterCubes(), icon = Icons.BoxCollider) { doc.studio.evaluateNodePreset("scatter") }
            }
            Separator()
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().clip(Shape).background(colors.window).border(1.dp, colors.border, Shape),
                contentAlignment = Alignment.Center,
            ) {
                EmptyMessage(Ditto3dStrings.nodesEmpty(), Modifier.padding(16.dp))
            }
        }
        Separator(vertical = true)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            SharedViewportArea(doc, showHandles = false, showActionBar = false)
        }
    }
}

@Composable
private fun RigMacroWorkspace(doc: Ditto3dDocument, modifier: Modifier) {
    val colors = LocalColors.current
    Row(modifier) {
        Column(Modifier.width(LEFT_SIDEBAR_WIDTH + 40.dp).fillMaxHeight().background(colors.panel)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(Ditto3dStrings.skelAddBone(), icon = Icons.Plus, primary = true) { doc.studio.addSkeletonBone() }
                Button(Ditto3dStrings.skelBindWeights(), icon = Icons.Link) { doc.studio.bindSkinWeights() }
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
        Separator(vertical = true)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            SharedViewportArea(doc, showHandles = false, showActionBar = false)
        }
    }
}

@Composable
private fun SharedViewportArea(doc: Ditto3dDocument, showHandles: Boolean, showActionBar: Boolean) {
    val prefs = doc.state.viewportPrefs
    Box(Modifier.fillMaxSize()) {
        Ditto3dViewport(
            frameBitmap = doc.frameBitmap,
            camera = doc.state.camera,
            headsUpText = doc.liveHeadsUp,
            headsUpNote = doc.liveHeadsUpNote,
            announcement = doc.announcement,
            onAnnouncementEnded = { ended -> if (doc.announcement == ended) doc.announcement = null },
            gizmoMode = if (showHandles) doc.state.gizmoMode else GizmoMode.Select,
            gizmoOrigin = if (showHandles) doc.activeGizmoOrigin() else null,
            gizmoLitPart = if (showHandles) doc.gizmoLitPart else null,
            viewMenu = ViewMenuActions(
                projection = doc.state.camera.projection,
                orthoWhenFaceOn = prefs.orthoWhenFaceOn,
                orbitAbout = prefs.orbitAbout,
                shading = prefs.shading,
                showGrid = prefs.showGrid,
                showWireframeOverlay = prefs.showWireframeOverlay,
                labels = buildViewMenuLabels(doc),
                onSetProjection = doc.view::setProjection,
                onToggleOrthoWhenFaceOn = doc.view::toggleOrthoWhenFaceOn,
                onSetOrbitAbout = doc.view::setOrbitAbout,
                onSetShading = doc.view::updateShading,
                onToggleGrid = doc.view::toggleGrid,
                onToggleWireframeOverlay = doc.view::toggleWireframeOverlay,
                onResetView = doc.view::frameSelection,
            ),
            contextMenuItems = { viewportContextMenu(doc) },
            interactions = ViewportInteractions(
                onViewportResize = doc::onViewportResize,
                onOrbit = { dyaw, dpitch -> doc.view.orbitWithPrefs(dyaw, dpitch) },
                onPan = { dx, dy -> doc.view.updateCamera { it.pan(dx, dy) } },
                onZoom = { factor -> doc.view.updateCamera { it.zoom(factor) } },
                onZoomAt = { factor, nx, ny -> doc.view.zoomAt(factor, nx, ny) },
                onLookFrom = { cubeView ->
                    doc.view.updateCamera { it.lookFrom(cubeView.x.toFloat(), cubeView.y.toFloat(), cubeView.z.toFloat()) }
                },
                onSpinQuarter = { quarters -> doc.view.updateCamera { it.spinQuarter(quarters) } },
                onPrimaryPick = { nx, ny, shift -> doc.interaction.onPrimaryClick(nx, ny, shift) },
                onPrimaryPress = { nx, ny, shift, ctrl, alt -> doc.interaction.onPrimaryPress(nx, ny, shift, ctrl, alt) },
                onPrimaryDrag = { drag -> doc.interaction.onPrimaryDrag(drag) },
                onPrimaryRelease = { _, _, wasDrag -> doc.interaction.onPrimaryRelease(wasDrag) },
                onHover = { nx, ny -> doc.interaction.onHover(nx, ny) },
                onHoverExit = { doc.interaction.onHoverExit() },
            ),
            modifier = Modifier.fillMaxSize(),
        )
        if (showActionBar) {
            ViewportActionBar(
                doc = doc,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            )
        }
    }
}

private fun buildViewMenuLabels(doc: Ditto3dDocument): ViewMenuLabels = ViewMenuLabels(
    viewTooltip = Ditto3dStrings.viewTitle(),
    orthographic = Ditto3dStrings.viewOrthographic(),
    perspective = Ditto3dStrings.viewPerspective(),
    perspWithOrthoFaces = Ditto3dStrings.viewPerspOrthoFaces(),
    orthoWhenFaceOn = Ditto3dStrings.viewOrthoFaceOn(),
    orbitSelection = "${Ditto3dStrings.viewOrbitAround()}: ${Ditto3dStrings.viewOrbitSelection()}",
    orbitCursor = "${Ditto3dStrings.viewOrbitAround()}: ${Ditto3dStrings.viewOrbitCursor()}",
    orbitView = "${Ditto3dStrings.viewOrbitAround()}: ${Ditto3dStrings.viewOrbitView()}",
    shadingStudio = Ditto3dStrings.shadingStudio(),
    shadingMatCap = Ditto3dStrings.shadingMatcap(),
    shadingWireframe = Ditto3dStrings.shadingWireframe(),
    shadingXRay = Ditto3dStrings.shadingXray(),
    grid = Ditto3dStrings.viewGrid(),
    wireframeOverlay = Ditto3dStrings.viewWireframeOverlay(),
    resetView = Ditto3dStrings.viewReset(),
    resetShortcut = doc.shortcutHint(Ditto3dKeys.frameSelection),
)

private fun viewportContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    if (doc.state.macroMode != MacroMode.Model) {
        return listOf(
            MenuItem(Ditto3dStrings.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) {
                doc.view.frameSelection()
            },
        )
    }
    return when (doc.state.toolMode) {
        ModelToolMode.Sculpt -> sculptContextMenu(doc)
        ModelToolMode.Paint -> paintContextMenu(doc)
        ModelToolMode.MeshEdit -> meshEditContextMenu(doc)
    }
}

private fun sculptContextMenu(doc: Ditto3dDocument): List<MenuItem> = listOf(
    MenuItem(Ditto3dStrings.brushDraw()) { doc.studio.selectBrush(BrushKind.Draw) },
    MenuItem(Ditto3dStrings.brushClay()) { doc.studio.selectBrush(BrushKind.Clay) },
    MenuItem(Ditto3dStrings.brushInflate()) { doc.studio.selectBrush(BrushKind.Inflate) },
    MenuItem(Ditto3dStrings.brushSmooth()) { doc.studio.selectBrush(BrushKind.Smooth) },
    MenuItem(Ditto3dStrings.brushGrab()) { doc.studio.selectBrush(BrushKind.Grab) },
    MenuItem(Ditto3dStrings.brushCrease()) { doc.studio.selectBrush(BrushKind.Crease) },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.modVoxelRemesh()) { doc.actions.applyModifier("voxel") },
    MenuItem(Ditto3dStrings.toolModeEdit(), shortcut = "Tab") { doc.studio.setToolMode(ModelToolMode.MeshEdit) },
)

private fun paintContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    val presets = DittoMatRegistry.library.map { mat ->
        MenuItem(mat.name, checked = doc.state.activeMaterialName == mat.name) { doc.studio.applyMaterialPreset(mat) }
    }
    return listOf(
        MenuItem(Ditto3dStrings.paintEditMaterial(), icon = Icons.Layers) { doc.studio.openActiveMaterialInEditor() },
        MenuItem(Ditto3dStrings.paintExportSmartGroup(), icon = Icons.Duplicate) { doc.studio.exportSmartGroupToMaterialEditor() },
        MenuItem(Ditto3dStrings.materialBakeMaps(), icon = Icons.Tools) { doc.studio.bakeMaterialMaps() },
        MenuItem.SEPARATOR,
        MenuItem(Ditto3dStrings.paintSectionMaterials(), children = presets),
    )
}

private fun meshEditContextMenu(doc: Ditto3dDocument): List<MenuItem> = buildList {
    if (doc.state.activeObject() != null) {
        add(MenuItem(Ditto3dStrings.actionExtrude(), shortcut = "E") { doc.actions.extrudeActive() })
        add(MenuItem(Ditto3dStrings.actionInset()) { doc.actions.insetActive() })
        add(MenuItem(Ditto3dStrings.actionBevel()) { doc.actions.bevelActive() })
        add(MenuItem.SEPARATOR)
        add(
            MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionSubdivide()), shortcut = "Ctrl+2") {
                doc.actions.subdivideActive()
            },
        )
        add(MenuItem(Ditto3dStrings.actionSmoothSubdivide()) { doc.actions.smoothSubdivideActive() })
        add(MenuItem(Ditto3dStrings.modVoxelRemesh()) { doc.actions.applyModifier("voxel") })
        add(MenuItem.SEPARATOR)
        add(MenuItem(Ditto3dStrings.toolModeSculpt(), shortcut = "Tab") { doc.studio.setToolMode(ModelToolMode.Sculpt) })
        add(
            MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDuplicate()), shortcut = "Ctrl+D") {
                doc.actions.duplicateActive()
            },
        )
        add(MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()), shortcut = "Del") { doc.actions.deleteActive() })
        add(MenuItem.SEPARATOR)
    }
    add(
        MenuItem(
            label = Ditto3dStrings.actionMenuAdd(),
            icon = Icons.Plus,
            children = listOf(
                MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddCube())) { doc.actions.addPrimitive("cube") },
                MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddSphere())) { doc.actions.addPrimitive("sphere") },
                MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddCylinder())) { doc.actions.addPrimitive("cylinder") },
                MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddTorus())) { doc.actions.addPrimitive("torus") },
                MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddSculptGrid())) { doc.actions.addPrimitive("grid") },
            ),
        ),
    )
    add(MenuItem(Ditto3dStrings.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) { doc.view.frameSelection() })
}

private fun handleViewportKeyEvent(doc: Ditto3dDocument, ev: androidx.compose.ui.input.key.KeyEvent): Boolean {
    if (ev.type != KeyEventType.KeyDown) return false
    if (ev.key == Key.Escape) return doc.handleEscape()
    return if (ev.isCtrlPressed) {
        handleCtrlShortcut(doc, ev)
    } else {
        handleToolShortcut(doc, ev) || handleViewShortcut(doc, ev) || handleDomainShortcut(doc, ev.key)
    }
}

private fun handleCtrlShortcut(doc: Ditto3dDocument, ev: androidx.compose.ui.input.key.KeyEvent): Boolean = when (ev.key) {
    Key.Z -> true.also { if (ev.isShiftPressed) doc.undo.redo() else doc.undo.undo() }
    Key.Y -> true.also { doc.undo.redo() }
    Key.Two -> true.also { if (ev.isShiftPressed) doc.actions.smoothSubdivideActive() else doc.actions.subdivideActive() }
    Key.B -> true.also { doc.actions.bevelActive() }
    Key.D -> true.also { doc.actions.duplicateActive() }
    else -> false
}

private fun handleToolShortcut(doc: Ditto3dDocument, ev: androidx.compose.ui.input.key.KeyEvent): Boolean = when (ev.key) {
    Key.Tab -> true.also { doc.studio.toggleEditSculptMode() }
    Key.D, Key.B -> true.also { doc.studio.setToolMode(ModelToolMode.Sculpt) }
    Key.P -> true.also { doc.studio.setToolMode(ModelToolMode.Paint) }
    Key.G -> true.also { doc.view.setGizmoMode(GizmoMode.Move) }
    Key.R -> true.also { doc.view.setGizmoMode(GizmoMode.Rotate) }
    Key.S -> true.also { doc.view.setGizmoMode(GizmoMode.Scale) }
    Key.E -> true.also { doc.actions.extrudeActive() }
    Key.I -> true.also { doc.actions.insetActive() }
    Key.Delete, Key.X -> true.also { doc.actions.deleteActive() }
    else -> false
}

private fun handleViewShortcut(doc: Ditto3dDocument, ev: androidx.compose.ui.input.key.KeyEvent): Boolean = when (ev.key) {
    Key.F -> true.also { doc.view.frameSelection() }
    Key.Z -> when {
        ev.isShiftPressed -> true.also { doc.view.toggleWireframeOverlay() }
        ev.isAltPressed -> true.also { doc.view.toggleXRay() }
        else -> false
    }
    else -> false
}

private fun handleDomainShortcut(doc: Ditto3dDocument, key: Key): Boolean = when (key) {
    Key.One -> true.also { doc.view.setEditContext(EditContext.Object) }
    Key.Two -> true.also { doc.view.setEditContext(EditContext.Vertex) }
    Key.Three -> true.also { doc.view.setEditContext(EditContext.Edge) }
    Key.Four -> true.also { doc.view.setEditContext(EditContext.Face) }
    else -> false
}
