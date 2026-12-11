package com.isycat.dittomat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.lookFrom
import com.isycat.ditto3d.core.spinQuarter
import com.isycat.ditto3d.viewport.DirectViewportBridge
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.GpuViewportThread
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import com.isycat.dittomat.i18n.DittoMatStrings
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.ui.Icons
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack

enum class MatPreviewShape { Sphere, Torus }

/**
 * Substance-style `.dittomat` material document with live GPU PBR shader-ball preview,
 * non-destructive layer stack, Smart Groups, and live sync back to `ditto3D`'s Paint mode.
 */
class DittoMatDocument(
    internal val context: DocumentContext,
    initialFile: FilePath,
    private val isUntitled: Boolean,
    initialData: DittoMatData,
    private val onLiveChanged: (DittoMatData, PbrTextureSet) -> Unit = { _, _ -> },
) : EditorDocument {
    private val actor = JvmSceneActor()
    internal val directViewport: DirectViewportBridge = DirectViewportBridge()
    private val gpuThread = GpuViewportThread(actor.nativeLock, directViewport)
    private var previewMeshId: Long = 0L
    private var previewWidth: Int = DEFAULT_PREVIEW_W
    private var previewHeight: Int = DEFAULT_PREVIEW_H

    var filePath: FilePath by mutableStateOf(initialFile)
        internal set

    var data: DittoMatData by mutableStateOf(initialData)
        internal set

    var selectedLayerId: String? by mutableStateOf(initialData.layers.firstOrNull()?.id)
        internal set

    var previewShape: MatPreviewShape by mutableStateOf(MatPreviewShape.Sphere)
        internal set

    var channelSolo: PbrChannelSolo by mutableStateOf(PbrChannelSolo.Lit)
        internal set

    var customSoloChannel: String? by mutableStateOf(null)
        internal set

    var camera: OrbitCamera by mutableStateOf(OrbitCamera(distance = PREVIEW_CAMERA_DIST))
        internal set

    var previewBitmap: ImageBitmap? by mutableStateOf(null)
        private set

    val hasRenderedFrame: Boolean get() = directViewport.currentFrame != null || previewBitmap != null

    @Volatile
    private var directMeshInputs: List<RenderMeshInput> = emptyList()

    var statusText: String by mutableStateOf("")
        internal set

    private var evaluatedTextures: PbrTextureSet = DittoMatEvaluator.evaluate(initialData)

    init {
        rebuildPreviewMesh(MatPreviewShape.Sphere)
    }

    override val file: FilePath get() = filePath
    override val untitled: Boolean get() = isUntitled
    override val title: String get() = data.name.ifBlank { DittoMatStrings.matUntitled() }
    override val icon: ImageVector get() = Icons.Layers
    private var undoRevision by mutableIntStateOf(0)
    override val undo: UndoStack = UndoStack().apply { onChange = { undoRevision++ } }
    override val dirty: Boolean get() = undoRevision >= 0 && undo.isDirty

    override fun save() {
        val snap = snapshot()
        context.scope.launch {
            snap.write(context.files, filePath)
            snap.savedAs(filePath)
            statusText = DittoMatStrings.matSaved()
        }
    }

    override fun snapshot(): DocumentSnapshot = object : DocumentSnapshot {
        override suspend fun write(files: FileStore, file: FilePath) {
            files.write(file, data.toJson().encodeToByteArray())
        }

        override fun savedAs(file: FilePath) {
            filePath = file
            undo.markSaved()
        }
    }

    fun selectedLayer(): MatLayer? = findMatLayer(data.layers, selectedLayerId)

    fun setShape(shape: MatPreviewShape) {
        if (previewShape == shape) return
        previewShape = shape
        rebuildPreviewMesh(shape)
    }

    fun setSolo(solo: PbrChannelSolo) {
        customSoloChannel = null
        channelSolo = solo
        recomputeMaterial()
    }

    fun updateCamera(transform: (OrbitCamera) -> OrbitCamera) {
        camera = transform(camera)
        if (directMeshInputs.isNotEmpty()) {
            submitPreviewGpu(asyncPbo = true)
            return
        }
        requestPreviewRender()
    }

    fun onPreviewResize(width: Int, height: Int) {
        if (width == previewWidth && height == previewHeight) return
        previewWidth = width
        previewHeight = height
        if (directMeshInputs.isNotEmpty()) {
            submitPreviewGpu(asyncPbo = false)
            return
        }
        requestPreviewRender()
    }

    fun addLayer(kind: MatLayerKind) {
        val nextIdx = data.layers.size + 1
        val newLayer = when (kind) {
            MatLayerKind.Generator -> MatLayer(
                id = "layer-$nextIdx-${System.nanoTime()}",
                name = "Edge Wear $nextIdx",
                kind = MatLayerKind.Generator,
                opacity = 0.45f,
                baseR = 0.84f,
                baseG = 0.80f,
                baseB = 0.90f,
                roughness = 0.30f,
                generator = MatGeneratorKind.EdgeWear,
                scale = 8f,
            )
            MatLayerKind.SmartGroup -> MatLayer(
                id = "group-$nextIdx-${System.nanoTime()}",
                name = "Smart Group $nextIdx",
                kind = MatLayerKind.SmartGroup,
                children = listOf(
                    MatLayer(
                        id = "child-$nextIdx-${System.nanoTime()}",
                        name = "Group Base",
                        kind = MatLayerKind.Fill,
                        baseR = 0.52f,
                        baseG = 0.48f,
                        baseB = 0.86f,
                        roughness = 0.35f,
                    ),
                ),
            )
            else -> MatLayer(
                id = "layer-$nextIdx-${System.nanoTime()}",
                name = "${kind.name} Layer $nextIdx",
                kind = kind,
                baseR = 0.62f,
                baseG = 0.56f,
                baseB = 0.88f,
                roughness = 0.42f,
            )
        }
        applyDataEdit("Add ${newLayer.name}", data.copy(layers = data.layers + newLayer), newLayer.id)
    }

    fun updateSelectedLayer(transform: (MatLayer) -> MatLayer) {
        val id = selectedLayerId ?: return
        val updated = mapMatLayer(data.layers, id, transform)
        applyDataEdit("Edit Material Layer", data.copy(layers = updated), id)
    }

    fun exportSelectedSmartGroup(): DittoMatData {
        val chosen = selectedLayerId?.let { data.extractSmartGroup(it) }
            ?: data.asSmartGroupMaterial("${data.name} Smart Group")
        DittoMatRegistry.register(chosen)
        val bridge = DittoMatBridge(context)
        bridge.openMaterialEditor(chosen, onLiveChanged)
        return chosen
    }

    internal fun applyDataEdit(label: String, next: DittoMatData, nextSelected: String?) {
        val prev = data
        val prevSelected = selectedLayerId
        undo.perform(
            object : Edit {
                override val name: String = label
                override fun apply() {
                    data = next
                    selectedLayerId = nextSelected
                    recomputeMaterial()
                }

                override fun revert() {
                    data = prev
                    selectedLayerId = prevSelected
                    recomputeMaterial()
                }
            },
        )
    }

    internal fun recomputeMaterial() {
        val snapshot = data
        val customSolo = customSoloChannel
        context.scope.launch {
            val tex = actor.runOnKernel { DittoMatEvaluator.evaluate(snapshot, soloCustomChannel = customSolo) }
            evaluatedTextures = tex
            DittoMatRegistry.register(snapshot)
            if (customSolo == null) onLiveChanged(snapshot, tex)
            requestPreviewRender()
        }
    }

    private fun rebuildPreviewMesh(shape: MatPreviewShape) {
        context.scope.launch {
            previewMeshId = actor.runOnKernel { scene ->
                when (shape) {
                    MatPreviewShape.Sphere -> scene.primitives.createUvSphere(radius = 1.15f, segments = 48, rings = 32)
                    MatPreviewShape.Torus -> scene.primitives.createTorus(majorRadius = 0.9f, minorRadius = 0.36f)
                }
            }
            requestPreviewRender()
        }
    }

    private fun requestPreviewRender() {
        val meshId = previewMeshId
        if (meshId <= 0L) return
        val ticket = actor.nextRevision()
        val tex = evaluatedTextures
        context.scope.launch {
            val inputs = actor.runLatest(ticket) { scene ->
                val srv = scene.surface.syncSurfaceRenderView(meshId)
                listOf(RenderMeshInput(meshId, srv, selected = false, materialTextures = listOf(tex)))
            } ?: return@launch
            directMeshInputs = inputs
            submitPreviewGpu(asyncPbo = false)
        }
    }

    private fun submitPreviewGpu(asyncPbo: Boolean) {
        gpuThread.submit(asyncPbo = asyncPbo) {
            ViewportRenderRequest(
                width = previewWidth,
                height = previewHeight,
                camera = camera,
                meshes = directMeshInputs,
                shading = ShadingMode.StudioPbr,
                showGrid = false,
                channelSolo = channelSolo,
            )
        }
    }

    @Composable
    override fun Content(modifier: Modifier) {
        Ditto3dTheme {
            DittoMatWorkspace(doc = this, modifier = modifier)
        }
    }

    override fun close() {
        runCatching { gpuThread.close() }
        actor.close()
    }

    companion object {
        private const val DEFAULT_PREVIEW_W = 640
        private const val DEFAULT_PREVIEW_H = 560
        private const val PREVIEW_CAMERA_DIST = 3.4f
    }
}

private fun findMatLayer(layers: List<MatLayer>, id: String?): MatLayer? {
    if (id == null) return null
    for (layer in layers) {
        if (layer.id == id) return layer
        findMatLayer(layer.children, id)?.let { return it }
    }
    return null
}

private fun mapMatLayer(layers: List<MatLayer>, id: String, fn: (MatLayer) -> MatLayer): List<MatLayer> = layers.map { layer ->
    when {
        layer.id == id -> fn(layer)
        layer.children.isNotEmpty() -> layer.copy(children = mapMatLayer(layer.children, id, fn))
        else -> layer
    }
}

private fun removeMatLayer(layers: List<MatLayer>, id: String): List<MatLayer> = layers.mapNotNull { layer ->
    when {
        layer.id == id -> null
        layer.children.isNotEmpty() -> layer.copy(children = removeMatLayer(layer.children, id))
        else -> layer
    }
}

fun DittoMatDocument.toggleLayerVisible(id: String) {
    val updated = mapMatLayer(data.layers, id) { it.copy(visible = !it.visible) }
    applyDataEdit("Toggle Layer Visibility", data.copy(layers = updated), selectedLayerId)
}

fun DittoMatDocument.setCustomSolo(name: String?) {
    customSoloChannel = name
    if (name != null) channelSolo = PbrChannelSolo.BaseColor
    recomputeMaterial()
}

fun DittoMatDocument.addCustomChannel(name: String) {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || data.customChannels.any { it.name.equals(trimmed, ignoreCase = true) }) return
    applyDataEdit("Add Channel $trimmed", data.copy(customChannels = data.customChannels + CustomChannelDef(trimmed)), selectedLayerId)
}

fun DittoMatDocument.removeSelectedLayer() {
    val id = selectedLayerId ?: return
    val next = removeMatLayer(data.layers, id)
    applyDataEdit("Delete Layer", data.copy(layers = next), next.firstOrNull()?.id)
}

fun DittoMatDocument.duplicateSelectedLayer() {
    val src = selectedLayer() ?: return
    val copy = src.copy(id = "layer-dup-${System.nanoTime()}", name = "${src.name} Copy")
    applyDataEdit("Duplicate ${src.name}", data.copy(layers = data.layers + copy), copy.id)
}

fun DittoMatDocument.setAlignment(alignment: MatAlignment) {
    if (data.alignment == alignment) return
    applyDataEdit("Set Alignment ${alignment.name}", data.copy(alignment = alignment), selectedLayerId)
}
