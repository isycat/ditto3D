package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto3d.core.ActiveToolKind
import com.isycat.ditto3d.core.ActiveToolState
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.MeasurementResult
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.OrbitStyle
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.ViewPreset
import com.isycat.ditto3d.core.lockedAbout
import com.isycat.ditto3d.core.orbitAbout
import com.isycat.ditto3d.core.zoomToward
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.DittoSceneRig
import com.isycat.ditto3d.kernel.FaceGroupInfo
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.SelectConvertMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.averageIslandsScale
import com.isycat.ditto3d.kernel.convertSelection
import com.isycat.ditto3d.kernel.markSelectedSeams
import com.isycat.ditto3d.kernel.orientSelected
import com.isycat.ditto3d.kernel.projectBox
import com.isycat.ditto3d.kernel.projectCylindrical
import com.isycat.ditto3d.kernel.projectSpherical
import com.isycat.ditto3d.kernel.relaxUvs
import com.isycat.ditto3d.kernel.resetUvs
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.kernel.transformSelectedMat4
import com.isycat.ditto3d.kernel.translateSelected
import com.isycat.ditto3d.kernel.unwrapLscm
import com.isycat.ditto3d.viewport.DirectViewportBridge
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.GizmoRotatePreview
import com.isycat.ditto3d.viewport.GpuViewportThread
import com.isycat.ditto3d.viewport.HeadsUpAnnouncement
import com.isycat.ditto3d.viewport.MeasureOverlayData
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.SymmetryPlaneOverlay
import com.isycat.ditto3d.viewport.UvCanvasRenderer
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import com.isycat.ditto3d.viewport.discoverMaterialSlots
import com.isycat.ditto3d.viewport.toSnapshot
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.launch
import toolkit.appshell.keys.KeyAction
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicLong

data class MaterialLayerItem(
    val id: Int,
    val name: String,
    val kind: String,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val blendMode: Int = 0,
    val channelMask: Int = 0x7F,
    val hasMask: Boolean = false,
)

data class SkeletonBoneItem(val id: Int, val name: String, val parentId: Int, val head: Vec3 = Vec3.ZERO, val tail: Vec3 = Vec3.UNIT_Y)

data class MeasureSessionState(val active: Boolean = false, val featureA: MeasuredFeature? = null, val result: MeasurementResult? = null) {
    fun toOverlayData(): MeasureOverlayData? = when {
        result != null -> MeasureOverlayData(result.lineA, result.lineB)
        featureA != null -> MeasureOverlayData(featureA.anchor, null)
        else -> null
    }
}

data class SubSelectionCounts(val vertices: Int = 0, val edges: Int = 0, val faces: Int = 0)

/**
 * Standard [EditorDocument] backed by a dedicated [JvmSceneActor] (`dittomesh` off-heap scene) and
 * hardware OpenGL 3.3 Core [GpuViewportRenderer].
 */
class Ditto3dDocument(
    internal val context: DocumentContext,
    initialFile: FilePath,
    private val isUntitled: Boolean,
    private val titleOverride: String? = null,
) : EditorDocument,
    CameraDocument {
    internal val actor = JvmSceneActor()
    override val raycaster: SceneRaycaster get() = actor
    override val cameraScope get() = context.scope
    override fun updateCamera(transform: (OrbitCamera) -> OrbitCamera) = view.updateCamera(transform)
    internal val directViewport: DirectViewportBridge = DirectViewportBridge().apply {
        configureDirectGl(actor.nativeLock, ::buildViewportRenderRequest)
    }
    internal val gpuThread = GpuViewportThread(actor.nativeLock, directViewport)
    internal var texturesByMesh: Map<Long, List<PbrTextureSet>> by mutableStateOf(emptyMap())
    var textureRevision: Long by mutableLongStateOf(0L)
        internal set
    internal var materialStack: DittoSceneMaterialStack? = null
    internal val rigsByObjectId: MutableMap<Long, DittoSceneRig> = LinkedHashMap()
    internal var bonesBySkeletonId: Map<Long, List<SkeletonBoneItem>> by mutableStateOf(emptyMap())
    internal val rig: DittoSceneRig?
        get() = Ditto3dHierarchyOps.activeSkeletonId(this)?.let { rigsByObjectId[it] } ?: rigsByObjectId.values.firstOrNull()

    var filePath: FilePath by mutableStateOf(initialFile)
        internal set

    override var state: SceneDocumentState by mutableStateOf(SceneDocumentState())
        internal set

    override var camera: OrbitCamera by mutableStateOf(OrbitCamera())
        internal set

    var frameBitmap: ImageBitmap? by mutableStateOf(null)
        internal set

    val hasRenderedFrame: Boolean get() = directViewport.hasFrame || frameBitmap != null

    @Volatile
    internal var directMeshInputs: List<RenderMeshInput> = emptyList()

    var uvBitmap: ImageBitmap? by mutableStateOf(null)
        internal set

    var uvOverlaySnapshot: UvOverlaySnapshot? by mutableStateOf(null)
        internal set

    var channelSolo: PbrChannelSolo by mutableStateOf(PbrChannelSolo.Lit)
        internal set

    var activeBrush: BrushKind by mutableStateOf(BrushKind.Draw)
        internal set

    var activeActionTool: ActiveActionTool? by mutableStateOf(null)
        internal set

    internal val objectModifiers = androidx.compose.runtime.mutableStateMapOf<Long, List<ObjectModifierItem>>()
    internal var nextModifierUid = 1L

    var materialLayers: List<MaterialLayerItem> by mutableStateOf(emptyList())
        internal set

    var activePaintLayerId: Int? by mutableStateOf(null)
        internal set

    val skeletonBones: List<SkeletonBoneItem>
        get() = Ditto3dHierarchyOps.activeSkeletonId(this)?.let { bonesBySkeletonId[it] }.orEmpty()

    internal var rigSubMode: RigSubMode by mutableStateOf(RigSubMode.Skeleton)
    internal var selectedBoneIndex: Int by mutableIntStateOf(0)
    internal var weightBrush: WeightBrushState by mutableStateOf(WeightBrushState())

    var measureSession: MeasureSessionState by mutableStateOf(MeasureSessionState())
        internal set

    var sculptLayers: List<SculptLayerItem> by mutableStateOf(emptyList())
        internal set

    var faceGroups: List<FaceGroupInfo> by mutableStateOf(emptyList())
        internal set

    var subSelectionCounts: SubSelectionCounts by mutableStateOf(SubSelectionCounts())
        internal set

    var subSelectionCentroid: Vec3? by mutableStateOf(null)
        internal set

    var liveGizmoOrigin: Vec3? by mutableStateOf(null)
        internal set

    var gizmoRotatePreview: GizmoRotatePreview? by mutableStateOf(null)
        internal set

    val faceGroupNames: MutableMap<Pair<Long, Int>, String> = mutableStateMapOf()

    var paintStrokeCount: Int by mutableIntStateOf(0)
        internal set

    var texture2dViewMode: Texture2dViewMode by mutableStateOf(Texture2dViewMode.Hidden)
        internal set

    internal val brushPresets: Ditto3dBrushPresetStore = Ditto3dBrushPresetStore()
    var activeBrushPresetName: String? by mutableStateOf("Soft Round")
        internal set

    internal var projectSettingsDialog: ProjectSettingsDialogState? by mutableStateOf(null)
    internal var addChannelDialogOpen: Boolean by mutableStateOf(false)
    internal var pendingDeleteChannel: String? by mutableStateOf(null)
    internal var saveBrushDialogOpen: Boolean by mutableStateOf(false)
    internal var transformDialog: Ditto3dTransformDialog? by mutableStateOf(null)
    internal val openFloatyPanes = mutableStateListOf<String>()

    var liveHeadsUp: String by mutableStateOf("")
        internal set

    var liveHeadsUpNote: String? by mutableStateOf(null)
        internal set

    var announcement: HeadsUpAnnouncement? by mutableStateOf(null)
        internal set

    @Volatile
    private var sculptCursorBacking: SculptCursorState? = null

    var sculptCursor: SculptCursorState?
        get() = sculptCursorBacking
        internal set(value) {
            sculptCursorBacking = value
            directViewport.updateBrushCursor(value)
        }

    var gizmoLitPart: GizmoPartId? by mutableStateOf(null)
        internal set

    internal val hoverTicket: AtomicLong = AtomicLong(0L)
    internal var clipboardIds: List<Long> = emptyList()
    private var announcementSerial: Long = 0L
    private var viewportWidthPx: Int = DEFAULT_VIEWPORT_W
    private var viewportHeightPx: Int = DEFAULT_VIEWPORT_H

    internal val paint: Ditto3dPaintController = Ditto3dPaintController(this)
    internal val interaction: Ditto3dInteractionController = Ditto3dInteractionController(this)
    internal val navigation: Ditto3dNavigationHistory = Ditto3dNavigationHistory(this)
    val actions: Ditto3dDocumentActions = Ditto3dDocumentActions(this)
    val view: Ditto3dViewActions = Ditto3dViewActions(this)
    val studio: Ditto3dStudioActions = Ditto3dStudioActions(this)

    override fun viewportWidthPx(): Int = viewportWidthPx
    override fun viewportHeightPx(): Int = viewportHeightPx
    override fun viewportAspect(): Float = viewportWidthPx.toFloat() / viewportHeightPx.toFloat().coerceAtLeast(1f)

    internal fun onViewportResize(w: Int, h: Int) {
        if (w != viewportWidthPx || h != viewportHeightPx) {
            viewportWidthPx = w
            viewportHeightPx = h
            requestFastRender()
        }
    }

    internal fun activeGizmoOrigin(): Vec3? {
        if (state.macroMode != MacroMode.Model || state.toolMode != ModelToolMode.MeshEdit || state.gizmoMode == GizmoMode.Select) {
            return null
        }
        val subCent = subSelectionCentroid?.takeIf { state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face) }
        val selected = state.selectedIds.mapNotNull { state.objectById(it) }
        val fallback = if (selected.isEmpty()) {
            state.activeObject()?.bounds?.center
        } else {
            val n = selected.size.toFloat()
            Vec3(
                selected.sumOf { it.bounds.center.x.toDouble() }.toFloat() / n,
                selected.sumOf { it.bounds.center.y.toDouble() }.toFloat() / n,
                selected.sumOf { it.bounds.center.z.toDouble() }.toFloat() / n,
            )
        }
        return liveGizmoOrigin ?: subCent ?: fallback
    }

    fun announce(text: String) {
        if (text.isBlank()) return
        announcementSerial++
        announcement = HeadsUpAnnouncement(text, announcementSerial)
    }

    override val file: FilePath get() = filePath
    override val untitled: Boolean get() = isUntitled
    override val title: String
        get() = titleOverride ?: if (isUntitled) Ditto3dStrings.untitledScene() else filePath.nameWithoutExtension
    override val icon: ImageVector get() = Ditto3dActionIcons.brandMark
    private var undoRevision by mutableIntStateOf(0)
    override val undo: UndoStack = UndoStack().apply { onChange = { undoRevision++ } }
    override val dirty: Boolean get() = undoRevision >= 0 && undo.isDirty

    override fun snapshot(): DocumentSnapshot? {
        val primaryId = state.activeObjectId ?: state.order.firstOrNull() ?: return null
        return object : DocumentSnapshot {
            override suspend fun write(files: FileStore, file: FilePath) {
                val bytes = if (file.extension.equals("ditto3d", ignoreCase = true)) {
                    actor.runOnKernel { scene -> scene.interchange.exportD3d(rig) }
                } else {
                    actor.exportMesh(primaryId, MeshExportFormat.fromExtension(file.extension))
                }
                files.write(file, bytes)
            }

            override fun savedAs(file: FilePath) {
                filePath = file
                undo.markSaved()
            }
        }
    }

    fun loadInitialPrimitive(kind: String = "cube") = actions.loadInitialPrimitive(kind)

    fun updateBrushPrefs(transform: (BrushPreferencesState) -> BrushPreferencesState) {
        state = state.copy(brushPrefs = transform(state.brushPrefs))
        sculptCursor = sculptCursor?.copy(radius = state.brushPrefs.radius)
    }

    suspend fun loadBytesSync(extension: String, name: String, bytes: ByteArray, sourcePath: Path? = null) {
        liveHeadsUp = Ditto3dStrings.statusLoading()
        val ext = extension.lowercase().trimStart('.')
        val importedPairs = actor.runOnKernel { scene ->
            importBytesOnKernel(actor, scene, KernelImportSpec(ext, name, bytes, sourcePath))
        }
        var nextState = state
        for ((obj, materialNames) in importedPairs) {
            val slotTextures = sourcePath?.let { PbrTextureSet.discoverMaterialSlots(it, materialNames) }.orEmpty()
            if (slotTextures.isNotEmpty()) {
                texturesByMesh = texturesByMesh + (obj.id to slotTextures)
            }
            nextState = nextState.withAddedObject(obj, select = false)
        }
        if (importedPairs.isNotEmpty()) {
            val allImportedIds = importedPairs.mapTo(LinkedHashSet()) { it.first.id }
            nextState = nextState.withSelection(allImportedIds, activeId = importedPairs.first().first.id)
        }
        val frameTarget = unionImportedBounds(importedPairs.map { it.first.bounds })
        if (frameTarget != null) {
            val framed = camera.frameBounds(frameTarget)
            camera = framed
            nextState = adaptImportBrushScale(nextState.copy(camera = framed), frameTarget)
        }
        state = nextState
        liveHeadsUp = ""
        if (state.toolMode == ModelToolMode.Paint) {
            paint.syncActiveMeshLayers()
        }
        requestRender()
        studio.refreshUvPreview()
    }

    fun requestRender() {
        val ticket = actor.nextRevision()
        val snapshotState = state
        val texMap = texturesByMesh
        val inSubEdit = snapshotState.macroMode == MacroMode.Uv || (
            snapshotState.toolMode == ModelToolMode.MeshEdit &&
                snapshotState.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
            )
        context.scope.launch {
            val synced = actor.runLatest(ticket) { scene ->
                syncRenderMeshInputs(scene, snapshotState, texMap, inSubEdit)
            } ?: return@launch
            subSelectionCounts = if (inSubEdit) synced.subCounts else SubSelectionCounts()
            subSelectionCentroid = if (inSubEdit) synced.subCentroid else null
            val latestTexMap = texturesByMesh
            directMeshInputs = synced.meshes.map { input ->
                val latest = latestTexMap[input.id]
                if (!latest.isNullOrEmpty() && input.materialTextures.isEmpty()) input.copy(materialTextures = latest) else input
            }
            submitGpuFrame(asyncPbo = false)
        }
    }

    // Clean reactive domain submenus â€” no duplicate mode menus (Remesh/Deform live under Mesh; Sculpt Mask lives in Sculpt context).
    override fun commands(): List<MenuItem> = listOf(
        MenuItem(
            label = Ditto3dStrings.actionMenuAdd(),
            icon = Icons.Plus,
            children = (addPrimitivesSubmenu(this).children.orEmpty()) + listOf(
                MenuItem.SEPARATOR,
                MenuItem("Import File (glTF, USD, FBX, OBJ, 3MF, STL)...", icon = Icons.Directory) { actions.importMeshFile() },
            ),
        ),
        Ditto3dBlenderMenus.selectSubmenu(this),
        Ditto3dBooleanMenuOps.booleanMenu(this),
        MenuItem(
            label = Ditto3dStrings.actionMenuMesh(),
            icon = Icons.Tools,
            children = listOf(
                MenuItem(Ditto3dStrings.actionExtrude(), shortcut = shortcutHint(Ditto3dKeys.extrude)) { actions.extrudeActive() },
                MenuItem(Ditto3dStrings.actionInset(), shortcut = shortcutHint(Ditto3dKeys.inset)) { actions.insetActive() },
                MenuItem(Ditto3dStrings.actionBevel(), shortcut = shortcutHint(Ditto3dKeys.bevel)) { actions.bevelActive() },
                MenuItem(stripMnemonic(Ditto3dStrings.actionSubdivide()), shortcut = shortcutHint(Ditto3dKeys.subdivide)) {
                    actions.subdivideActive()
                },
                MenuItem(Ditto3dStrings.actionSmoothSubdivide()) { actions.smoothSubdivideActive() },
                MenuItem(Ditto3dStrings.actionTrisToQuads(), shortcut = "Alt+J") {
                    Ditto3dBlenderDispatcher.runTopologyAction(this, "tris-to-quads")
                },
                MenuItem.SEPARATOR,
                Ditto3dBlenderMenus.normalsSubmenu(this),
                Ditto3dBlenderMenus.shadingSubmenu(this),
                Ditto3dBlenderMenus.vertexSubmenu(this),
                Ditto3dBlenderMenus.edgeSubmenu(this),
                Ditto3dBlenderMenus.faceSubmenu(this),
                Ditto3dBlenderMenus.cleanUpSubmenu(this),
                Ditto3dBlenderMenus.meshExtraSubmenu(this),
                MenuItem.SEPARATOR,
                Ditto3dBlenderMenus.remeshSubmenu(this),
                Ditto3dBlenderMenus.deformSubmenu(this),
            ),
        ),
        Ditto3dModeMenus.uvMenu(this),
        MenuItem(
            label = Ditto3dStrings.macroRig(),
            icon = Icons.Animation,
            children = Ditto3dModeMenus.rigMenus(this),
        ),
    ) + documentUtilityMenuItems(this)

    override fun perform(command: Command): Boolean = when (command) {
        Command.COPY -> true.also { actions.copyActive() }
        Command.PASTE -> true.also { actions.pasteClipboard() }
        Command.DUPLICATE -> true.also { actions.duplicateActive() }
        Command.DELETE -> true.also { actions.deleteInContext() }
        Command.FRAME -> true.also { view.frameSelection() }
        Command.SELECT_ALL -> true.also { actions.selectAllInContext() }
        else -> false
    }

    override val keyActions: List<KeyAction>
        get() = listOf(
            KeyAction(Ditto3dKeys.toggleEditSculpt) { studio.toggleEditSculptMode() },
            KeyAction(Ditto3dKeys.toolMove) { view.setGizmoMode(GizmoMode.Move) },
            KeyAction(Ditto3dKeys.toolRotate) { view.setGizmoMode(GizmoMode.Rotate) },
            KeyAction(Ditto3dKeys.toolScale) { view.setGizmoMode(GizmoMode.Scale) },
            KeyAction(Ditto3dKeys.sculptToggle) {
                if (state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.Paint) {
                    paint.updateBrush { it.copy(tool = com.isycat.ditto3d.core.PaintToolKind.Brush) }
                } else {
                    studio.setToolMode(ModelToolMode.Sculpt)
                }
            },
            KeyAction(Ditto3dKeys.paintToggle) { studio.setToolMode(ModelToolMode.Paint) },
            KeyAction(Ditto3dKeys.extrude) {
                if (state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.Paint) {
                    paint.updateBrush { it.copy(tool = com.isycat.ditto3d.core.PaintToolKind.Eraser) }
                } else {
                    actions.extrudeActive()
                }
            },
            KeyAction(Ditto3dKeys.inset) { actions.insetActive() },
            KeyAction(Ditto3dKeys.bevel) { actions.bevelActive() },
            KeyAction(Ditto3dKeys.dissolve) { actions.dissolveActive() },
            KeyAction(Ditto3dKeys.selectInvert) { actions.invertSelection() },
            KeyAction(Ditto3dKeys.domainObject) { view.setEditContext(EditContext.Object) },
            KeyAction(Ditto3dKeys.domainVertex) { view.setEditContext(EditContext.Vertex) },
            KeyAction(Ditto3dKeys.domainEdge) { view.setEditContext(EditContext.Edge) },
            KeyAction(Ditto3dKeys.domainFace) { view.setEditContext(EditContext.Face) },
            KeyAction(Ditto3dKeys.subdivide) { actions.subdivideActive() },
            KeyAction(Ditto3dKeys.smoothSubdivide) { actions.smoothSubdivideActive() },
            KeyAction(Ditto3dKeys.frameSelection) { view.frameSelection() },
            KeyAction(Ditto3dKeys.toggleWireframe) { view.toggleWireframeOverlay() },
            KeyAction(Ditto3dKeys.toggleXRay) { view.toggleXRay() },
            KeyAction(Ditto3dKeys.viewFront) { view.snapCamera(ViewPreset.Front) },
            KeyAction(Ditto3dKeys.viewRight) { view.snapCamera(ViewPreset.Right) },
            KeyAction(Ditto3dKeys.viewTop) { view.snapCamera(ViewPreset.Top) },
            KeyAction(Ditto3dKeys.toggleProjection) { view.toggleProjection() },
            KeyAction(Ditto3dKeys.selectionBack) { navigation.back() },
            KeyAction(Ditto3dKeys.selectionForward) { navigation.forward() },
        )

    @Composable
    override fun Content(modifier: Modifier) {
        Ditto3dTheme {
            Ditto3dWorkspace(doc = this, modifier = modifier)
        }
    }

    override fun close() {
        runCatching { gpuThread.close() }
        actor.nativeLock.lock()
        try {
            paint.closeAll()
            materialStack?.close()
            rig?.close()
        } finally {
            actor.nativeLock.unlock()
        }
        actor.close()
    }

    companion object {
        private const val DEFAULT_VIEWPORT_W = 960
        private const val DEFAULT_VIEWPORT_H = 600

        fun stripMnemonic(text: String): String = text.replace("&", "")

        fun createEmpty(context: DocumentContext, titleOverride: String? = null): Ditto3dDocument = Ditto3dDocument(
            context = context,
            initialFile = FilePath.of("Untitled.ditto3d"),
            isUntitled = true,
            titleOverride = titleOverride,
        )
    }
}

class Ditto3dDocumentActions internal constructor(internal val doc: Ditto3dDocument) {
    fun loadInitialPrimitive(kind: String = "cube") {
        doc.context.scope.launch {
            val info = createPrimitiveInfo(kind, primitiveDisplayName(kind))
            val framed = doc.camera.frameBounds(info.bounds)
            doc.camera = framed
            doc.state = doc.state.withAddedObject(info, select = true).copy(camera = framed)
            doc.navigation.recordCurrent()
            doc.requestRender()
            doc.studio.refreshUvPreview()
        }
    }

    fun addPrimitive(kind: String) {
        doc.context.scope.launch {
            val label = "${primitiveDisplayName(kind)} ${doc.state.stats.objectCount + 1}"
            val info = createPrimitiveInfo(kind, label)
            doc.undo.perform(
                object : Edit {
                    override val name: String = "Add ${info.name}"
                    override fun apply() {
                        doc.state = doc.state.withAddedObject(info, select = true)
                        doc.requestRender()
                        doc.studio.refreshUvPreview()
                    }

                    override fun revert() {
                        doc.state = doc.state.withRemovedObject(info.id)
                        doc.requestRender()
                    }
                },
            )
            doc.announce("Add ${info.name}")
        }
    }

    fun ingestCadTessellation(input: CadTessellationInput) {
        doc.context.scope.launch {
            val info = doc.actor.runOnKernel { scene ->
                val id = scene.primitives.ingestCadTessellation(
                    input.bodyId,
                    input.positionsXyz,
                    input.normalsXyz,
                    input.triIndices,
                    input.triCadFaceIds,
                )
                val summary = doc.actor.summarizeSync(scene, id)
                SceneObjectInfo(
                    id = id,
                    name = input.name,
                    location = summary.bounds.center,
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
            val framed = doc.camera.frameBounds(info.bounds)
            doc.camera = framed
            doc.state = doc.state.withAddedObject(info, select = true).copy(camera = framed)
            doc.requestRender()
        }
    }

    fun selectObject(id: Long, additive: Boolean = false) {
        val prev = doc.state.selectedIds
        val next = if (additive) prev + id else setOf(id)
        doc.state = doc.state.withSelection(next, activeId = id)
        doc.clearSubSelectionsForRemoved(prev - next)
        doc.navigation.recordCurrent()
        Ditto3dFaceGroupActions.refresh(doc)
        if (doc.state.toolMode == ModelToolMode.Paint) {
            doc.paint.syncActiveMeshLayers()
        }
        doc.requestRender()
        doc.studio.refreshUvPreview()
    }

    fun toggleVisibility(id: Long) {
        val obj = doc.state.objectById(id) ?: return
        val nextVisible = !obj.visible
        doc.state = doc.state.withUpdatedObject(id) { it.copy(visible = nextVisible) }
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                if (obj.isMesh) scene.setVisible(id, nextVisible)
            }
            doc.requestRender()
        }
    }

    fun toggleLock(id: Long) {
        doc.state = doc.state.withUpdatedObject(id) { it.copy(locked = !it.locked) }
    }

    fun translateActiveTo(targetX: Float, targetY: Float, targetZ: Float) {
        val obj = doc.state.activeObject() ?: return
        val dx = targetX - obj.location.x
        val dy = targetY - obj.location.y
        val dz = targetZ - obj.location.z
        if (kotlin.math.abs(dx) < MOVE_EPS && kotlin.math.abs(dy) < MOVE_EPS && kotlin.math.abs(dz) < MOVE_EPS) return
        val id = obj.id
        doc.context.scope.launch {
            val mat = translationMat4(dx, dy, dz)
            val summary = doc.actor.runOnKernel { scene ->
                scene.edit.clearSelection(id, SelectionDomain.Vertex)
                scene.edit.clearSelection(id, SelectionDomain.Edge)
                scene.edit.clearSelection(id, SelectionDomain.Face)
                scene.edit.transformSelectedMat4(id, mat)
                doc.actor.summarizeSync(scene, id)
            }
            applySummary(id, "Move", summary, announceOp = false)
            recordKernelUndo("Move", id)
        }
    }

    internal fun runMeshModifier(label: String, op: (com.isycat.ditto3d.kernel.DittoScene, Long) -> Any) {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val summary = doc.actor.runOnKernel { scene ->
                op(scene, id)
                doc.actor.summarizeSync(scene, id)
            }
            applySummary(id, label, summary, announceOp = true)
            recordKernelUndo(label, id)
        }
    }

    fun duplicateActive() {
        val id = doc.state.activeObjectId ?: return
        val src = doc.state.objectById(id) ?: return
        doc.context.scope.launch {
            val copyInfo = doc.actor.runOnKernel { scene ->
                val newId = scene.duplicateMesh(id)
                val summary = doc.actor.summarizeSync(scene, newId)
                src.copy(
                    id = newId,
                    name = "${src.name} Copy",
                    location = summary.bounds.center,
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
            doc.undo.perform(
                object : Edit {
                    override val name: String = "Duplicate ${src.name}"
                    override fun apply() {
                        doc.state = doc.state.withAddedObject(copyInfo, select = true)
                        doc.requestRender()
                    }

                    override fun revert() {
                        doc.state = doc.state.withRemovedObject(copyInfo.id)
                        doc.requestRender()
                    }
                },
            )
            doc.announce("Duplicate ${src.name}")
        }
    }

    fun deleteActive() {
        val id = doc.state.activeObjectId ?: return
        val existing = doc.state.objectById(id) ?: return
        doc.undo.perform(
            object : Edit {
                override val name: String = "Delete ${existing.name}"
                override fun apply() {
                    doc.state = doc.state.withRemovedObject(id)
                    doc.context.scope.launch {
                        if (existing.isMesh) {
                            doc.actor.runOnKernel { it.setVisible(id, false) }
                        }
                        doc.requestRender()
                    }
                }

                override fun revert() {
                    doc.state = doc.state.withAddedObject(existing, select = true)
                    doc.context.scope.launch {
                        if (existing.isMesh) {
                            doc.actor.runOnKernel { it.setVisible(id, existing.visible) }
                        }
                        doc.requestRender()
                    }
                }
            },
        )
        doc.announce("Delete ${existing.name}")
    }

    private suspend fun createPrimitiveInfo(kind: String, name: String): SceneObjectInfo = doc.actor.runOnKernel { scene ->
        val id = when (kind) {
            "quadsphere" -> scene.primitives.createCube(size = 2.0f).also { cubeId ->
                scene.edit.subdivideCatmullClark(cubeId, levels = QUAD_SPHERE_LEVELS)
            }
            "sphere" -> scene.primitives.createUvSphere()
            "icosphere" -> scene.primitives.createIcosphere(radius = 1.2f, subdivisions = 4)
            "cylinder" -> scene.primitives.createCylinder()
            "torus" -> scene.primitives.createTorus()
            "grid" -> scene.primitives.createSculptGrid()
            else -> scene.primitives.createCube()
        }
        val initial = doc.actor.summarizeSync(scene, id)
        // Rest primitives cleanly on top of the studio ground plane (y = 0) instead of sinking halfway under it.
        if (kind != "grid" && initial.bounds.min.y < 0f) {
            scene.setMode(id, MeshMode.Edit)
            scene.edit.selectAll(id, SelectionDomain.Vertex)
            scene.edit.translateSelected(id, 0f, -initial.bounds.min.y, 0f)
            scene.edit.clearSelection(id, SelectionDomain.Vertex)
            scene.setMode(id, MeshMode.Object)
        }
        val summary = doc.actor.summarizeSync(scene, id)
        SceneObjectInfo(
            id = id,
            name = name,
            location = summary.bounds.center,
            vertexCount = summary.vertexCount,
            triangleCount = summary.triangleCount,
            edgeCount = summary.edgeCount,
            bounds = summary.bounds,
        )
    }

    private fun primitiveDisplayName(kind: String): String = when (kind) {
        "quadsphere" -> "Quad Sphere"
        else -> kind.replaceFirstChar { it.uppercase() }
    }

    private companion object {
        const val MOVE_EPS = 1e-5f
        const val QUAD_SPHERE_LEVELS = 4
    }
}

class Ditto3dViewActions internal constructor(internal val doc: Ditto3dDocument) {
    fun setGizmoMode(mode: GizmoMode) {
        doc.interaction.clearHoverCursor()
        doc.state = doc.state.copy(
            macroMode = MacroMode.Model,
            toolMode = ModelToolMode.MeshEdit,
            gizmoMode = mode,
            activeTool = ActiveToolState(),
        )
        doc.requestRender()
    }

    fun setEditContext(ctx: EditContext) {
        val prevCtx = doc.state.editContext
        doc.interaction.clearSubPickAnchor()
        doc.state = doc.state.copy(editContext = ctx)
        doc.navigation.recordCurrent()
        val ids = doc.state.selectedIds.ifEmpty { listOfNotNull(doc.state.activeObjectId) }
        if (ids.isNotEmpty()) {
            val prevDomain = domainOrNull(prevCtx)
            val nextDomain = domainOrNull(ctx)
            doc.context.scope.launch {
                doc.actor.runOnKernel { scene ->
                    val meshMode = if (nextDomain != null) MeshMode.Edit else MeshMode.Object
                    for (id in ids) {
                        scene.setMode(id, meshMode)
                        if (prevDomain != null && nextDomain != null && prevDomain != nextDomain) {
                            scene.edit.convertSelection(id, prevDomain, nextDomain, SelectConvertMode.Contract)
                            for (d in SelectionDomain.entries) {
                                if (d != nextDomain) scene.edit.clearSelection(id, d)
                            }
                        }
                    }
                }
                if (doc.state.macroMode == MacroMode.Uv) doc.studio.refreshUvPreview()
                doc.requestRender()
            }
        }
    }

    private fun domainOrNull(ctx: EditContext): SelectionDomain? = when (ctx) {
        EditContext.Vertex -> SelectionDomain.Vertex
        EditContext.Edge -> SelectionDomain.Edge
        EditContext.Face -> SelectionDomain.Face
        else -> null
    }

    fun setProjection(mode: ProjectionMode) {
        val nextCam = doc.camera.copy(projection = mode)
        doc.camera = nextCam
        doc.state = doc.state.copy(
            camera = nextCam,
            viewportPrefs = doc.state.viewportPrefs.copy(projection = mode),
        )
        doc.requestFastRender()
    }

    fun setOrbitStyle(style: OrbitStyle) {
        doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(orbitStyle = style))
    }

    fun updateShading(shading: ShadingMode) {
        val next = doc.state.viewportPrefs.withShadingFor(doc.state.macroMode, doc.state.toolMode, shading)
        doc.state = doc.state.copy(viewportPrefs = next)
        doc.requestRender()
    }

    fun setChannelSolo(solo: PbrChannelSolo) {
        doc.channelSolo = solo
        doc.requestFastRender()
    }

    fun toggleGrid() {
        val next = doc.state.viewportPrefs.withGridToggled(doc.state.macroMode, doc.state.toolMode)
        doc.state = doc.state.copy(viewportPrefs = next)
        doc.requestFastRender()
    }

    fun toggleWireframeOverlay() {
        doc.state = doc.state.copy(
            viewportPrefs = doc.state.viewportPrefs.copy(showWireframeOverlay = !doc.state.viewportPrefs.showWireframeOverlay),
        )
        doc.requestRender()
    }

    fun frameSelection() {
        val targetBounds = doc.state.activeObject()?.bounds
            ?: doc.state.order.firstOrNull()?.let { doc.state.objectById(it)?.bounds }
            ?: return
        val nextCam = doc.camera.frameBounds(targetBounds)
        doc.camera = nextCam
        doc.state = doc.state.copy(camera = nextCam)
        doc.requestFastRender()
    }

    fun updateCamera(transform: (OrbitCamera) -> OrbitCamera) {
        // Update isolated camera state only so orbiting/panning/zooming never recomposes Inspector/Hierarchy/ActionBar.
        doc.camera = transform(doc.camera)
        doc.requestFastRender()
    }
}

/**
 * Ultra-fast render trigger for camera orbit/pan/zoom, brush ring hover, and uniform changes:
 * skips `ditto3d-kernel` completely and submits directly to the dedicated `ditto3d-gpu` thread
 * with latest-frame coalescing and double-buffered async PBO transfer.
 */
fun Ditto3dDocument.requestFastRender() {
    if (directMeshInputs.isNotEmpty()) {
        submitGpuFrame(asyncPbo = true)
        return
    }
    requestRender()
}

internal fun Ditto3dDocument.buildViewportRenderRequest(w: Int, h: Int): ViewportRenderRequest {
    val snap = state
    val inUvMode = snap.macroMode == MacroMode.Uv
    val inSubEdit = inUvMode || (
        snap.toolMode == ModelToolMode.MeshEdit &&
            snap.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
        )
    val uvEditCtx = snap.editContext.takeIf { it in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face) } ?: EditContext.Face
    val effectiveEditCtx = if (inUvMode) uvEditCtx else snap.editContext
    val showMaterialBumps = true
    val activeSym = when (snap.toolMode) {
        ModelToolMode.Sculpt -> snap.brushPrefs.effectiveSymmetry(snap.sceneSymmetry)
        ModelToolMode.Paint -> snap.paintBrush.effectiveSymmetry(snap.sceneSymmetry)
        ModelToolMode.MeshEdit -> snap.sceneSymmetry
    }
    val symExtent = (snap.activeObject()?.bounds?.radius ?: 1.2f).coerceIn(0.6f, 8f) * 1.35f
    val symOverlay = if (snap.macroMode == MacroMode.Model && activeSym.showPlane && activeSym.anyActive) {
        SymmetryPlaneOverlay(
            kind = activeSym.kind,
            mirrorX = activeSym.mirrorX,
            mirrorY = activeSym.mirrorY,
            mirrorZ = activeSym.mirrorZ,
            radialCount = activeSym.radialCount,
            radialAxis = activeSym.radialAxis,
            origin = activeSym.origin,
            extent = symExtent,
            showPlane = true,
        )
    } else {
        null
    }
    return ViewportRenderRequest(
        width = w,
        height = h,
        camera = camera,
        meshes = directMeshInputs,
        shading = snap.viewportPrefs.shadingFor(snap.macroMode, snap.toolMode),
        showGrid = snap.viewportPrefs.showGridFor(snap.macroMode, snap.toolMode),
        showWireframeOverlay = snap.viewportPrefs.showWireframeOverlay || inSubEdit,
        editContext = effectiveEditCtx,
        inSubEdit = inSubEdit,
        channelSolo = channelSolo,
        sculptCursor = null,
        symmetryOverlay = symOverlay,
        showMaterialBumps = showMaterialBumps,
        bloom = snap.viewportPrefs.bloom,
        elevateSelected = shouldElevateSelected(snap),
        constructionOverlays = Ditto3dConstructionOps.collectOverlays(snap),
        boneSegments = Ditto3dHierarchyOps.collectBoneOverlays(this),
        measureOverlay = measureSession.toOverlayData(),
    )
}

internal fun Ditto3dDocument.submitGpuFrame(asyncPbo: Boolean) {
    if (directViewport.isDirectGlAvailable()) {
        directViewport.invalidateScene()
        return
    }
    directViewport.bumpSceneVersion()
    gpuThread.submit(asyncPbo = asyncPbo) {
        buildViewportRenderRequest(viewportWidthPx(), viewportHeightPx())
    }
}

fun Ditto3dViewActions.toggleXRay() {
    val cur = doc.state.viewportPrefs.shadingFor(doc.state.macroMode, doc.state.toolMode)
    val fallback = when {
        doc.state.macroMode != MacroMode.Model -> ShadingMode.StudioPbr
        doc.state.toolMode == ModelToolMode.MeshEdit -> ShadingMode.SolidSimple
        doc.state.toolMode == ModelToolMode.Sculpt -> ShadingMode.SculptClay
        else -> ShadingMode.StudioPbr
    }
    val next = if (cur == ShadingMode.XRay) fallback else ShadingMode.XRay
    updateShading(next)
}

fun Ditto3dViewActions.toggleProjection() {
    val next = if (doc.camera.isOrthographic) ProjectionMode.Perspective else ProjectionMode.Orthographic
    setProjection(next)
}

fun Ditto3dViewActions.toggleOrthoWhenFaceOn() {
    val next = !doc.state.viewportPrefs.orthoWhenFaceOn
    val nextCam = doc.camera.copy(orthoWhenFaceOn = next)
    doc.camera = nextCam
    doc.state = doc.state.copy(
        camera = nextCam,
        viewportPrefs = doc.state.viewportPrefs.copy(orthoWhenFaceOn = next),
    )
    doc.requestRender()
}

fun Ditto3dViewActions.setOrbitAbout(about: OrbitAbout) {
    doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(orbitAbout = about))
}

fun Ditto3dViewActions.orbitWithPrefs(deltaYawRad: Float, deltaPitchRad: Float) {
    val pivot = when (doc.state.viewportPrefs.orbitAbout) {
        OrbitAbout.Selection -> doc.state.activeObject()?.bounds?.center ?: doc.camera.target
        OrbitAbout.Cursor -> doc.sculptCursor?.center ?: doc.state.activeObject()?.bounds?.center ?: doc.camera.target
        OrbitAbout.View -> doc.camera.target
    }
    updateCamera { cam ->
        cam.orbitAbout(pivot, deltaYawRad, deltaPitchRad).lockedAbout(pivot)
    }
}

fun Ditto3dViewActions.zoomAt(factor: Float, normX: Float, normY: Float) {
    val aspect = doc.viewportAspect()
    val under = doc.sculptCursor?.center
    updateCamera { it.zoomToward(factor, normX, normY, aspect, under) }
}

fun Ditto3dViewActions.snapCamera(preset: ViewPreset) {
    val nextCam = doc.camera.snapTo(preset)
    doc.camera = nextCam
    doc.state = doc.state.copy(camera = nextCam)
    doc.requestFastRender()
}

/**
 * Creative-suite operations backed by `dittomesh` and integrated with `:dittomat-editor`.
 */
class Ditto3dStudioActions internal constructor(internal val doc: Ditto3dDocument) {
    fun setMacroMode(mode: MacroMode) {
        val leavingRigWeight = doc.state.macroMode == MacroMode.Rig && mode != MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint
        doc.activeActionTool = null
        doc.interaction.clearHoverCursor()
        doc.state = doc.state.copy(macroMode = mode)
        doc.navigation.recordCurrent()
        if (leavingRigWeight) {
            Ditto3dRigWeightOps.clearWeightHeatmap(doc)
        } else if (mode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint) {
            Ditto3dRigWeightOps.syncWeightHeatmap(doc)
        }
        val meshMode = resolveMeshModeFor(mode, doc.state.toolMode, doc.state.editContext)
        syncSceneModesAndRender(meshMode, refreshUv = mode == MacroMode.Uv)
    }

    fun setToolMode(mode: ModelToolMode) {
        doc.activeActionTool = null
        doc.interaction.clearHoverCursor()
        val tool = when (mode) {
            ModelToolMode.Sculpt -> ActiveToolState(kind = ActiveToolKind.SculptDraw)
            ModelToolMode.Paint -> ActiveToolState(kind = ActiveToolKind.PaintBrush)
            ModelToolMode.MeshEdit -> ActiveToolState()
        }
        doc.state = doc.state.copy(macroMode = MacroMode.Model, toolMode = mode, activeTool = tool)
        doc.navigation.recordCurrent()
        if (mode == ModelToolMode.Paint) {
            doc.paint.syncActiveMeshLayers()
        }
        val meshMode = resolveMeshModeFor(MacroMode.Model, mode, doc.state.editContext)
        syncSceneModesAndRender(meshMode, refreshUv = false)
    }

    private fun resolveMeshModeFor(macro: MacroMode, tool: ModelToolMode, ctx: EditContext): MeshMode = when {
        macro == MacroMode.Uv -> MeshMode.Edit
        macro != MacroMode.Model -> MeshMode.Object
        tool == ModelToolMode.Sculpt -> MeshMode.Sculpt
        tool == ModelToolMode.Paint -> MeshMode.Paint
        ctx in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face) -> MeshMode.Edit
        else -> MeshMode.Object
    }

    private fun syncSceneModesAndRender(meshMode: MeshMode, refreshUv: Boolean) {
        val ids = doc.state.order
        if (ids.isEmpty()) {
            doc.requestRender()
            return
        }
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                for (id in ids) {
                    scene.setMode(id, meshMode)
                }
            }
            if (refreshUv) refreshUvPreview()
            doc.requestRender()
        }
    }

    fun toggleEditSculptMode() {
        val next = if (doc.state.toolMode == ModelToolMode.Sculpt) ModelToolMode.MeshEdit else ModelToolMode.Sculpt
        setToolMode(next)
    }

    fun selectBrush(kind: BrushKind) {
        doc.activeBrush = kind
        if (doc.state.toolMode != ModelToolMode.Sculpt || doc.state.macroMode != MacroMode.Model) {
            setToolMode(ModelToolMode.Sculpt)
        }
    }

    fun runUvAction(action: String) {
        val id = doc.state.activeObjectId ?: return
        val prefs = doc.state.uvPrefs
        val angleRad = (prefs.angleLimitDeg * kotlin.math.PI / 180.0).toFloat()
        val label = when (action) {
            "seams" -> Ditto3dStrings.uvAutoSeams()
            "mark-seam" -> Ditto3dStrings.uvMarkSeam()
            "clear-seam" -> Ditto3dStrings.uvClearSeam()
            "unwrap" -> Ditto3dStrings.uvUnwrap()
            "lscm" -> Ditto3dStrings.uvUnwrapLscm()
            "smart" -> Ditto3dStrings.uvSmartProject()
            "box" -> Ditto3dStrings.uvProjectBox()
            "cylinder" -> Ditto3dStrings.uvProjectCyl()
            "sphere" -> Ditto3dStrings.uvProjectSph()
            "reset" -> Ditto3dStrings.uvReset()
            "orient" -> Ditto3dStrings.uvOrient()
            "avg-scale" -> Ditto3dStrings.uvEqualize()
            "relax" -> Ditto3dStrings.uvRelax()
            else -> Ditto3dStrings.uvPackUdim()
        }
        doc.context.scope.launch {
            val reprojectedTex = doc.actor.runOnKernel { scene ->
                when (action) {
                    "seams" -> scene.uv.autoSeams(id, angleDeg = prefs.angleLimitDeg)
                    "mark-seam" -> scene.uv.markSelectedSeams(id, seam = true)
                    "clear-seam" -> scene.uv.markSelectedSeams(id, seam = false)
                    "unwrap" -> scene.uv.unwrapSlim(id, iterations = prefs.relaxIterations, margin = prefs.islandMargin)
                    "lscm" -> scene.uv.unwrapLscm(id, margin = prefs.islandMargin, relaxIters = prefs.relaxIterations)
                    "smart" -> scene.uv.smartProject(id, angleLimitRad = angleRad, margin = prefs.islandMargin)
                    "box" -> scene.uv.projectBox(id)
                    "cylinder" -> scene.uv.projectCylindrical(id)
                    "sphere" -> scene.uv.projectSpherical(id)
                    "reset" -> scene.uv.resetUvs(id)
                    "orient" -> scene.uv.orientSelected(id)
                    "avg-scale" -> scene.uv.averageIslandsScale(id)
                    "relax" -> scene.uv.relaxUvs(id, iterations = prefs.relaxIterations)
                    "pack" -> scene.uv.packUdim(id, tileCount = prefs.udimTiles, margin = prefs.islandMargin)
                }
                if (action !in setOf("seams", "mark-seam", "clear-seam")) {
                    doc.paint.syncAfterUvChangeSync(scene, id)
                } else {
                    null
                }
            }
            if (reprojectedTex != null) doc.attachMeshTexture(id, reprojectedTex)
            doc.actions.recordKernelUndo(label, id)
            doc.announce(label)
            refreshUvPreview()
            doc.requestRender()
        }
    }

    fun refreshUvPreview() {
        val id = doc.state.activeObjectId ?: return
        val backdrop = doc.texturesByMesh[id]?.firstOrNull()?.baseColor
        val prefs = doc.state.uvPrefs
        val autoUnwrap = doc.state.macroMode == MacroMode.Uv
        doc.context.scope.launch {
            val (snap, bitmap) = doc.actor.runOnKernel { scene ->
                var uvOverlay = scene.surface.syncUvOverlay(id)
                if (autoUnwrap && uvOverlay.edgeCount == 0) {
                    val angleRad = (prefs.angleLimitDeg * kotlin.math.PI / 180.0).toFloat()
                    scene.uv.smartProject(id, angleLimitRad = angleRad, margin = prefs.islandMargin)
                    uvOverlay = scene.surface.syncUvOverlay(id)
                }
                uvOverlay.toSnapshot() to UvCanvasRenderer.render(UV_PREVIEW_PX, uvOverlay, backdrop)
            }
            doc.uvOverlaySnapshot = snap
            doc.uvBitmap = bitmap
        }
    }

    fun addSkeletonBone() {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: Ditto3dHierarchyOps.addSkeletonObject(doc)
        val existingBones = doc.bonesBySkeletonId[skelId].orEmpty()
        val skelOrigin = doc.state.objectById(skelId)?.location ?: Vec3.ZERO
        doc.context.scope.launch {
            val parentIdx = existingBones.lastOrNull()?.id ?: -1
            val yBase = existingBones.size * BONE_STEP_Y
            val head = Vec3(skelOrigin.x, skelOrigin.y + yBase, skelOrigin.z)
            val tail = Vec3(skelOrigin.x, skelOrigin.y + yBase + BONE_STEP_Y, skelOrigin.z)
            val boneId = doc.actor.runOnKernel { scene ->
                val rig = doc.rigsByObjectId.getOrPut(skelId) { scene.studio.createRig() }
                rig.addBone(parentIdx, floatArrayOf(head.x, head.y, head.z), floatArrayOf(tail.x, tail.y, tail.z)).toInt()
            }
            val nextItem = SkeletonBoneItem(boneId, "Bone ${boneId + 1}", parentIdx, head, tail)
            doc.bonesBySkeletonId = doc.bonesBySkeletonId + (skelId to (existingBones + nextItem))
            doc.announce("Add Bone ${boneId + 1}")
            doc.requestRender()
        }
    }

    fun bindSkinWeights() {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return doc.announce("Add a Skeleton First")
        val meshIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
        if (meshIds.isEmpty()) return doc.announce("Attach Skeleton to a Mesh or Group First")
        doc.context.scope.launch {
            val boundCount = doc.actor.runOnKernel {
                val rig = doc.rigsByObjectId[skelId] ?: return@runOnKernel 0
                meshIds.count { mid -> rig.computeHeatWeights(mid) && rig.evaluateAndSkin(mid, useDqs = true) }
            }
            doc.announce(if (boundCount > 0) "Skin Bound ($boundCount mesh${if (boundCount == 1) "" else "es"})" else "Add a Bone First")
            doc.requestRender()
        }
    }

    fun evaluateNodePreset(preset: String) {
        doc.context.scope.launch {
            val info = doc.actor.runOnKernel { scene ->
                val id = when (preset) {
                    "helix" -> scene.nodes.evaluateHelixPipe()
                    "scatter" -> scene.nodes.evaluateScatteredCubes()
                    else -> scene.nodes.evaluateNoiseSphere()
                }
                val summary = doc.actor.summarizeSync(scene, id)
                val title = when (preset) {
                    "helix" -> "Helix Pipe"
                    "scatter" -> "Scatter Cubes"
                    else -> "Noise Sphere"
                }
                SceneObjectInfo(
                    id = id,
                    name = title,
                    location = summary.bounds.center,
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
            doc.state = doc.state.withAddedObject(info, select = true)
                .let { it.copy(camera = it.camera.frameBounds(info.bounds)) }
            doc.announce(info.name)
            doc.requestRender()
            refreshUvPreview()
        }
    }

    private fun primitiveDisplayName(kind: String): String = when (kind) {
        "quadsphere" -> "Quad Sphere"
        else -> kind.replaceFirstChar { it.uppercase() }
    }

    private companion object {
        const val UV_PREVIEW_PX = 512
        const val BONE_STEP_Y = 0.6f
    }
}
