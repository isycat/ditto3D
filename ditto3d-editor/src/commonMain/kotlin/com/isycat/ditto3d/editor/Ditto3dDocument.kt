package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.ViewPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.GraphPlace
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.TwoViews
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.DocumentContext
import toolkit.appshell.keys.KeyAction
import toolkit.files.FilePath
import toolkit.ui.Icons
import toolkit.ui.MenuItem

class Ditto3dDocument(context: DocumentContext, initialFile: FilePath, isUntitled: Boolean, titleOverride: String? = null) :
    SceneEditorDocument(context, initialFile, isUntitled, titleOverride) {
    internal val platform = SceneRuntime(this)
    internal val interaction = Ditto3dInteractionController(this)
    internal val paint = Ditto3dPaintController(this)
    internal val uvDrag = UvDrag(this)
    internal val toolPreview = ToolPreview(this)
    internal val rigGesture = RigGestureState()
    val actions = Ditto3dDocumentActions(this)
    val studio = Ditto3dStudioActions(this)
    val hasRenderedFrame get() = platform.hasRenderedFrame
    override val viewportPresentation get() = platform.viewportPresentation
    override val canAutoSave: Boolean get() = !isStrokeActive || crashCopies.isOverdue
    internal val isStrokeActive: Boolean get() = interaction.isInteractiveDragActive || rigGesture.isStrokeActive
    override val primitives get() = platform.primitives
    override val projectLayers: Ditto3dPaintController get() = paint
    override val sceneFiles get() = platform.sceneFiles
    override val raycaster get() = platform.raycaster
    override val meshExporter get() = platform.meshExporter
    override suspend fun exportKernelProject(contents: ProjectContents) = platform.exportProject(contents)
    override suspend fun readUvPreview(meshId: Long) = platform.readUvPreview(meshId)

    /** The result of the operation whose panel is open. */
    internal var liveOperation: LiveOperation? = null
    private var picturesHeld = 0
    private var missedPicture = false

    /** Draws nothing while [change] takes a result back and makes the next, so that what was there before doesn't flash between them. */
    internal suspend fun holdingPicture(change: suspend () -> Unit) {
        picturesHeld++
        try {
            change()
        } finally {
            picturesHeld--
            if (picturesHeld == 0 && missedPicture) {
                missedPicture = false
                requestRender()
            }
        }
    }

    override val dropPatterns: List<String> get() = IMAGE_PATTERNS

    override fun dropped(files: List<FilePath>): Boolean {
        addImages(files)
        return true
    }

    override fun requestFastRender() {
        if (picturesHeld > 0) return run { missedPicture = true }
        platform.requestFastRender()
        toolPreview.viewChanged()
    }
    override fun requestRender() {
        if (picturesHeld > 0) return run { missedPicture = true }
        platform.requestRender()
        toolPreview.refresh()
    }
    override fun clearHoverCursor() = interaction.clearHoverCursor()
    override fun updateBrushCursor(cursor: SculptCursorState?) = platform.updateBrushCursor(cursor)
    override fun syncPaintLayers(create: Boolean) = paint.syncActiveMeshLayers(create)
    override val skeletons get() = platform.skeletons
    private var projectSettings: ProjectSettingsDocument? = null
    internal val projectSettingsTab: ProjectSettingsDocument
        get() = projectSettings ?: ProjectSettingsDocument(this).also { projectSettings = it }

    override fun close() {
        saveQuestion?.answer?.complete(SaveAnswer.Cancel)
        projectSettings?.let(context::close)
        projectLayers.hiddenPaint.close()
        platform.close()
    }

    override val openTools: OpenTools = SceneOpenTools(this)

    init {
        onActiveObjectChange = {
            if (retopoSession.isActive) Ditto3dRetopoTool.end(this)
            if (modelingSession.isPlaced) Ditto3dModelingTool.clearPlaced(this)
            // What was set of a modifier stays, as with Done.
            editTool = null
            activeActionTool = null
            weightTransfer = null
        }
    }

    /** The flat view and the model in UV mode, and the graph and the model in Nodes mode. */
    internal val uvViews = TwoViews("uv")
    internal val nodeViews = TwoViews("nodes")
    internal val nodePlace = GraphPlace()
    internal val brushPresets: Ditto3dBrushPresetStore = Ditto3dBrushPresetStore
    internal var exportDialog: ExportDialogState? by mutableStateOf(null)
    internal var lastExportSettings: ExportDialogState = ExportDialogState()
    internal var addChannelDialogOpen: Boolean by mutableStateOf(false)
    internal var pendingDeleteChannel: String? by mutableStateOf(null)
    internal var saveBrushDialogOpen: Boolean by mutableStateOf(false)

    /** The filter, and the effect of a mask, whose settings are looked at. */
    internal var pickedFilter: PickedEffect? by mutableStateOf(null)
    internal var pickedMaskEffect: PickedEffect? by mutableStateOf(null)

    internal var saveMaterialDialogOpen: Boolean by mutableStateOf(false)
    internal var smartSave: SmartSave? by mutableStateOf(null)
    internal var lookDialogOpen: Boolean by mutableStateOf(false)
    internal var bakeMapsDialogOpen: Boolean by mutableStateOf(false)
    internal var retopoSession: RetopoSessionState by mutableStateOf(RetopoSessionState())
    internal var pickedShapeKey: PickedShapeKey? by mutableStateOf(null)
    internal var modelingSession: ModelingToolSession by mutableStateOf(ModelingToolSession())
    override val nextStep: String?
        get() = if (retopoSession.isActive) Ditto3dStrings.retopoDrawHint() else modelingSession.tool.nextStep()
    internal var productionState: ProductionPanelState by mutableStateOf(ProductionPanelState())
    internal fun addMenuItems(): List<MenuItem> = (addPrimitivesSubmenu(this).children.orEmpty()) + listOf(
        MenuItem.SEPARATOR,
        MenuItem(Ditto3dStrings.organicAddBezier(), icon = Icons.Spline) { Ditto3dOrganicBlocking.addBezierCurve(this) },
        MenuItem(Ditto3dStrings.organicAddNurbs(), icon = Icons.Spline) { Ditto3dOrganicBlocking.addNurbsSurface(this) },
        MenuItem(Ditto3dStrings.organicAddMetaball(), icon = Icons.Orbit) { Ditto3dOrganicBlocking.addMetaballCluster(this) },
        MenuItem.SEPARATOR,
        MenuItem(Ditto3dStrings.actionAddImage(), icon = Ditto3dActionIcons.image) { pickImage() },
        MenuItem(Ditto3dStrings.actionImportMeshFile(), icon = Icons.Directory) { importMeshFile() },
    )

    override fun commands(): List<MenuItem> = listOfNotNull(
        MenuItem(
            label = Ditto3dStrings.actionMenuAdd(),
            icon = Icons.Plus,
            children = addMenuItems(),
        ),
        Ditto3dMeshMenus.selectSubmenu(this),
        meshTopMenu(),
        Ditto3dBooleanMenuOps.booleanMenu(this),
        Ditto3dUvMenus.uvMenu(this),
        MenuItem(
            label = Ditto3dStrings.macroRig(),
            icon = Icons.Animation,
            children = Ditto3dRigMenus.rigMenus(this),
        ),
    ) + documentUtilityMenuItems(this)

    private fun meshTopMenu(): MenuItem? = when {
        state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.Paint -> null
        state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.Sculpt -> Ditto3dSculptMenus.sculptMeshMenu(this)
        else -> MenuItem(
            label = Ditto3dStrings.actionMenuMesh(),
            icon = Ditto3dActionIcons.meshCube,
            children = listOf(
                MenuItem(Ditto3dStrings.actionExtrude(), shortcut = shortcutHint(Ditto3dKeys.extrude)) { actions.extrudeActive() },
                MenuItem(Ditto3dStrings.actionInset(), shortcut = shortcutHint(Ditto3dKeys.inset)) { actions.insetActive() },
                MenuItem(Ditto3dStrings.actionBevel(), shortcut = shortcutHint(Ditto3dKeys.bevel)) { actions.bevelActive() },
                MenuItem(stripMnemonic(Ditto3dStrings.actionSubdivide()), shortcut = shortcutHint(Ditto3dKeys.subdivide)) {
                    actions.subdivideActive()
                },
                MenuItem(Ditto3dStrings.actionSmoothSubdivide()) { actions.smoothSubdivideActive() },
                MenuItem(Ditto3dStrings.actionTrisToQuads(), shortcut = "Alt+J") {
                    Ditto3dMeshDispatcher.runTopologyAction(this, "tris-to-quads")
                },
                MenuItem.SEPARATOR,
                Ditto3dMeshMenus.normalsSubmenu(this),
                Ditto3dMeshMenus.shadingSubmenu(this),
                Ditto3dMeshMenus.vertexSubmenu(this),
                Ditto3dMeshMenus.edgeSubmenu(this),
                Ditto3dMeshMenus.faceSubmenu(this),
                Ditto3dMeshMenus.cleanUpSubmenu(this),
                Ditto3dMeshMenus.meshExtraSubmenu(this),
                MenuItem.SEPARATOR,
                Ditto3dMeshMenus.remeshSubmenu(this),
                Ditto3dMeshMenus.deformSubmenu(this),
                shapeKeysSubmenu(this),
            ),
        )
    }

    override fun perform(command: Command): Boolean = when (command) {
        Command.COPY -> true.also { if (state.macroMode != MacroMode.Uv) actions.copyActive() }
        Command.PASTE -> true.also { if (state.macroMode != MacroMode.Uv) actions.pasteClipboard() }
        Command.DUPLICATE -> true.also { if (state.macroMode != MacroMode.Uv) actions.duplicateActive() }
        Command.DELETE -> true.also { actions.deleteInContext() }
        Command.FRAME -> true.also { view.frameSelection() }
        Command.SELECT_ALL -> true.also { actions.selectAllInContext() }
        else -> false
    }

    override val keyActions: List<KeyAction>
        get() = buildList {
            if (state.macroMode != MacroMode.Uv) {
                add(KeyAction(Ditto3dKeys.toggleEditSculpt) { studio.toggleEditSculptMode() })
            }
            if (state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.MeshEdit) {
                add(KeyAction(Ditto3dKeys.toolMove) { view.setGizmoMode(GizmoMode.Move) })
                add(KeyAction(Ditto3dKeys.toolRotate) { view.setGizmoMode(GizmoMode.Rotate) })
                add(KeyAction(Ditto3dKeys.toolScale) { view.setGizmoMode(GizmoMode.Scale) })
                add(KeyAction(Ditto3dKeys.sculptToggle) { studio.setToolMode(ModelToolMode.Sculpt) })
                add(KeyAction(Ditto3dKeys.paintToggle) { studio.setToolMode(ModelToolMode.Paint) })
                add(KeyAction(Ditto3dKeys.extrude) { actions.extrudeActive() })
                add(KeyAction(Ditto3dKeys.inset) { actions.insetActive() })
                add(KeyAction(Ditto3dKeys.bevel) { actions.bevelActive() })
                add(KeyAction(Ditto3dKeys.dissolve) { actions.dissolveActive() })
                add(KeyAction(Ditto3dKeys.selectInvert) { actions.invertSelection() })
                add(KeyAction(Ditto3dKeys.domainObject) { view.setEditContext(EditContext.Object) })
                add(KeyAction(Ditto3dKeys.domainVertex) { view.setEditContext(EditContext.Vertex) })
                add(KeyAction(Ditto3dKeys.domainEdge) { view.setEditContext(EditContext.Edge) })
                add(KeyAction(Ditto3dKeys.domainFace) { view.setEditContext(EditContext.Face) })
                add(KeyAction(Ditto3dKeys.subdivide) { actions.subdivideActive() })
                add(KeyAction(Ditto3dKeys.smoothSubdivide) { actions.smoothSubdivideActive() })
                add(KeyAction(Ditto3dKeys.openAddMenu) { cursorPopupMenu = addMenuItems() })
                add(
                    KeyAction(Ditto3dKeys.openNormalsMenu) {
                        cursorPopupMenu = Ditto3dMeshMenus.normalsSubmenu(this@Ditto3dDocument).children
                    },
                )
            }
            if (state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.Sculpt) {
                Ditto3dKeys.sculptBrushSlots.forEachIndexed { slot, decl ->
                    add(
                        KeyAction(decl) {
                            Ditto3dPreferencesPages.pinnedSculptBrushes.getOrNull(slot)?.let(studio::selectBrush)
                        },
                    )
                }
            }
            if (state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.Paint) {
                add(KeyAction(Ditto3dKeys.paintToolBrush) { paint.updateBrush { it.copy(tool = PaintToolKind.Brush) } })
                add(KeyAction(Ditto3dKeys.paintToolEraser) { paint.updateBrush { it.copy(tool = PaintToolKind.Eraser) } })
                add(KeyAction(Ditto3dKeys.paintToolSmudge) { paint.updateBrush { it.copy(tool = PaintToolKind.Smudge) } })
                add(KeyAction(Ditto3dKeys.paintToolClone) { paint.updateBrush { it.copy(tool = PaintToolKind.Clone) } })
                add(KeyAction(Ditto3dKeys.paintToolStencil) { paint.updateBrush { it.copy(tool = PaintToolKind.Stencil) } })
                add(KeyAction(Ditto3dKeys.paintToolPolyFill) { paint.updateBrush { it.copy(tool = PaintToolKind.PolygonFill) } })
                add(KeyAction(Ditto3dKeys.paintToolMask) { activateOrTogglePaintMaskTool() })
            }
            add(KeyAction(Ditto3dKeys.frameSelection) { view.frameSelection() })
            add(KeyAction(Ditto3dKeys.toggleWireframe) { view.toggleWireframeOverlay() })
            add(KeyAction(Ditto3dKeys.toggleXRay) { view.toggleXRay() })
            add(KeyAction(Ditto3dKeys.viewFront) { view.snapCamera(ViewPreset.Front) })
            add(KeyAction(Ditto3dKeys.viewRight) { view.snapCamera(ViewPreset.Right) })
            add(KeyAction(Ditto3dKeys.viewTop) { view.snapCamera(ViewPreset.Top) })
            add(KeyAction(Ditto3dKeys.toggleProjection) { view.toggleProjection() })
            add(KeyAction(Ditto3dKeys.selectionBack) { navigation.back() })
            add(KeyAction(Ditto3dKeys.selectionForward) { navigation.forward() })
        }

    @Composable
    override fun Content(modifier: Modifier) {
        Ditto3dTheme {
            Ditto3dWorkspace(doc = this, modifier = modifier)
        }
    }

    companion object {
        fun createEmpty(context: DocumentContext, titleOverride: String? = null) =
            Ditto3dDocument(context, FilePath.of("Untitled.ditto3d"), isUntitled = true, titleOverride = titleOverride)
        fun stripMnemonic(text: String): String = com.isycat.ditto3d.editor.stripMnemonic(text)
    }
}
