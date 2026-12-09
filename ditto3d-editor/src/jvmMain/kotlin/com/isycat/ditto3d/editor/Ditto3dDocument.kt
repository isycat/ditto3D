package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.ActiveToolKind
import com.isycat.ditto3d.core.ActiveToolState
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.ViewPreset
import com.isycat.ditto3d.core.lookFrom
import com.isycat.ditto3d.core.spinQuarter
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.DittoSceneRig
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.UvCanvasRenderer
import com.isycat.ditto3d.viewport.ViewportInteractions
import com.isycat.ditto3d.viewport.ViewportRenderer
import com.isycat.ditto3d.viewport.toViewportImageBitmap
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

data class MaterialLayerItem(val id: Int, val name: String, val kind: String, val visible: Boolean = true, val opacity: Float = 1f)

data class SkeletonBoneItem(val id: Int, val name: String, val parentId: Int)

/**
 * Standard [EditorDocument] backed by a dedicated [JvmSceneActor] (`dittomesh` off-heap scene).
 *
 * All native geometry ops, FBX/GLB imports, sculpting, UV unwrapping, raycasting, and PBR
 * viewport rasterization run off the UI thread.
 */
class Ditto3dDocument(
    internal val context: DocumentContext,
    initialFile: FilePath,
    private val isUntitled: Boolean,
    private val titleOverride: String? = null,
) : EditorDocument {
    internal val actor = JvmSceneActor()
    private val renderer = ViewportRenderer()
    internal var texturesByMesh: Map<Long, List<PbrTextureSet>> = emptyMap()
    internal var materialStack: DittoSceneMaterialStack? = null
    internal var rig: DittoSceneRig? = null

    var filePath: FilePath by mutableStateOf(initialFile)
        internal set

    var state: SceneDocumentState by mutableStateOf(SceneDocumentState())
        internal set

    var frameBitmap: ImageBitmap? by mutableStateOf(null)
        private set

    var uvBitmap: ImageBitmap? by mutableStateOf(null)
        internal set

    var channelSolo: PbrChannelSolo by mutableStateOf(PbrChannelSolo.Lit)
        internal set

    var activeBrush: BrushKind by mutableStateOf(BrushKind.Draw)
        internal set

    var materialLayers: List<MaterialLayerItem> by mutableStateOf(emptyList())
        internal set

    var skeletonBones: List<SkeletonBoneItem> by mutableStateOf(emptyList())
        internal set

    var currentFrame: Int by mutableStateOf(1)
        internal set

    var statusText: String by mutableStateOf("")
        internal set

    var sculptCursor: SculptCursorState? by mutableStateOf(null)
        internal set

    internal val hoverTicket: AtomicLong = AtomicLong(0L)
    private var viewportWidthPx: Int = DEFAULT_VIEWPORT_W
    private var viewportHeightPx: Int = DEFAULT_VIEWPORT_H

    private val interaction: Ditto3dInteractionController = Ditto3dInteractionController(this)
    val actions: Ditto3dDocumentActions = Ditto3dDocumentActions(this)
    val view: Ditto3dViewActions = Ditto3dViewActions(this)
    val studio: Ditto3dStudioActions = Ditto3dStudioActions(this)

    internal fun viewportAspect(): Float = viewportWidthPx.toFloat() / viewportHeightPx.toFloat().coerceAtLeast(1f)

    override val file: FilePath get() = filePath

    override val untitled: Boolean get() = isUntitled

    override val title: String
        get() = titleOverride ?: if (isUntitled) Ditto3dStrings.untitledScene() else filePath.nameWithoutExtension

    override val icon: ImageVector get() = Icons.Model

    override val undo: UndoStack = UndoStack()

    override val dirty: Boolean get() = undo.isDirty

    override fun save() {
        val snap = snapshot() ?: return
        context.scope.launch {
            snap.write(context.files, filePath)
            snap.savedAs(filePath)
            statusText = Ditto3dStrings.statusSaved()
        }
    }

    override fun snapshot(): DocumentSnapshot? {
        val primaryId = state.activeObjectId ?: state.order.firstOrNull() ?: return null
        return object : DocumentSnapshot {
            override suspend fun write(files: FileStore, file: FilePath) {
                val bytes = actor.runOnKernel { scene ->
                    when (file.extension.lowercase()) {
                        "d3d" -> scene.interchange.exportD3d(rig)
                        "fbx" -> scene.interchange.exportFbxBinary(primaryId)
                        "usd", "usda" -> scene.interchange.exportUsda(primaryId)
                        else -> scene.interchange.exportGlb(primaryId)
                    }
                }
                files.write(file, bytes)
            }

            override fun savedAs(file: FilePath) {
                filePath = file
                undo.markSaved()
            }
        }
    }

    fun loadInitialPrimitive(kind: String = "cube") {
        actions.loadInitialPrimitive(kind)
    }

    suspend fun loadBytesSync(extension: String, name: String, bytes: ByteArray, sourcePath: Path? = null) {
        statusText = Ditto3dStrings.statusLoading()
        val ext = extension.lowercase().trimStart('.')
        val importedPairs = actor.runOnKernel { scene ->
            if (ext == "d3d") {
                val result = scene.interchange.importD3d(bytes)
                result.meshIds.mapIndexed { idx, id ->
                    val summary = actor.summarizeSync(scene, id)
                    val meshName = scene.surface.meshName(id).ifBlank { "$name ${idx + 1}" }
                    SceneObjectInfo(
                        id = id,
                        name = meshName,
                        vertexCount = summary.vertexCount,
                        triangleCount = summary.triangleCount,
                        edgeCount = summary.edgeCount,
                        bounds = summary.bounds,
                    ) to summary.materialNames
                }
            } else {
                val id = scene.interchange.importBytes(ext, bytes)
                check(id > 0L) { "Failed to import .$ext file: $name (${scene.surface.lastError()})" }
                val summary = actor.summarizeSync(scene, id)
                listOf(
                    SceneObjectInfo(
                        id = id,
                        name = name,
                        vertexCount = summary.vertexCount,
                        triangleCount = summary.triangleCount,
                        edgeCount = summary.edgeCount,
                        bounds = summary.bounds,
                    ) to summary.materialNames,
                )
            }
        }
        var nextState = state
        for ((obj, materialNames) in importedPairs) {
            val slotTextures = sourcePath?.let { PbrTextureSet.discoverMaterialSlots(it, materialNames) }.orEmpty()
            if (slotTextures.isNotEmpty()) {
                texturesByMesh = texturesByMesh + (obj.id to slotTextures)
            }
            nextState = nextState.withAddedObject(obj, select = true)
        }
        val frameTarget = importedPairs.firstOrNull()?.first?.bounds
        if (frameTarget != null) {
            nextState = nextState.copy(camera = nextState.camera.frameBounds(frameTarget))
        }
        state = nextState
        statusText = ""
        requestRender()
        studio.refreshUvPreview()
    }

    fun requestRender() {
        val ticket = actor.nextRevision()
        val snapshotState = state
        val solo = channelSolo
        val texMap = texturesByMesh
        val cursor = sculptCursor
        val w = viewportWidthPx
        val h = viewportHeightPx
        context.scope.launch {
            val bitmap = actor.runLatest(ticket) { scene ->
                val needWire = snapshotState.viewportPrefs.showWireframeOverlay ||
                    snapshotState.viewportPrefs.shading == ShadingMode.Wireframe
                val inputs = snapshotState.order.mapNotNull { id ->
                    val info = snapshotState.objectById(id) ?: return@mapNotNull null
                    if (!info.visible) return@mapNotNull null
                    val srv = scene.surface.syncSurfaceRenderView(id)
                    val ov = if (needWire) scene.views.syncEditOverlay(id) else null
                    val topoRv = if (needWire) scene.views.syncRenderView(id) else null
                    RenderMeshInput(
                        id = id,
                        surfaceView = srv,
                        overlayView = ov,
                        overlayRenderView = topoRv,
                        selected = id in snapshotState.selectedIds,
                        materialTextures = texMap[id].orEmpty(),
                    )
                }
                val gizmoOrigin = if (snapshotState.gizmoMode != GizmoMode.Select && !snapshotState.activeTool.isOpen) {
                    snapshotState.activeObject()?.bounds?.center
                } else {
                    null
                }
                val pixels = renderer.render(
                    targetWidth = w,
                    targetHeight = h,
                    camera = snapshotState.camera,
                    meshes = inputs,
                    shading = snapshotState.viewportPrefs.shading,
                    showGrid = snapshotState.viewportPrefs.showGrid,
                    showWireframeOverlay = snapshotState.viewportPrefs.showWireframeOverlay,
                    gizmoOrigin = gizmoOrigin,
                    channelSolo = solo,
                    sculptCursor = cursor,
                )
                pixels.toViewportImageBitmap(w, h)
            }
            if (bitmap != null) frameBitmap = bitmap
        }
    }

    override fun commands(): List<MenuItem> = listOf(
        MenuItem(label = stripMnemonic(Ditto3dStrings.actionAddCube()), icon = Icons.BoxCollider) { actions.addPrimitive("cube") },
        MenuItem(label = stripMnemonic(Ditto3dStrings.actionAddSphere()), icon = Icons.Sphere) { actions.addPrimitive("sphere") },
        MenuItem(label = stripMnemonic(Ditto3dStrings.actionAddTorus()), icon = Icons.Orbit) { actions.addPrimitive("torus") },
        MenuItem(label = stripMnemonic(Ditto3dStrings.actionAddSculptGrid()), icon = Icons.Grid) { actions.addPrimitive("grid") },
        MenuItem(label = stripMnemonic(Ditto3dStrings.actionSubdivide()), icon = Icons.Tools) { actions.subdivideActive() },
        MenuItem(label = stripMnemonic(Ditto3dStrings.actionFrameSelection()), icon = Icons.Camera) { view.frameSelection() },
    )

    override fun perform(command: Command): Boolean = when (command) {
        Command.DUPLICATE -> {
            actions.duplicateActive()
            true
        }
        Command.DELETE -> {
            actions.deleteActive()
            true
        }
        Command.FRAME -> {
            view.frameSelection()
            true
        }
        Command.SELECT_ALL -> {
            state = state.withSelection(state.order.toSet())
            requestRender()
            true
        }
        else -> false
    }

    override val keyActions: List<KeyAction>
        get() = listOf(
            KeyAction(Ditto3dKeys.toolMove) { view.setGizmoMode(GizmoMode.Move) },
            KeyAction(Ditto3dKeys.toolRotate) { view.setGizmoMode(GizmoMode.Rotate) },
            KeyAction(Ditto3dKeys.toolScale) { view.setGizmoMode(GizmoMode.Scale) },
            KeyAction(Ditto3dKeys.sculptToggle) { studio.toggleSculptTool() },
            KeyAction(Ditto3dKeys.frameSelection) { view.frameSelection() },
            KeyAction(Ditto3dKeys.toggleWireframe) { view.toggleWireframeOverlay() },
            KeyAction(Ditto3dKeys.toggleXRay) { view.toggleXRay() },
            KeyAction(Ditto3dKeys.viewFront) { view.snapCamera(ViewPreset.Front) },
            KeyAction(Ditto3dKeys.viewRight) { view.snapCamera(ViewPreset.Right) },
            KeyAction(Ditto3dKeys.viewTop) { view.snapCamera(ViewPreset.Top) },
            KeyAction(Ditto3dKeys.toggleProjection) { view.toggleProjection() },
            KeyAction(Ditto3dKeys.subdivide) { actions.subdivideActive() },
            KeyAction(Ditto3dKeys.selectionBack) {
                state = state.withSelectionBack()
                requestRender()
            },
            KeyAction(Ditto3dKeys.selectionForward) {
                state = state.withSelectionForward()
                requestRender()
            },
        )

    @Composable
    override fun Content(modifier: Modifier) {
        com.isycat.ditto3d.viewport.Ditto3dTheme {
            val hud = when {
                state.activeTool.kind == ActiveToolKind.SculptDraw ->
                    "${Ditto3dStrings.toolSculpt()} · ${activeBrush.name} · ${Ditto3dStrings.brushHintSculpt()}"
                statusText.isNotBlank() -> statusText
                else -> ""
            }
            Box(modifier = modifier.fillMaxSize()) {
                Ditto3dViewport(
                    frameBitmap = frameBitmap,
                    camera = state.camera,
                    headsUpText = hud,
                    interactions = ViewportInteractions(
                        onViewportResize = { w, h ->
                            if (w != viewportWidthPx || h != viewportHeightPx) {
                                viewportWidthPx = w
                                viewportHeightPx = h
                                requestRender()
                            }
                        },
                        onOrbit = { dyaw, dpitch -> view.updateCamera { it.orbit(dyaw, dpitch) } },
                        onPan = { dx, dy -> view.updateCamera { it.pan(dx, dy) } },
                        onZoom = { factor -> view.updateCamera { it.zoom(factor) } },
                        onLookFrom = { cubeView ->
                            view.updateCamera { it.lookFrom(cubeView.x.toFloat(), cubeView.y.toFloat(), cubeView.z.toFloat()) }
                        },
                        onSpinQuarter = { quarters -> view.updateCamera { it.spinQuarter(quarters) } },
                        onPrimaryPick = { nx, ny, shift -> interaction.onPrimaryClick(nx, ny, shift) },
                        onPrimaryPress = { nx, ny, shift, ctrl, alt -> interaction.onPrimaryPress(nx, ny, shift, ctrl, alt) },
                        onPrimaryDrag = { drag -> interaction.onPrimaryDrag(drag) },
                        onPrimaryRelease = { _, _, wasDrag -> interaction.onPrimaryRelease(wasDrag) },
                        onHover = { nx, ny -> interaction.onHover(nx, ny) },
                        onHoverExit = { interaction.onHoverExit() },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
                ViewportActionBar(
                    doc = this@Ditto3dDocument,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                )
            }
        }
    }

    override fun close() {
        materialStack?.close()
        rig?.close()
        actor.close()
    }

    companion object {
        private const val DEFAULT_VIEWPORT_W = 960
        private const val DEFAULT_VIEWPORT_H = 600

        fun stripMnemonic(text: String): String = text.replace("&", "")

        fun createEmpty(context: DocumentContext, titleOverride: String? = null): Ditto3dDocument = Ditto3dDocument(
            context = context,
            initialFile = FilePath.of("Untitled.d3d"),
            isUntitled = true,
            titleOverride = titleOverride,
        )
    }
}

class Ditto3dDocumentActions internal constructor(private val doc: Ditto3dDocument) {
    fun loadInitialPrimitive(kind: String = "cube") {
        doc.context.scope.launch {
            val info = createPrimitiveInfo(kind, kind.replaceFirstChar { it.uppercase() })
            doc.state = doc.state.withAddedObject(info, select = true)
                .let { it.copy(camera = it.camera.frameBounds(info.bounds)) }
            doc.requestRender()
            doc.studio.refreshUvPreview()
        }
    }

    fun addPrimitive(kind: String) {
        doc.context.scope.launch {
            val label = "${kind.replaceFirstChar { it.uppercase() }} ${doc.state.stats.objectCount + 1}"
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
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
            doc.state = doc.state.withAddedObject(info, select = true)
                .let { it.copy(camera = it.camera.frameBounds(info.bounds)) }
            doc.requestRender()
        }
    }

    fun selectObject(id: Long, additive: Boolean = false) {
        val next = if (additive) doc.state.selectedIds + id else setOf(id)
        doc.state = doc.state.withSelection(next, activeId = id)
        doc.requestRender()
        doc.studio.refreshUvPreview()
    }

    fun toggleVisibility(id: Long) {
        val obj = doc.state.objectById(id) ?: return
        val nextVisible = !obj.visible
        doc.state = doc.state.withUpdatedObject(id) { it.copy(visible = nextVisible) }
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene -> scene.setVisible(id, nextVisible) }
            doc.requestRender()
        }
    }

    fun toggleLock(id: Long) {
        doc.state = doc.state.withUpdatedObject(id) { it.copy(locked = !it.locked) }
    }

    fun subdivideActive() {
        runMeshModifier("Subdivide") { scene, id -> scene.edit.subdivideCatmullClark(id, 1) }
    }

    fun applyModifier(kind: String) {
        runMeshModifier(kind) { scene, id ->
            when (kind) {
                "voxel" -> scene.modifiers.voxelRemesh(id)
                "decimate" -> scene.modifiers.decimate(id)
                "solidify" -> scene.modifiers.solidify(id)
                "mirror" -> scene.modifiers.mirror(id)
                "smooth" -> scene.modifiers.smoothVertices(id)
                else -> scene.edit.subdivideCatmullClark(id, 1)
            }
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
                        doc.actor.runOnKernel { it.setVisible(id, false) }
                        doc.requestRender()
                    }
                }

                override fun revert() {
                    doc.state = doc.state.withAddedObject(existing, select = true)
                    doc.context.scope.launch {
                        doc.actor.runOnKernel { it.setVisible(id, existing.visible) }
                        doc.requestRender()
                    }
                }
            },
        )
    }

    private fun runMeshModifier(label: String, op: (com.isycat.ditto3d.kernel.DittoScene, Long) -> Any) {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val summary = doc.actor.runOnKernel { scene ->
                op(scene, id)
                doc.actor.summarizeSync(scene, id)
            }
            applySummary(id, label, summary)
            doc.undo.record(
                object : Edit {
                    override val name: String = label
                    override fun apply() {
                        doc.context.scope.launch {
                            val next = doc.actor.runOnKernel { scene ->
                                scene.history.redo(id)
                                doc.actor.summarizeSync(scene, id)
                            }
                            applySummary(id, label, next)
                        }
                    }

                    override fun revert() {
                        doc.context.scope.launch {
                            val prev = doc.actor.runOnKernel { scene ->
                                scene.history.undo(id)
                                doc.actor.summarizeSync(scene, id)
                            }
                            applySummary(id, "Undo $label", prev)
                        }
                    }
                },
            )
        }
    }

    private fun applySummary(id: Long, label: String, summary: com.isycat.ditto3d.core.MeshSummary) {
        doc.state = doc.state.withUpdatedObject(id) {
            it.copy(
                vertexCount = summary.vertexCount,
                triangleCount = summary.triangleCount,
                edgeCount = summary.edgeCount,
                bounds = summary.bounds,
            )
        }
        doc.statusText = "$label: ${NumberFormatter.count(summary.triangleCount)} tris"
        doc.requestRender()
        doc.studio.refreshUvPreview()
    }

    private suspend fun createPrimitiveInfo(kind: String, name: String): SceneObjectInfo = doc.actor.runOnKernel { scene ->
        val id = when (kind) {
            "sphere" -> scene.primitives.createUvSphere()
            "icosphere" -> scene.primitives.createIcosphere(radius = 1.2f, subdivisions = 4)
            "cylinder" -> scene.primitives.createCylinder()
            "torus" -> scene.primitives.createTorus()
            "grid" -> scene.primitives.createSculptGrid()
            else -> scene.primitives.createCube()
        }
        val summary = doc.actor.summarizeSync(scene, id)
        SceneObjectInfo(
            id = id,
            name = name,
            vertexCount = summary.vertexCount,
            triangleCount = summary.triangleCount,
            edgeCount = summary.edgeCount,
            bounds = summary.bounds,
        )
    }
}

class Ditto3dViewActions internal constructor(private val doc: Ditto3dDocument) {
    fun setGizmoMode(mode: GizmoMode) {
        doc.state = doc.state.copy(gizmoMode = mode, activeTool = ActiveToolState())
        doc.requestRender()
    }

    fun updateShading(shading: ShadingMode) {
        doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(shading = shading))
        doc.requestRender()
    }

    fun setChannelSolo(solo: PbrChannelSolo) {
        doc.channelSolo = solo
        doc.requestRender()
    }

    fun toggleGrid() {
        doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(showGrid = !doc.state.viewportPrefs.showGrid))
        doc.requestRender()
    }

    fun toggleWireframeOverlay() {
        doc.state = doc.state.copy(
            viewportPrefs = doc.state.viewportPrefs.copy(showWireframeOverlay = !doc.state.viewportPrefs.showWireframeOverlay),
        )
        doc.requestRender()
    }

    fun toggleXRay() {
        val next = if (doc.state.viewportPrefs.shading == ShadingMode.XRay) ShadingMode.StudioPbr else ShadingMode.XRay
        updateShading(next)
    }

    fun toggleProjection() {
        val next = if (doc.state.camera.projection == ProjectionMode.Perspective) {
            ProjectionMode.Orthographic
        } else {
            ProjectionMode.Perspective
        }
        doc.state = doc.state.copy(
            camera = doc.state.camera.copy(projection = next),
            viewportPrefs = doc.state.viewportPrefs.copy(projection = next),
        )
        doc.requestRender()
    }

    fun frameSelection() {
        val targetBounds = doc.state.activeObject()?.bounds
            ?: doc.state.order.firstOrNull()?.let { doc.state.objectById(it)?.bounds }
            ?: return
        doc.state = doc.state.copy(camera = doc.state.camera.frameBounds(targetBounds))
        doc.requestRender()
    }

    fun snapCamera(preset: ViewPreset) {
        doc.state = doc.state.copy(camera = doc.state.camera.snapTo(preset))
        doc.requestRender()
    }

    fun updateCamera(transform: (OrbitCamera) -> OrbitCamera) {
        doc.state = doc.state.copy(camera = transform(doc.state.camera))
        doc.requestRender()
    }
}

/**
 * Creative-suite operations backed directly by `dittomesh`: Sculpting, UV, Material Layer Stack,
 * Skeleton rigging, and Geometry Node Graph evaluation.
 */
class Ditto3dStudioActions internal constructor(private val doc: Ditto3dDocument) {
    fun toggleSculptTool() {
        val next = if (doc.state.activeTool.kind == ActiveToolKind.SculptDraw) {
            doc.sculptCursor = null
            ActiveToolState()
        } else {
            ActiveToolState(kind = ActiveToolKind.SculptDraw)
        }
        doc.state = doc.state.copy(activeTool = next)
        doc.requestRender()
    }

    fun selectBrush(kind: BrushKind) {
        doc.activeBrush = kind
        doc.state = doc.state.copy(activeTool = ActiveToolState(kind = ActiveToolKind.SculptDraw))
        doc.requestRender()
    }

    fun runUvAction(action: String) {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                when (action) {
                    "seams" -> scene.uv.autoSeams(id)
                    "unwrap" -> scene.uv.unwrapSlim(id)
                    "smart" -> scene.uv.smartProject(id)
                    "pack" -> scene.uv.packUdim(id)
                }
            }
            refreshUvPreview()
            doc.requestRender()
        }
    }

    fun refreshUvPreview() {
        val id = doc.state.activeObjectId ?: return
        val backdrop = doc.texturesByMesh[id]?.firstOrNull()?.baseColor
        doc.context.scope.launch {
            val bitmap = doc.actor.runOnKernel { scene ->
                val uvOverlay = scene.surface.syncUvOverlay(id)
                UvCanvasRenderer.render(UV_PREVIEW_PX, uvOverlay, backdrop)
            }
            doc.uvBitmap = bitmap
        }
    }

    fun addMaterialLayer(fill: Boolean) {
        doc.context.scope.launch {
            val layer = doc.actor.runOnKernel { scene ->
                val stack = doc.materialStack ?: scene.studio.createMaterialStack().also { doc.materialStack = it }
                val id = if (fill) {
                    stack.addFillLayer(FILL_R, FILL_G, FILL_B)
                } else {
                    stack.addPaintLayer()
                }
                stack.evaluateDirty()
                val label = if (fill) "Fill Layer ${doc.materialLayers.size + 1}" else "Paint Layer ${doc.materialLayers.size + 1}"
                MaterialLayerItem(id = id, name = label, kind = if (fill) "Fill" else "Paint")
            }
            doc.materialLayers = listOf(layer) + doc.materialLayers
        }
    }

    fun toggleMaterialLayer(layerId: Int) {
        val updated = doc.materialLayers.map {
            if (it.id == layerId) it.copy(visible = !it.visible) else it
        }
        doc.materialLayers = updated
        val target = updated.firstOrNull { it.id == layerId } ?: return
        doc.context.scope.launch {
            doc.actor.runOnKernel {
                doc.materialStack?.setLayerVisible(layerId, target.visible, target.opacity)
                doc.materialStack?.evaluateDirty()
            }
        }
    }

    fun bakeMaterialMaps() {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val ok = doc.actor.runOnKernel { scene ->
                val stack = doc.materialStack ?: scene.studio.createMaterialStack().also { doc.materialStack = it }
                stack.bakeMeshMaps(id)
            }
            doc.statusText = if (ok) "Mesh maps baked" else "Bake failed"
        }
    }

    fun addSkeletonBone() {
        doc.context.scope.launch {
            val parentIdx = doc.skeletonBones.lastOrNull()?.id ?: -1
            val yBase = doc.skeletonBones.size * BONE_STEP_Y
            val boneId = doc.actor.runOnKernel { scene ->
                val rig = doc.rig ?: scene.studio.createRig().also { doc.rig = it }
                rig.addBone(parentIdx, floatArrayOf(0f, yBase, 0f), floatArrayOf(0f, yBase + BONE_STEP_Y, 0f)).toInt()
            }
            doc.skeletonBones = doc.skeletonBones + SkeletonBoneItem(boneId, "Bone ${boneId + 1}", parentIdx)
        }
    }

    fun bindSkinWeights() {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val ok = doc.actor.runOnKernel { scene ->
                val rig = doc.rig ?: return@runOnKernel false
                rig.computeHeatWeights(id) && rig.evaluateAndSkin(id, useDqs = true)
            }
            doc.statusText = if (ok) "Skin bound" else "Add a bone first"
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
                SceneObjectInfo(
                    id = id,
                    name = when (preset) {
                        "helix" -> Ditto3dStrings.nodeHelixPipe()
                        "scatter" -> Ditto3dStrings.nodeScatterCubes()
                        else -> Ditto3dStrings.nodeNoiseSphere()
                    },
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
            doc.state = doc.state.withAddedObject(info, select = true)
                .let { it.copy(camera = it.camera.frameBounds(info.bounds)) }
            doc.requestRender()
            refreshUvPreview()
        }
    }

    private companion object {
        const val UV_PREVIEW_PX = 256
        const val FILL_R = 0.65f
        const val FILL_G = 0.52f
        const val FILL_B = 0.42f
        const val BONE_STEP_Y = 0.5f
    }
}

fun Ditto3dDocument.updateBrushPrefs(transform: (BrushPreferencesState) -> BrushPreferencesState) {
    state = state.copy(brushPrefs = transform(state.brushPrefs))
    sculptCursor = sculptCursor?.copy(radius = state.brushPrefs.radius)
    requestRender()
}
