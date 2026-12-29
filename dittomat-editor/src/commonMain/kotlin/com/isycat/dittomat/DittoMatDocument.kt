@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package com.isycat.dittomat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.kernel.MatGraphCancel
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.GraphPlace
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.TwoViews
import com.isycat.dittomat.i18n.DittoMatStrings
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.ui.Icons
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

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
    private val inLibrary: Boolean = true,
    private val onLiveChanged: (DittoMatData, PbrTextureSet?) -> Unit = { _, _ -> },
) : EditorDocument {
    private val preview = materialPreview()
    internal val directViewport get() = preview.presentation
    internal val redraw = Channel<Unit>(Channel.CONFLATED)
    private var materialRevision = 0L

    /** Stops the preview evaluation that is running, if any. */
    private var evaluation: MatGraphCancel? = null
    private var shownAt = TimeSource.Monotonic.markNow()
    private var previewWidth: Int = DEFAULT_PREVIEW_W
    private var previewHeight: Int = DEFAULT_PREVIEW_H

    var filePath: FilePath by mutableStateOf(initialFile)
        internal set

    var data: DittoMatData by mutableStateOf(initialData)
        internal set

    var selectedLayerId: String? by mutableStateOf(initialData.layers.firstOrNull()?.id)
        internal set

    var selectedGraphNodeId: Int? by mutableStateOf(initialData.graph?.nodes?.firstOrNull()?.id)
        internal set

    /** The nested graphs that were opened to reach the one on the canvas, outermost first. */
    internal var graphPath: List<Int> by mutableStateOf(emptyList())

    /** What the import of this material could not carry over. */
    internal var importNotes: List<MatImportNote> by mutableStateOf(emptyList())

    var previewShape: MatPreviewShape by mutableStateOf(MatPreviewShape.Sphere)
        internal set

    var channelSolo: PbrChannelSolo by mutableStateOf(PbrChannelSolo.Lit)
        internal set

    var customSoloChannel: String? by mutableStateOf(null)
        internal set

    var camera: OrbitCamera by mutableStateOf(OrbitCamera(distance = PREVIEW_CAMERA_DIST))
        internal set

    val hasRenderedFrame get() = preview.hasRenderedFrame

    /** Which of the node graph and the material fills the window, while the graph is in use. */
    internal val graphViews = TwoViews("graph")
    internal val graphPlace = GraphPlace()

    /** The material and its textures as the scene and the library last got them. There are no textures from a channel shown alone. */
    private var shared: Pair<DittoMatData, PbrTextureSet?> = initialData to null

    private val previewJob = context.scope.launch {
        val meshes = mutableMapOf<MatPreviewShape, Long>()
        var revision = -1L
        var textures = PbrTextureSet()
        redraw.trySend(Unit)
        while (redraw.receiveCatching().isSuccess) {
            if (materialRevision != revision) {
                val requested = materialRevision
                val snapshot = data
                val solo = customSoloChannel
                val cancel = MatGraphCancel()
                evaluation = cancel
                SubstanceMaps.prepare(snapshot, DittoMatEvaluator.DEFAULT_PREVIEW_SIZE)
                val result = preview.evaluate(snapshot, solo, cancel)
                evaluation = null
                if (cancel.cancelled) continue
                shownAt = TimeSource.Monotonic.markNow()
                revision = requested
                textures = result
                if (requested > 0 && requested == materialRevision) share(snapshot, textures.takeIf { solo == null })
            }
            val shape = previewShape
            val mesh = meshes.getOrPut(shape) {
                when (shape) {
                    MatPreviewShape.Sphere -> preview.quadSphere(1.15f, 16)
                    MatPreviewShape.Torus -> preview.torus(0.9f, 0.36f, 32, 16)
                }
            }
            preview.render(mesh, textures, MaterialView(previewWidth, previewHeight, camera, channelSolo))
        }
    }

    private fun share(material: DittoMatData, textures: PbrTextureSet?) {
        if (material === shared.first && (textures == null || shared.second != null)) return
        shared = material to textures
        if (inLibrary) DittoMatRegistry.register(material)
        onLiveChanged(material, textures)
    }

    override val file: FilePath get() = filePath
    override val untitled: Boolean get() = isUntitled
    override val title: String get() = data.name.ifBlank { DittoMatStrings.matUntitled() }
    override val icon: ImageVector get() = Icons.Layers
    private var undoRevision by mutableIntStateOf(0)
    internal var recoveredUnsaved by mutableStateOf(false)
    override val undo: UndoStack = UndoStack().apply { onChange = { undoRevision++ } }
    override val dirty: Boolean get() = recoveredUnsaved || (undoRevision >= 0 && undo.isDirty)

    override fun snapshot(): DocumentSnapshot = object : DocumentSnapshot {
        private var written: DittoMatData? = null

        override suspend fun write(files: FileStore, file: FilePath) {
            val current = data
            files.write(file, current.toJson().encodeToByteArray())
            written = current
        }

        override fun savedAs(file: FilePath) {
            filePath = file
            recoveredUnsaved = false
            // An edit made while the file was written is not in it.
            if (written === data) undo.markSaved() else undo.markUnsaved()
        }
    }

    fun selectedLayer(): MatLayer? = findMatLayer(data.layers, selectedLayerId)

    fun setShape(shape: MatPreviewShape) {
        if (previewShape == shape) return
        previewShape = shape
        redraw.trySend(Unit)
    }

    fun updateCamera(transform: (OrbitCamera) -> OrbitCamera) {
        camera = transform(camera)
        redraw.trySend(Unit)
    }

    internal val previewAspect: Float get() = previewWidth.toFloat() / previewHeight

    fun onPreviewResize(width: Int, height: Int) {
        if (width == previewWidth && height == previewHeight) return
        previewWidth = width
        previewHeight = height
        redraw.trySend(Unit)
    }

    fun addLayer(kind: MatLayerKind) {
        val nextIdx = data.layers.size + 1
        val newLayer = when (kind) {
            MatLayerKind.Generator -> MatLayer(
                id = "layer-$nextIdx-${Uuid.random()}",
                name = "Edge wear $nextIdx",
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
                id = "group-$nextIdx-${Uuid.random()}",
                name = "Smart group $nextIdx",
                kind = MatLayerKind.SmartGroup,
                children = listOf(
                    MatLayer(
                        id = "child-$nextIdx-${Uuid.random()}",
                        name = "Group base",
                        kind = MatLayerKind.Fill,
                        baseR = 0.52f,
                        baseG = 0.48f,
                        baseB = 0.86f,
                        roughness = 0.35f,
                    ),
                ),
            )
            else -> MatLayer(
                id = "layer-$nextIdx-${Uuid.random()}",
                name = "${kind.name} layer $nextIdx",
                kind = kind,
                baseR = 0.62f,
                baseG = 0.56f,
                baseB = 0.88f,
                roughness = 0.42f,
            )
        }
        applyDataEdit("Add ${newLayer.name}", data.copy(layers = data.layers + newLayer), newLayer.id)
    }

    /** Changes that a drag of one control makes in a row give the same [setting], and become one undo step up to [finishEdit]. */
    fun updateSelectedLayer(setting: String? = null, transform: (MatLayer) -> MatLayer) {
        val id = selectedLayerId ?: return
        val updated = mapMatLayer(data.layers, id, transform)
        applyDataEdit("Edit material layer", data.copy(layers = updated), id, mergeKey = setting?.let { "layer-$id-$it" })
    }

    fun exportSelectedSmartGroup(): DittoMatData {
        val chosen = selectedLayerId?.let { data.extractSmartGroup(it) }
            ?: data.asSmartGroupMaterial("${data.name} smart group")
        DittoMatRegistry.register(chosen)
        val bridge = DittoMatBridge(context)
        bridge.openMaterialEditor(chosen, onUpdated = onLiveChanged)
        return chosen
    }

    /** Edits in a row with the same [mergeKey] become one undo step, until [finishEdit]. */
    internal fun applyDataEdit(label: String, next: DittoMatData, nextSelected: String?, mergeKey: String? = null) {
        if (mergeKey == null) {
            finishEdit()
        } else if (!editing) {
            undo.beginGesture()
        }
        editing = mergeKey != null
        undo.perform(DataEdit(label, State(data, selectedLayerId), State(next, nextSelected), mergeKey))
    }

    /** Ends a slider drag or a similar series of edits. */
    internal fun finishEdit() {
        if (editing) undo.endGesture()
        editing = false
    }

    private var editing = false

    private class State(val data: DittoMatData, val selectedLayerId: String?)

    private fun show(state: State) {
        data = state.data
        selectedLayerId = state.selectedLayerId
        recomputeMaterial()
    }

    private inner class DataEdit(
        override val name: String,
        private val before: State,
        private var after: State,
        private val mergeKey: String?,
    ) : Edit {
        override fun apply() = show(after)

        override fun revert() = show(before)

        override fun continues(next: Edit): Boolean = mergeKey != null && next is DataEdit && next.mergeKey == mergeKey

        override fun absorb(next: Edit): Boolean {
            val merged = continues(next)
            if (merged && next is DataEdit) after = next.after
            return merged
        }
    }

    internal fun recomputeMaterial() {
        materialRevision++
        // An outdated evaluation still finishes when the preview has not changed for a while, so that it keeps
        // moving during a long drag.
        if (shownAt.elapsedNow() < MAX_PREVIEW_AGE) evaluation?.cancel()
        redraw.trySend(Unit)
    }

    @Composable
    override fun Content(modifier: Modifier) {
        Ditto3dTheme {
            DittoMatWorkspace(doc = this, modifier = modifier)
        }
    }

    override fun close() {
        // The last edits may still be waiting for the preview.
        share(data, textures = null)
        redraw.close()
        evaluation?.cancel()
        previewJob.cancel()
        preview.close()
    }

    companion object {
        private val MAX_PREVIEW_AGE = 150.milliseconds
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
    applyDataEdit("Toggle layer visibility", data.copy(layers = updated), selectedLayerId)
}

internal fun DittoMatDocument.setLayerVisible(id: String, visible: Boolean) {
    if (findMatLayer(data.layers, id)?.visible == !visible) toggleLayerVisible(id)
}

internal fun DittoMatDocument.renameLayer(id: String, name: String) {
    val updated = mapMatLayer(data.layers, id) { it.copy(name = name) }
    if (updated != data.layers) applyDataEdit("Rename layer", data.copy(layers = updated), selectedLayerId)
}

fun DittoMatDocument.setCustomSolo(name: String?) {
    if (customSoloChannel == name) return
    customSoloChannel = name
    if (name != null) channelSolo = PbrChannelSolo.BaseColor
    recomputeMaterial()
}

fun DittoMatDocument.addCustomChannel(name: String) {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || data.customChannels.any { it.name.equals(trimmed, ignoreCase = true) }) return
    applyDataEdit("Add channel $trimmed", data.copy(customChannels = data.customChannels + CustomChannelDef(trimmed)), selectedLayerId)
}

fun DittoMatDocument.removeSelectedLayer() {
    val id = selectedLayerId ?: return
    val next = removeMatLayer(data.layers, id)
    applyDataEdit("Delete layer", data.copy(layers = next), next.firstOrNull()?.id)
}

fun DittoMatDocument.duplicateSelectedLayer() {
    val src = selectedLayer() ?: return
    val copy = src.copy(id = "layer-dup-${Uuid.random()}", name = "${src.name} copy")
    applyDataEdit("Duplicate ${src.name}", data.copy(layers = data.layers + copy), copy.id)
}

fun DittoMatDocument.rename(name: String) {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || trimmed == data.name) return
    applyDataEdit("Rename material", data.copy(name = trimmed), selectedLayerId)
}

fun DittoMatDocument.setAlignment(alignment: MatAlignment) {
    if (data.alignment == alignment) return
    applyDataEdit("Set alignment ${alignment.name}", data.copy(alignment = alignment), selectedLayerId)
}

fun DittoMatDocument.setSolo(solo: PbrChannelSolo) {
    val wasCustom = customSoloChannel != null
    if (!wasCustom && channelSolo == solo) return
    customSoloChannel = null
    channelSolo = solo
    if (wasCustom) recomputeMaterial() else redraw.trySend(Unit)
}
