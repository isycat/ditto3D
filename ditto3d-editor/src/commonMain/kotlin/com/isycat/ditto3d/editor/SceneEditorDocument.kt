package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.MeasurementResult
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.MultiresInfo
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneFileReader
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.core.ShapeKeyInfo
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.FaceGroupInfo
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.GizmoRotatePreview
import com.isycat.ditto3d.viewport.HeadsUpAnnouncement
import com.isycat.ditto3d.viewport.MeasureOverlayData
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.ViewportPresentation
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.ui.MenuItem
import toolkit.ui.model.UndoStack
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
)

data class SculptLayerItem(val index: Int, val name: String, val strength: Float = 1f, val muted: Boolean = false)

data class SkeletonBoneItem(val id: Int, val name: String, val parentId: Int, val head: Vec3 = Vec3.ZERO, val tail: Vec3 = Vec3.UNIT_Y)

data class MeasureSessionState(val active: Boolean = false, val featureA: MeasuredFeature? = null, val result: MeasurementResult? = null) {
    fun toOverlayData(): MeasureOverlayData? = when {
        result != null -> MeasureOverlayData(result.lineA, result.lineB)
        featureA != null -> MeasureOverlayData(featureA.anchor, null)
        else -> null
    }
}

data class SubSelectionCounts(val vertices: Int = 0, val edges: Int = 0, val faces: Int = 0)

/** The editor document state and file lifecycle shared by both window systems. */
abstract class SceneEditorDocument internal constructor(
    internal val context: DocumentContext,
    initialFile: FilePath,
    private val isUntitled: Boolean,
    private val titleOverride: String?,
) : EditorDocument,
    CameraDocument {
    internal val objectModifiers = androidx.compose.runtime.mutableStateMapOf<Long, List<ObjectModifierItem>>()
    internal var nextModifierUid = 1L
    internal var geoGraphState by mutableStateOf(GeoNodesGraphState.preset("noise"))
    internal var geoGraphDirty by mutableStateOf(false)
    internal var activeMultiresInfo by mutableStateOf(MultiresInfo())
    internal var activeShapeKeys by mutableStateOf<List<ShapeKeyInfo>>(emptyList())

    internal abstract val viewportPresentation: ViewportPresentation?
    internal abstract val primitives: ScenePrimitives
    internal abstract fun clearHoverCursor()

    @Volatile internal var lastSubPickAnchor: SubPickAnchor? = null
    internal abstract suspend fun readUvPreview(meshId: Long): Pair<UvOverlaySnapshot, ImageBitmap?>

    internal abstract val projectLayers: Ditto3dPaintController
    internal abstract val sceneFiles: SceneFileReader
    internal abstract fun syncPaintLayers()
    internal abstract val meshExporter: MeshExporter
    internal abstract suspend fun exportProject(): ByteArray
    abstract fun requestFastRender()
    abstract fun requestRender()
    internal abstract fun updateBrushCursor(cursor: SculptCursorState?)
    internal var transformDialog: Ditto3dTransformDialog? by mutableStateOf(null)

    var activeActionTool: ActiveActionTool? by mutableStateOf(null)
        internal set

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

    internal var texturesByMesh: Map<Long, List<PbrTextureSet>> by mutableStateOf(emptyMap())
    var textureRevision: Long by mutableLongStateOf(0L)
        internal set
    internal var bonesBySkeletonId: Map<Long, List<SkeletonBoneItem>> by mutableStateOf(emptyMap())
    var filePath: FilePath by mutableStateOf(initialFile)
        internal set

    private val stateBacking = mutableStateOf(SceneDocumentState())
    internal var suppressTransitionInvariantSync = false

    override var state: SceneDocumentState
        get() = stateBacking.value
        internal set(rawNext) {
            val prev = stateBacking.value
            val next = rawNext.normalized()
            if (next == prev) return
            stateBacking.value = next
            onStateTransition(prev, next)
        }

    private fun onStateTransition(prev: SceneDocumentState, next: SceneDocumentState) {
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

    override var camera: OrbitCamera by mutableStateOf(OrbitCamera())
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

    var customSoloTextures: Map<Long, com.isycat.ditto3d.viewport.Texture2D> by mutableStateOf(emptyMap())
        internal set

    var activeBrush: BrushKind by mutableStateOf(BrushKind.Draw)
        internal set

    var materialLayers: List<MaterialLayerItem> by mutableStateOf(emptyList())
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

    var gizmoRotatePreview: GizmoRotatePreview? by mutableStateOf(null)
        internal set

    val faceGroupNames: MutableMap<Pair<Long, Int>, String> = mutableStateMapOf()

    var paintStrokeCount: Int by mutableIntStateOf(0)
        internal set

    var texture2dViewMode: Texture2dViewMode by mutableStateOf(Texture2dViewMode.Hidden)
        internal set

    var activeBrushPresetName: String? by mutableStateOf("Soft Round")
        internal set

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
            updateBrushCursor(value)
        }

    var gizmoLitPart: GizmoPartId? by mutableStateOf(null)
        internal set

    @Volatile internal var lastObjectPickAnchor: Long? = null
    internal var clipboardIds: List<Long> = emptyList()
    private var announcementSerial: Long = 0L
    private var viewportWidthPx: Int = DEFAULT_VIEWPORT_W
    private var viewportHeightPx: Int = DEFAULT_VIEWPORT_H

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

    fun announce(text: String) {
        if (text.isBlank()) return
        announcementSerial++
        announcement = HeadsUpAnnouncement(text, announcementSerial)
    }

    override val file: FilePath get() = filePath
    override val untitled: Boolean get() = isUntitled
    override val title: String
        get() = titleOverride ?: if (isUntitled) Ditto3dStrings.untitledScene() else filePath.nameWithoutExtension
    override val icon: ImageVector get() = Ditto3dActionIcons.organicMesh
    private var undoRevision by mutableIntStateOf(0)
    internal var recoveredUnsaved by mutableStateOf(false)
    override val undo: UndoStack = UndoStack().apply { onChange = { undoRevision++ } }
    override val dirty: Boolean get() = recoveredUnsaved || (undoRevision >= 0 && undo.isDirty)

    override fun snapshot(): DocumentSnapshot? {
        val primaryId = state.activeObjectId ?: state.order.firstOrNull() ?: return null
        val primaryName = state.objectById(primaryId)?.name ?: title
        return object : DocumentSnapshot {
            override suspend fun write(files: FileStore, file: FilePath) {
                val bytes = when {
                    file.extension.equals("ditto3d", ignoreCase = true) -> exportProject()
                    file.extension.equals("3mf", ignoreCase = true) -> projectLayers.exportPaintedThreeMf(primaryId, primaryName)
                    else -> meshExporter.exportMesh(primaryId, MeshExportFormat.fromExtension(file.extension))
                }
                files.write(file, bytes)
            }

            override fun savedAs(file: FilePath) {
                filePath = file
                recoveredUnsaved = false
                undo.markSaved()
            }
        }
    }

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

internal fun SceneEditorDocument.activeGizmoOrigin(): Vec3? {
    if (state.macroMode != MacroMode.Model || state.toolMode != ModelToolMode.MeshEdit || state.gizmoMode == GizmoMode.Select) {
        return null
    }
    val subCent = subSelectionCentroid?.takeIf { state.isInMeshSubEdit }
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
