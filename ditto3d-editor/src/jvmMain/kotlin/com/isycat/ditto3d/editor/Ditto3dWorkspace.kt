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
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.flown
import com.isycat.ditto3d.core.lookFrom
import com.isycat.ditto3d.core.spinQuarter
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.FlatModeTab
import com.isycat.ditto3d.viewport.FlatSegmentItem
import com.isycat.ditto3d.viewport.FlatSegmentedRail
import com.isycat.ditto3d.viewport.LeftDragMode
import com.isycat.ditto3d.viewport.ViewMenuActions
import com.isycat.ditto3d.viewport.ViewMenuLabels
import com.isycat.ditto3d.viewport.ViewportInteractions
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.Button
import toolkit.ui.EmptyMessage
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.ScrollColumn
import toolkit.ui.Separator
import toolkit.ui.Shape

private val LEFT_SIDEBAR_WIDTH = 224.dp
private val RIGHT_SIDEBAR_WIDTH = 316.dp

/**
 * Primary workspace inside [Ditto3dDocument]:
 * - Top Macro Mode bar (`Model | UV | Nodes | Rig`) + Tool Mode toggle (`Mesh Edit | Sculpt | Paint`)
 * - Persistent Scene Hierarchy on the left across ALL macro modes (including UV, Nodes, and Rig!)
 * - Subtle viewport stats HUD at bottom-left, icon-only ActionBar at bottom-center, ViewCube + ViewMenu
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
            .onKeyEvent { ev -> handleDitto3dKeyEvent(doc, ev) },
    ) {
        MacroModeTopBar(doc)
        Separator()
        Row(Modifier.weight(1f).fillMaxWidth()) {
            LeftSceneSidebar(doc, Modifier.width(LEFT_SIDEBAR_WIDTH).fillMaxHeight())
            Separator(vertical = true)
            when (doc.state.macroMode) {
                MacroMode.Model -> ModelMacroContent(doc, Modifier.weight(1f).fillMaxHeight())
                MacroMode.Uv -> UvMacroContent(doc, Modifier.weight(1f).fillMaxHeight())
                MacroMode.Nodes -> NodesMacroContent(doc, Modifier.weight(1f).fillMaxHeight())
                MacroMode.Rig -> RigMacroContent(doc, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun LeftSceneSidebar(doc: Ditto3dDocument, modifier: Modifier) {
    if (doc.state.macroMode != MacroMode.Rig) {
        SceneHierarchyContent(doc, modifier)
        return
    }
    Column(modifier) {
        SceneHierarchyContent(doc, Modifier.weight(1f).fillMaxWidth())
        Separator()
        SkeletonBonesPanel(doc, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun SkeletonBonesPanel(doc: Ditto3dDocument, modifier: Modifier) {
    val colors = LocalColors.current
    Column(modifier.background(colors.panel)) {
        if (doc.skeletonBones.isEmpty()) {
            EmptyMessage(Ditto3dStrings.timelineEmpty(), Modifier.fillMaxSize().padding(16.dp))
        } else {
            ScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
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

@Composable
private fun MacroModeTopBar(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .background(colors.header)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlatModeTab(Ditto3dStrings.macroModel(), doc.state.macroMode == MacroMode.Model, { doc.studio.setMacroMode(MacroMode.Model) })
        FlatModeTab(Ditto3dStrings.macroUv(), doc.state.macroMode == MacroMode.Uv, { doc.studio.setMacroMode(MacroMode.Uv) })
        FlatModeTab(Ditto3dStrings.macroNodes(), doc.state.macroMode == MacroMode.Nodes, { doc.studio.setMacroMode(MacroMode.Nodes) })
        FlatModeTab(Ditto3dStrings.macroRig(), doc.state.macroMode == MacroMode.Rig, { doc.studio.setMacroMode(MacroMode.Rig) })

        Spacer(Modifier.width(8.dp))
        Separator(Modifier.height(16.dp), vertical = true)
        Spacer(Modifier.width(10.dp))

        when (doc.state.macroMode) {
            MacroMode.Model -> FlatSegmentedRail {
                FlatSegmentItem(Ditto3dStrings.toolModeEdit(), doc.state.toolMode == ModelToolMode.MeshEdit) {
                    doc.studio.setToolMode(ModelToolMode.MeshEdit)
                }
                FlatSegmentItem(Ditto3dStrings.toolModeSculpt(), doc.state.toolMode == ModelToolMode.Sculpt) {
                    doc.studio.setToolMode(ModelToolMode.Sculpt)
                }
                FlatSegmentItem(Ditto3dStrings.toolModePaint(), doc.state.toolMode == ModelToolMode.Paint) {
                    doc.studio.setToolMode(ModelToolMode.Paint)
                }
            }
            MacroMode.Uv -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Icons.Spline, Ditto3dStrings.uvAutoSeams(), size = 24.dp, iconSize = 14.dp) { doc.studio.runUvAction("seams") }
                IconButton(Icons.Grid, Ditto3dStrings.uvUnwrap(), size = 24.dp, iconSize = 14.dp, tint = colors.accent) {
                    doc.studio.runUvAction("unwrap")
                }
                IconButton(Icons.BoxCollider, Ditto3dStrings.uvSmartProject(), size = 24.dp, iconSize = 14.dp) {
                    doc.studio.runUvAction("smart")
                }
                IconButton(Icons.Layers, Ditto3dStrings.uvPackUdim(), size = 24.dp, iconSize = 14.dp) { doc.studio.runUvAction("pack") }
            }
            MacroMode.Nodes -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Icons.Sphere, Ditto3dStrings.nodeNoiseSphere(), size = 24.dp, iconSize = 14.dp) {
                    doc.studio.evaluateNodePreset("noise")
                }
                IconButton(Icons.Spline, Ditto3dStrings.nodeHelixPipe(), size = 24.dp, iconSize = 14.dp) {
                    doc.studio.evaluateNodePreset("helix")
                }
                IconButton(Icons.BoxCollider, Ditto3dStrings.nodeScatterCubes(), size = 24.dp, iconSize = 14.dp) {
                    doc.studio.evaluateNodePreset("scatter")
                }
            }
            MacroMode.Rig -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Icons.Plus, Ditto3dStrings.skelAddBone(), size = 24.dp, iconSize = 14.dp, tint = colors.accent) {
                    doc.studio.addSkeletonBone()
                }
                IconButton(Icons.Link, Ditto3dStrings.skelBindWeights(), size = 24.dp, iconSize = 14.dp) {
                    doc.studio.bindSkinWeights()
                }
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun ModelMacroContent(doc: Ditto3dDocument, modifier: Modifier) {
    Row(modifier) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            SharedViewportArea(doc, showHandles = true, showActionBar = true)
        }
        Separator(vertical = true)
        InspectorContent(doc, Modifier.width(RIGHT_SIDEBAR_WIDTH).fillMaxHeight())
    }
}

@Composable
private fun UvMacroContent(doc: Ditto3dDocument, modifier: Modifier) {
    val colors = LocalColors.current
    Row(modifier) {
        Box(
            modifier = Modifier.weight(1f).fillMaxHeight().background(colors.window),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = doc.uvBitmap
            if (bmp != null) {
                Image(bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(14.dp))
            } else {
                EmptyMessage(Ditto3dStrings.uvEmpty(), Modifier.padding(16.dp))
            }
        }
        Separator(vertical = true)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            SharedViewportArea(doc, showHandles = false, showActionBar = false)
        }
    }
}

@Composable
private fun NodesMacroContent(doc: Ditto3dDocument, modifier: Modifier) {
    val colors = LocalColors.current
    Row(modifier) {
        Box(
            modifier = Modifier.weight(1f).fillMaxHeight().background(colors.window),
            contentAlignment = Alignment.Center,
        ) {
            EmptyMessage(Ditto3dStrings.nodesEmpty(), Modifier.padding(16.dp))
        }
        Separator(vertical = true)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            SharedViewportArea(doc, showHandles = false, showActionBar = false)
        }
    }
}

@Composable
private fun RigMacroContent(doc: Ditto3dDocument, modifier: Modifier) {
    Box(modifier) {
        SharedViewportArea(doc, showHandles = false, showActionBar = false)
    }
}

@Composable
private fun SharedViewportArea(doc: Ditto3dDocument, showHandles: Boolean, showActionBar: Boolean) {
    val prefs = doc.state.viewportPrefs
    val leftDragMode = when {
        doc.state.macroMode != MacroMode.Model -> LeftDragMode.Orbit
        doc.state.toolMode == ModelToolMode.Sculpt || doc.state.toolMode == ModelToolMode.Paint -> LeftDragMode.SculptOrOrbit
        doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face) -> LeftDragMode.BoxSelect
        else -> LeftDragMode.Orbit
    }
    val active = doc.state.activeObject()
    val statsHud = if (active != null) {
        "${NumberFormatter.count(active.vertexCount)} v · " +
            "${NumberFormatter.count(active.triangleCount)} t"
    } else if (doc.state.stats.objectCount > 0) {
        "${NumberFormatter.count(doc.state.stats.totalVertices)} v · " +
            "${NumberFormatter.count(doc.state.stats.totalTriangles)} t"
    } else {
        ""
    }

    Box(Modifier.fillMaxSize()) {
        Ditto3dViewport(
            frameBitmap = doc.frameBitmap,
            camera = doc.state.camera,
            leftDragMode = leftDragMode,
            headsUpText = doc.liveHeadsUp,
            headsUpNote = doc.liveHeadsUpNote,
            announcement = doc.announcement,
            onAnnouncementEnded = { ended -> if (doc.announcement == ended) doc.announcement = null },
            viewportStats = statsHud,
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
                onOrbitStart = doc.interaction.camera::beginOrbit,
                onOrbit = doc.interaction.camera::continueOrbit,
                onPanStart = doc.interaction.camera::beginPan,
                onPan = { dx, dy -> doc.view.updateCamera { it.pan(dx, dy) } },
                onPanPixels = doc.interaction.camera::continuePanPixels,
                onViewDragEnd = doc.interaction.camera::endViewDrag,
                onZoom = { factor -> doc.view.updateCamera { it.zoom(factor) } },
                onZoomAt = doc.interaction.camera::zoomAtCursor,
                onSpaceMouseFly = { motion, seconds, pivot, flight ->
                    doc.view.updateCamera { it.flown(motion, seconds, pivot, flight) }
                },
                findSpaceMousePivot = doc.interaction.camera::spaceMousePivot,
                onLookFrom = { cubeView ->
                    doc.view.updateCamera { it.lookFrom(cubeView.x.toFloat(), cubeView.y.toFloat(), cubeView.z.toFloat()) }
                },
                onSpinQuarter = { quarters -> doc.view.updateCamera { it.spinQuarter(quarters) } },
                onPrimaryPick = doc.interaction::onPrimaryClick,
                onPrimaryPress = doc.interaction::onPrimaryPress,
                onPrimaryDrag = doc.interaction::onPrimaryDrag,
                onPrimaryRelease = { _, _, wasDrag -> doc.interaction.onPrimaryRelease(wasDrag) },
                isPrimaryToolDragActive = doc.interaction::isPrimaryToolDragActive,
                onBoxSelect = { sx, sy, ex, ey, shift, ctrl ->
                    doc.interaction.boxSelect(BoxSelectRect(sx, sy, ex, ey, shift, ctrl))
                },
                onHover = doc.interaction::onHover,
                onHoverExit = doc.interaction::onHoverExit,
                onSecondaryClick = doc.interaction::onSecondaryClick,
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
    MenuItem(Ditto3dStrings.brushSimplify()) { doc.studio.selectBrush(BrushKind.Simplify) },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.modVoxelRemesh()) { doc.actions.applyModifier("voxel") },
    MenuItem(Ditto3dStrings.brushFloodFill()) { doc.actions.dyntopoFloodFill() },
    MenuItem(Ditto3dStrings.toolModeEdit(), shortcut = "Tab") { doc.studio.setToolMode(ModelToolMode.MeshEdit) },
)

private fun paintContextMenu(doc: Ditto3dDocument): List<MenuItem> = listOf(
    MenuItem(Ditto3dStrings.paintAddFill()) { doc.paint.addFillLayer() },
    MenuItem(Ditto3dStrings.paintAddPaint()) { doc.paint.addPaintLayer() },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.paintEditMaterial()) { doc.studio.openActiveMaterialInEditor() },
    MenuItem(Ditto3dStrings.paintExportSmartGroup()) { doc.studio.exportSmartGroupToMaterialEditor() },
    MenuItem(Ditto3dStrings.materialBakeMaps()) { doc.studio.bakeMaterialMaps() },
    MenuItem.SEPARATOR,
) + DittoMatRegistry.library.map { mat ->
    MenuItem("Brush: ${mat.name}") { doc.paint.loadPresetIntoBrush(mat) }
}

private fun meshEditContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    val hasActive = doc.state.activeObject() != null
    val inSubEdit = doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
    return buildList {
        if (hasActive) {
            add(MenuItem(Ditto3dStrings.actionExtrude(), shortcut = doc.shortcutHint(Ditto3dKeys.extrude)) { doc.actions.extrudeActive() })
            add(MenuItem(Ditto3dStrings.actionInset(), shortcut = doc.shortcutHint(Ditto3dKeys.inset)) { doc.actions.insetActive() })
            add(MenuItem(Ditto3dStrings.actionBevel(), shortcut = doc.shortcutHint(Ditto3dKeys.bevel)) { doc.actions.bevelActive() })
            add(
                MenuItem(
                    Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionSubdivide()),
                    shortcut = doc.shortcutHint(Ditto3dKeys.subdivide),
                ) { doc.actions.subdivideActive() },
            )
            add(MenuItem(Ditto3dStrings.actionSmoothSubdivide()) { doc.actions.smoothSubdivideActive() })
            if (inSubEdit) {
                add(MenuItem(Ditto3dStrings.actionDissolve(), shortcut = "Ctrl+X") { doc.actions.dissolveActive() })
                add(MenuItem(Ditto3dStrings.actionSelectAll(), shortcut = "Ctrl+A") { doc.actions.selectAllInContext() })
                add(MenuItem(Ditto3dStrings.actionSelectInvert(), shortcut = "Ctrl+I") { doc.actions.invertSelection() })
                add(MenuItem(Ditto3dStrings.actionSelectMore()) { doc.actions.growSelection() })
                add(MenuItem(Ditto3dStrings.actionSelectLess()) { doc.actions.shrinkSelection() })
            } else {
                add(MenuItem(Ditto3dStrings.actionCopy(), shortcut = "Ctrl+C") { doc.actions.copyActive() })
                add(MenuItem(Ditto3dStrings.actionPaste(), shortcut = "Ctrl+V") { doc.actions.pasteClipboard() })
                add(
                    MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDuplicate()), shortcut = "Ctrl+D") {
                        doc.actions.duplicateActive()
                    },
                )
            }
            add(MenuItem.SEPARATOR)
            add(MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()), shortcut = "Del") { doc.actions.deleteInContext() })
            add(MenuItem.SEPARATOR)
        }
        add(
            MenuItem(
                label = Ditto3dStrings.actionMenuAdd(),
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
}
