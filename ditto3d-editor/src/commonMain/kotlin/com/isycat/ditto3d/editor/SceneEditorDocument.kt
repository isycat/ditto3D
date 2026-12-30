package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.LayerFilter
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.MeasurementResult
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.MultiresInfo
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.OrganicObjectData
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneFileReader
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.core.ShapeKeyInfo
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.showPaintFor
import com.isycat.ditto3d.core.worldPerPixel
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.FaceGroupInfo
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.GizmoRotatePreview
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.ViewportPresentation
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import toolkit.ui.MenuItem
import toolkit.ui.model.DocumentHistory
import kotlin.concurrent.Volatile

internal enum class RigSubMode {
    Skeleton,
    WeightPaint,
    ;

    fun localizedLabel(): String = when (this) {
        Skeleton -> Ditto3dStrings.rigSubmodeSkeleton()
        WeightPaint -> Ditto3dStrings.rigSubmodeWeightPaint()
    }
}

internal enum class WeightBrushOp(val brushKindCode: Int, val blendModeCode: Int) {
    Add(brushKindCode = 0, blendModeCode = 1),
    Subtract(brushKindCode = 0, blendModeCode = 2),
    Set(brushKindCode = 0, blendModeCode = 0),
    Smooth(brushKindCode = 1, blendModeCode = 0),
    ;

    fun localizedLabel(): String = when (this) {
        Add -> Ditto3dStrings.weightOpAdd()
        Subtract -> Ditto3dStrings.weightOpSubtract()
        Set -> Ditto3dStrings.weightOpSet()
        Smooth -> Ditto3dStrings.weightOpSmooth()
    }
}

internal data class WeightBrushState(
    val op: WeightBrushOp = WeightBrushOp.Add,
    val targetWeight: Float = 1.0f,
    val radius: Float = 0.35f,
    val strength: Float = 0.50f,
    val autoNormalize: Boolean = true,
    val xMirror: Boolean = false,
)

data class MaterialLayerItem(
    val id: Int,
    val name: String,
    val kind: String,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val blendMode: Int = 0,
    val channelMask: Int = 0x7F,
    val hasMask: Boolean = false,
    val depth: Int = 0,
    val parentGroupId: Int = 0,
    val anchorName: String? = null,
    val maskEffects: List<MaskEffect> = emptyList(),
    val filters: List<LayerFilter> = emptyList(),
)

data class SculptLayerItem(val index: Int, val name: String, val strength: Float = 1f, val muted: Boolean = false)

/** The sculpt layers of one mesh as the panel shows them, and which of them records strokes. */
internal data class ShownSculptLayers(val meshId: Long, val layers: List<SculptLayerItem>, val active: Int)

data class SkeletonBoneItem(val id: Int, val name: String, val parentId: Int, val head: Vec3 = Vec3.ZERO, val tail: Vec3 = Vec3.UNIT_Y)

data class MeasureSessionState(val active: Boolean = false, val featureA: MeasuredFeature? = null, val result: MeasurementResult? = null)

data class SubSelectionCounts(val vertices: Int = 0, val edges: Int = 0, val faces: Int = 0)

/** The editor document state and file lifecycle shared by both window systems. */
abstract class SceneEditorDocument internal constructor(
    internal val context: DocumentContext,
    initialFile: FilePath,
    isUntitled: Boolean,
    private val titleOverride: String?,
) : EditorDocument,
    CameraDocument {
    internal val objectModifiers = androidx.compose.runtime.mutableStateMapOf<Long, List<ObjectModifierItem>>()
    internal var nextModifierUid = 1L
    internal var geoGraphState by mutableStateOf(GeoNodesGraphState.preset("noise"))
    internal var geoGraphDirty by mutableStateOf(false)

    /** What [toggleIsolation] hid, to show again. */
    internal var hiddenByIsolation: Set<Long> by mutableStateOf(emptySet())
    internal var activeMultiresInfo by mutableStateOf(MultiresInfo())
    internal var activeShapeKeys by mutableStateOf<List<ShapeKeyInfo>>(emptyList())
    internal var organicObjectsById: Map<Long, OrganicObjectData> by mutableStateOf(emptyMap())
    internal var shownSculptLayers: ShownSculptLayers? by mutableStateOf(null)

    /** The layers of the active mesh. Those of the mesh before it never show, so nobody can change them by mistake. */
    val sculptLayers: List<SculptLayerItem> get() = shownSculptLayers?.takeIf { it.meshId == state.activeObjectId }?.layers.orEmpty()
    val activeSculptLayerIndex: Int get() = shownSculptLayers?.takeIf { it.meshId == state.activeObjectId }?.active ?: -1

    internal abstract val viewportPresentation: ViewportPresentation?
    internal abstract val primitives: ScenePrimitives
    internal abstract fun clearHoverCursor()

    @Volatile internal var lastSubPickAnchor: SubPickAnchor? = null
    internal abstract suspend fun readUvPreview(meshId: Long): Pair<UvOverlaySnapshot, ImageBitmap?>

    internal abstract val projectLayers: Ditto3dPaintController
    internal abstract val sceneFiles: SceneFileReader

    /** Shows the layers of the active mesh. With [create], they are made if there are none yet. */
    internal abstract fun syncPaintLayers(create: Boolean = true)
    internal abstract val skeletons: SkeletonOperations
    internal abstract val meshExporter: MeshExporter
    internal abstract suspend fun exportKernelProject(contents: ProjectContents): KernelProject
    abstract fun requestFastRender()
    abstract fun requestRender()
    internal abstract fun updateBrushCursor(cursor: SculptCursorState?)

    internal abstract val openTools: OpenTools
    internal var transformField: TransformField? by mutableStateOf(null)

    /** The number was put away, so digits leave it alone until a handle or its tool is picked again. */
    internal var transformFieldClosed = false
    internal val transformKeys = TransformKeys()

    var activeActionTool: ActiveActionTool? by mutableStateOf(null)
        internal set

    internal var editTool: EditTool? by mutableStateOf(null)

    /** The object whose name is being typed in the hierarchy. */
    internal var renamedObject: Long? by mutableStateOf(null)

    /** The list that has the keyboard, where it has keys of its own that the view uses for something else. */
    internal var listKeys: ListKeys? = null

    /** The weights about to be copied from another mesh, while the panel for that is open. */
    internal var weightTransfer: WeightTransfer? by mutableStateOf(null)

    /** The plane, line or point whose panel is open. */
    internal var constructionTool: ConstructionToolState? by mutableStateOf(null)

    internal var cursorPopupMenu: List<MenuItem>? by mutableStateOf(null)

    val skeletonBones: List<SkeletonBoneItem>
        get() = Ditto3dHierarchyOps.activeSkeletonId(this)?.let { bonesBySkeletonId[it] }.orEmpty()

    val view = Ditto3dViewActions(this)
    internal var rigSubMode: RigSubMode by mutableStateOf(RigSubMode.Skeleton)
    internal var selectedBoneIndex: Int by mutableIntStateOf(0)
    internal var weightBrush: WeightBrushState by mutableStateOf(WeightBrushState())

    internal val cameraController = Ditto3dCameraController(this)
    internal val navigation = Ditto3dNavigationHistory(this)
    override fun updateCamera(transform: (OrbitCamera) -> OrbitCamera) = view.updateCamera(transform)
    override val cameraScope get() = context.scope

    /** What each mesh shows: one set of textures for all of it, or one for each of its materials. */
    internal var texturesByMesh: Map<Long, List<PbrTextureSet>> by mutableStateOf(emptyMap())

    /** The material of each mesh whose paint layers the panel shows, where it isn't the first one. */
    internal val chosenPaintSlots = mutableStateMapOf<Long, Int>()

    /** The materials of the active mesh. */
    internal var activeMaterials: List<String> by mutableStateOf(emptyList())
    var textureRevision: Long by mutableLongStateOf(0L)
        internal set
    internal var bonesBySkeletonId: Map<Long, List<SkeletonBoneItem>> by mutableStateOf(emptyMap())
    internal val bonePoses = BonePoses()
    internal val virtualIds = VirtualIds()
    var filePath: FilePath by mutableStateOf(initialFile)
        internal set

    private val stateBacking =
        mutableStateOf(SceneDocumentState(camera = preferredCamera(), viewportPrefs = Ditto3dPreferencesPages.viewportPrefs))
    internal var suppressTransitionInvariantSync = false

    override var state: SceneDocumentState
        get() = stateBacking.value
        internal set(rawNext) {
            val prev = stateBacking.value
            val next = rawNext.normalized()
            if (next == prev) return
            stateBacking.value = next
            if (prev.activeObjectId != next.activeObjectId) onActiveObjectChange?.invoke()
            onStateTransition(prev, next)
        }

    /** Another object has become the active one. Tools that were started on the last one end here. */
    protected var onActiveObjectChange: (() -> Unit)? = null

    private fun onStateTransition(prev: SceneDocumentState, next: SceneDocumentState) {
        if (!prev.activeObject().showsLayersOf(next.activeObject())) forgetPaintLayers()
        if (!selectionScopeChanged(prev, next)) return
        if (prev.activeFeatureDomain != next.activeFeatureDomain || prev.selectedIds != next.selectedIds) {
            lastSubPickAnchor = null
            subSelectionCounts = SubSelectionCounts()
            subSelectionCentroid = null
        }
        if (!suppressTransitionInvariantSync) {
            syncSelectionInvariant(next)
        }
    }

    override var camera: OrbitCamera by mutableStateOf(preferredCamera())
        internal set

    var frameBitmap: ImageBitmap? by mutableStateOf(null)
        internal set

    var uvBitmap: ImageBitmap? by mutableStateOf(null)
        internal set

    var uvOverlaySnapshot: UvOverlaySnapshot? by mutableStateOf(null)
        internal set

    internal var uvPreviewJob: kotlinx.coroutines.Job? = null

    var channelSolo: PbrChannelSolo by mutableStateOf(PbrChannelSolo.Lit)
        internal set

    var customChannelSolo: String? by mutableStateOf(null)
        internal set

    internal var customSoloTextures: Map<PaintSet, com.isycat.ditto3d.viewport.Texture2D> by mutableStateOf(emptyMap())
        internal set

    var activeBrush: BrushKind by mutableStateOf(BrushKind.Draw)
        internal set

    var materialLayers: List<MaterialLayerItem> by mutableStateOf(emptyList())

    /** How steep the bumps are that painted height makes on the active object. */
    internal var heightStrength: Float by mutableStateOf(DEFAULT_HEIGHT_STRENGTH)
        internal set

    var activePaintLayerId: Int? by mutableStateOf(null)
    var selectedPaintLayerIds: Set<Int> by mutableStateOf(emptySet())
        internal set

    var measureSession: MeasureSessionState by mutableStateOf(MeasureSessionState())
        internal set

    var faceGroups: List<FaceGroupInfo> by mutableStateOf(emptyList())
        internal set

    var subSelectionCounts: SubSelectionCounts by mutableStateOf(SubSelectionCounts())
        internal set

    var subSelectionCentroid: Vec3? by mutableStateOf(null)
        internal set

    var liveGizmoOrigin: Vec3? by mutableStateOf(null)
        internal set

    /** While the handles are dragged. */
    internal var handleDrag: HandleDrag? by mutableStateOf(null)

    internal val gridSpots = GridSpots(this)
    internal val faceGroupLight = FaceGroupLight(this)
    internal val thingLight = ThingLight(this)

    var gizmoRotatePreview: GizmoRotatePreview? by mutableStateOf(null)
        internal set

    val faceGroupNames: MutableMap<Pair<Long, Int>, String> = mutableStateMapOf()

    /** The group of each mesh that the Face Set brush was last told to paint. It may be gone from the mesh by now. */
    internal val pickedFaceGroups: MutableMap<Long, Int> = mutableStateMapOf()

    var paintStrokeCount: Int by mutableIntStateOf(0)
        internal set

    var texture2dViewMode: Texture2dViewMode by mutableStateOf(Texture2dViewMode.Hidden)
        internal set

    var activeBrushPresetName: String? by mutableStateOf("Soft Round")
        internal set

    internal var symmetryPanelOpen by mutableStateOf(false)

    var liveHeadsUp: String by mutableStateOf("")
        internal set

    /** What the brush is set to while it is dragged larger or stronger. */
    internal var brushReadout: String? by mutableStateOf(null)

    internal var isLoadingFile: Boolean by mutableStateOf(false)

    var announcement: Announcement? by mutableStateOf(null)
        internal set

    private var sculptCursorBacking: SculptCursorState? by mutableStateOf(null)

    var sculptCursor: SculptCursorState?
        get() = sculptCursorBacking
        internal set(value) {
            val shown = value?.copy(leastRadius = camera.worldPerPixel(value.center, viewportHeightPx) * LEAST_RING_PX)
            sculptCursorBacking = shown
            updateBrushCursor(shown)
            if (shown == null) faceGroupLight.leaveModel()
        }

    var gizmoLitPart: GizmoPartId? by mutableStateOf(null)
        internal set

    @Volatile internal var lastObjectPickAnchor: Long? = null
    internal var clipboardIds: List<Long> = emptyList()
    private var viewportWidthPx: Int = DEFAULT_VIEWPORT_W
    private var viewportHeightPx: Int = DEFAULT_VIEWPORT_H

    /** How many pixels of the viewport a handle's own pixel is. */
    internal var viewportDensity: Float = 1f

    /** What the preferences said when the view was last drawn. Kept here since the view goes away while its tab is behind another. */
    internal var drawnPreferences: List<Any>? = null
    internal var drawnWireframe: Float? = null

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

    /** Says that something was done, at the foot of the view for a moment. */
    fun announce(text: String) = say(text, Announcement.Kind.Done)

    /** What a click in the view does next, while a tool waits for one. */
    internal open val nextStep: String? get() = null

    /** What was done a moment ago. */
    internal val justDone: String? get() = announcement?.takeIf { it.kind == Announcement.Kind.Done }?.text

    override val file: FilePath get() = filePath
    final override var untitled: Boolean by mutableStateOf(isUntitled)
        internal set
    override val title: String
        get() = if (untitled) titleOverride ?: Ditto3dStrings.untitledScene() else filePath.nameWithoutExtension
    override val icon: ImageVector get() = Ditto3dActionIcons.organicMesh
    internal var changesOutsideHistory by mutableIntStateOf(0)
    internal var savedChangesOutsideHistory by mutableIntStateOf(0)
    internal val history = SceneHistory(this)
    internal val clips = SkeletonClips(this)
    override val undo: DocumentHistory get() = history
    override val dirty: Boolean
        get() = changesOutsideHistory != savedChangesOutsideHistory || projectLayers.materials.unsaved || history.isDirty

    /** The question that Save asks, while it waits for the answer. */
    internal var saveQuestion: SaveQuestion? by mutableStateOf(null)

    /** What the person has chosen to lose by saving to the file of another program. */
    internal var acceptedLosses: Set<SaveLoss> = emptySet()

    /** The meshes whose textures lie beside their file, which saving that leaves alone. */
    internal val texturedFromBeside = HashSet<Long>()

    /** Null for the file of another program, which [saveAndWait] writes, as it may have to ask first. */
    override fun snapshot(): DocumentSnapshot? = if (untitled || isProject(filePath)) content() else null

    internal val crashCopies = CrashCopies(this)

    override fun crashCopy(): DocumentSnapshot? = if (state.order.isEmpty()) null else crashCopies

    /** Edits that still wait for the kernel are not in [dirty] yet, and closing the scene would lose them without a question. */
    override suspend fun settle() {
        projectLayers.liveEdits.finish()
        history.settle()
    }

    override suspend fun saveAndWait(): SaveOutcome = if (isProject(filePath)) writeTo(filePath) else saveModel()

    override suspend fun saveAndWait(file: FilePath): SaveOutcome = writeTo(file)

    fun updateBrushPrefs(transform: (BrushPreferencesState) -> BrushPreferencesState) {
        state = state.copy(brushPrefs = transform(state.brushPrefs))
        sculptCursor = sculptCursor?.copy(
            radius = state.brushPrefs.radius,
            innerRatio = state.brushPrefs.falloffHardness,
        )
    }

    private companion object {
        private const val DEFAULT_VIEWPORT_W = 960
        private const val DEFAULT_VIEWPORT_H = 600
        private const val LEAST_RING_PX = 4f
    }
}

internal fun SceneEditorDocument.clearSubPickAnchor() {
    lastSubPickAnchor = null
}

internal fun SceneEditorDocument.updateStateWithDeferredInvariantSync(nextState: SceneDocumentState) {
    suppressTransitionInvariantSync = true
    try {
        state = nextState
    } finally {
        suppressTransitionInvariantSync = false
    }
}

internal suspend fun SceneEditorDocument.enforceKernelSelectionInvariant(snap: SceneDocumentState = state) {
    primitives.enforceSelectionInvariant(snap.selectedMeshIds.toLongArray(), snap.activeFeatureDomain)
}

internal fun selectionScopeChanged(prev: SceneDocumentState, next: SceneDocumentState): Boolean {
    val selectionChanged = prev.selectedIds != next.selectedIds || prev.activeObjectId != next.activeObjectId
    val modeChanged = prev.editContext != next.editContext || prev.macroMode != next.macroMode || prev.toolMode != next.toolMode
    return selectionChanged || modeChanged
}

internal fun SceneEditorDocument.syncSelectionInvariant(next: SceneDocumentState) {
    context.scope.launch {
        if (next.isInMeshSubEdit) {
            for (id in next.selectedMeshIds) {
                primitives.setMode(id, MeshMode.Edit)
            }
        }
        enforceKernelSelectionInvariant(next)
        if (next.macroMode == MacroMode.Uv) refreshUvPreview()
        requestRender()
    }
}

/** Where the handles are that move, turn and scale the active object. Meshes and skeletons that are not locked have them. */
internal fun SceneEditorDocument.activeGizmoOrigin(): Vec3? {
    if (state.activeObject()?.let { it.isMovable && !it.locked } != true) return null
    if (state.macroMode != MacroMode.Model || state.toolMode != ModelToolMode.MeshEdit || state.gizmoMode == GizmoMode.Select) {
        return null
    }
    val subCent = subSelectionCentroid?.takeIf { state.handlesMoveParts }
    return liveGizmoOrigin ?: subCent ?: state.middleOfSelection(bonesBySkeletonId)
}

internal fun SceneDocumentState.middleOfSelection(bones: BonesBySkeleton): Vec3? {
    val centers = selectedIds.mapNotNull { objectById(it)?.boundsWith(bones)?.center }
    if (centers.isEmpty()) return activeObject()?.boundsWith(bones)?.center
    val n = centers.size.toFloat()
    return Vec3(
        centers.sumOf { it.x.toDouble() }.toFloat() / n,
        centers.sumOf { it.y.toDouble() }.toFloat() / n,
        centers.sumOf { it.z.toDouble() }.toFloat() / n,
    )
}

/** Notes a change that has to be saved but cannot be undone. */
internal fun SceneEditorDocument.changedOutsideHistory() {
    changesOutsideHistory++
}

internal fun SceneDocumentState.showsBackground(): Boolean =
    viewportPrefs.showBackgroundFor(macroMode, toolMode, Ditto3dPreferencesPages.viewportPrefs.showBackground)

/** Whether meshes show their paint. A channel shown alone always comes from it. */
internal fun SceneEditorDocument.showsPaint(snap: SceneDocumentState): Boolean = channelSolo != PbrChannelSolo.Lit ||
    customChannelSolo != null ||
    snap.viewportPrefs.showPaintFor(snap.macroMode, snap.toolMode)

/** A camera as Preferences have it, for a scene that opens. */
private fun preferredCamera(): OrbitCamera {
    val prefs = Ditto3dPreferencesPages.viewportPrefs
    return OrbitCamera(projection = prefs.projection, orthoWhenFaceOn = prefs.orthoWhenFaceOn)
}
