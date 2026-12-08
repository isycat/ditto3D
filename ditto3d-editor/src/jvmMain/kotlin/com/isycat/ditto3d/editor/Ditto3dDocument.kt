package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.ViewPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.RenderMeshInput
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

/**
 * Standard [EditorDocument] backed by a dedicated [JvmSceneActor] (`dittomesh` off-heap scene).
 *
 * All native geometry ops, FBX/GLB imports, raycasts, and viewport rasterization run off the UI thread.
 */
class Ditto3dDocument(
    internal val context: DocumentContext,
    initialFile: FilePath,
    private val isUntitled: Boolean,
    private val titleOverride: String? = null,
) : EditorDocument {
    internal val actor = JvmSceneActor()
    private val renderer = ViewportRenderer()

    var filePath: FilePath by mutableStateOf(initialFile)
        internal set

    var state: SceneDocumentState by mutableStateOf(SceneDocumentState())
        internal set

    var frameBitmap: ImageBitmap? by mutableStateOf(null)
        private set

    var statusText: String by mutableStateOf(Ditto3dStrings.statusReady())
        internal set

    private var viewportWidthPx: Int = DEFAULT_VIEWPORT_W
    private var viewportHeightPx: Int = DEFAULT_VIEWPORT_H

    val actions: Ditto3dDocumentActions = Ditto3dDocumentActions(this)
    val view: Ditto3dViewActions = Ditto3dViewActions(this)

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

    suspend fun loadBytesSync(extension: String, name: String, bytes: ByteArray) {
        statusText = Ditto3dStrings.statusLoading()
        val imported = actor.runOnKernel { scene ->
            val id = scene.interchange.importBytes(extension, bytes)
            check(id > 0L) { "Failed to import .$extension file: $name" }
            val summary = actor.summarizeSync(scene, id)
            SceneObjectInfo(
                id = id,
                name = name,
                vertexCount = summary.vertexCount,
                triangleCount = summary.triangleCount,
                edgeCount = summary.edgeCount,
                bounds = summary.bounds,
            )
        }
        state = state.withAddedObject(imported, select = true)
            .let { it.copy(camera = it.camera.frameBounds(imported.bounds)) }
        statusText = Ditto3dStrings.statusReady()
        requestRender()
    }

    fun requestRender() {
        val ticket = actor.nextRevision()
        val snapshotState = state
        val w = viewportWidthPx
        val h = viewportHeightPx
        context.scope.launch {
            val bitmap = actor.runLatest(ticket) { scene ->
                val inputs = snapshotState.order.mapNotNull { id ->
                    val info = snapshotState.objectById(id) ?: return@mapNotNull null
                    if (!info.visible) return@mapNotNull null
                    val rv = scene.views.syncRenderView(id)
                    val ov = if (snapshotState.viewportPrefs.showWireframeOverlay ||
                        snapshotState.viewportPrefs.shading == ShadingMode.Wireframe
                    ) {
                        scene.views.syncEditOverlay(id)
                    } else {
                        null
                    }
                    RenderMeshInput(id = id, renderView = rv, overlayView = ov, selected = id in snapshotState.selectedIds)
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
            "${active.name}  •  ${NumberFormatter.count(active.triangleCount)} tris"
        } else {
            statusText
        }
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
            onPrimaryPick = { nx, ny, shift -> pickAt(nx, ny, shift) },
            modifier = modifier,
        )
    }

    private fun pickAt(normX: Float, normY: Float, additive: Boolean) {
        val aspect = viewportWidthPx.toFloat() / viewportHeightPx.toFloat().coerceAtLeast(1f)
        val ray = state.camera.screenRay(normX, normY, aspect)
        context.scope.launch {
            val hit = actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            }
            if (hit != null && hit.meshId in state.objectsById) {
                actions.selectObject(hit.meshId, additive = additive)
            } else if (!additive) {
                state = state.withSelection(emptySet())
                requestRender()
            }
        }
    }

    override fun close() {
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
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val summary = doc.actor.runOnKernel { scene ->
                scene.edit.subdivideCatmullClark(id, 1)
                doc.actor.summarizeSync(scene, id)
            }
            doc.state = doc.state.withUpdatedObject(id) {
                it.copy(
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
            doc.requestRender()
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
    fun updateShading(shading: ShadingMode) {
        doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(shading = shading))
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
