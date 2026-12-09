package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.ActiveToolKind
import com.isycat.ditto3d.core.ActiveToolState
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
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.DittoSceneRig
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.UvCanvasRenderer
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

    var statusText: String by mutableStateOf(Ditto3dStrings.statusReady())
        internal set

    private var viewportWidthPx: Int = DEFAULT_VIEWPORT_W
    private var viewportHeightPx: Int = DEFAULT_VIEWPORT_H

    val actions: Ditto3dDocumentActions = Ditto3dDocumentActions(this)
    val view: Ditto3dViewActions = Ditto3dViewActions(this)
    val studio: Ditto3dStudioActions = Ditto3dStudioActions(this)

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
        statusText = Ditto3dStrings.statusReady()
        requestRender()
        studio.refreshUvPreview()
    }

    fun requestRender() {
        val ticket = actor.nextRevision()
        val snapshotState = state
        val solo = channelSolo
        val texMap = texturesByMesh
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
                val gizmoOrigin = snapshotState.activeObject()?.bounds?.center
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
        val active = state.activeObject()
        val hud = if (active != null) {
            val modeLabel = if (state.activeTool.isOpen) "  •  ${state.activeTool.kind.name}" else ""
            "${active.name}  •  ${NumberFormatter.count(active.triangleCount)} tris$modeLabel"
        } else {
            statusText
        }
        Box(modifier = modifier.fillMaxSize()) {
            Ditto3dViewport(
                frameBitmap = frameBitmap,
                camera = state.camera,
                headsUpText = hud,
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
                onSnapView = { preset -> view.snapCamera(preset) },
                onPrimaryPick = { nx, ny, shift -> onViewportPrimaryClick(nx, ny, shift) },
                modifier = Modifier.fillMaxSize(),
            )
            ViewportActionBar(
                doc = this@Ditto3dDocument,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            )
        }
    }

    private fun onViewportPrimaryClick(normX: Float, normY: Float, additive: Boolean) {
        val aspect = viewportWidthPx.toFloat() / viewportHeightPx.toFloat().coerceAtLeast(1f)
        val ray = state.camera.screenRay(normX, normY, aspect)
        val sculpting = state.activeTool.kind == ActiveToolKind.SculptDraw
        val brush = activeBrush
        val radius = state.brushPrefs.radius
        val strength = state.brushPrefs.strength
        context.scope.launch {
            val hit = actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            }
            if (hit != null && sculpting) {
                val targetId = hit.meshId
                actor.runOnKernel { scene ->
                    scene.setMode(targetId, MeshMode.Sculpt)
                    scene.sculpt.beginStroke(targetId, brush, hit.hit.posX, hit.hit.posY, hit.hit.posZ)
                    scene.sculpt.dab(
                        targetId,
                        DabPoint(hit.hit.posX, hit.hit.posY, hit.hit.posZ, hit.hit.normX, hit.hit.normY, hit.hit.normZ),
                        BrushDabParams(kind = brush, radius = radius, strength = strength),
                    )
                    scene.sculpt.endStroke(targetId)
                }
                undo.record(
                    object : Edit {
                        override val name: String = "Sculpt ${brush.name}"
                        override fun apply() {
                            context.scope.launch {
                                actor.runOnKernel { it.history.redo(targetId) }
                                requestRender()
                            }
                        }

                        override fun revert() {
                            context.scope.launch {
                                actor.runOnKernel { it.history.undo(targetId) }
                                requestRender()
                            }
                        }
                    },
                )
                requestRender()
            } else if (hit != null && hit.meshId in state.objectsById) {
                actions.selectObject(hit.meshId, additive = additive)
                studio.refreshUvPreview()
            } else if (!additive) {
                state = state.withSelection(emptySet())
                requestRender()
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

@Composable
private fun ViewportActionBar(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = toolkit.ui.LocalColors.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.panel.copy(alpha = 0.92f))
            .border(1.dp, colors.border, shape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionBarChip(Ditto3dStrings.toolSelect(), doc.state.gizmoMode == GizmoMode.Select && !doc.state.activeTool.isOpen) {
            doc.view.setGizmoMode(GizmoMode.Select)
        }
        ActionBarChip(Ditto3dStrings.toolMove(), doc.state.gizmoMode == GizmoMode.Move) {
            doc.view.setGizmoMode(GizmoMode.Move)
        }
        ActionBarChip(Ditto3dStrings.toolRotate(), doc.state.gizmoMode == GizmoMode.Rotate) {
            doc.view.setGizmoMode(GizmoMode.Rotate)
        }
        ActionBarChip(Ditto3dStrings.toolScale(), doc.state.gizmoMode == GizmoMode.Scale) {
            doc.view.setGizmoMode(GizmoMode.Scale)
        }
        ActionBarChip(Ditto3dStrings.toolSculpt(), doc.state.activeTool.kind == ActiveToolKind.SculptDraw) {
            doc.studio.toggleSculptTool()
        }
        ActionBarChip(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionSubdivide()), selected = false) {
            doc.actions.subdivideActive()
        }
        ActionBarChip(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionFrameSelection()), selected = false) {
            doc.view.frameSelection()
        }
    }
}

@Composable
private fun ActionBarChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = toolkit.ui.LocalColors.current
    val type = toolkit.ui.LocalType.current
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.accent else colors.panelRaised)
            .border(1.dp, if (selected) colors.accentStrong else colors.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        BasicText(text = label, style = type.small.copy(color = colors.text))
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
            ActiveToolState()
        } else {
            ActiveToolState(kind = ActiveToolKind.SculptDraw)
        }
        doc.state = doc.state.copy(activeTool = next)
    }

    fun selectBrush(kind: BrushKind) {
        doc.activeBrush = kind
        doc.state = doc.state.copy(activeTool = ActiveToolState(kind = ActiveToolKind.SculptDraw))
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
