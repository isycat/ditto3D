@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SelectionInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.WasmSceneActor
import com.isycat.ditto3d.core.editSnapshot
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.core.sceneMenu
import com.isycat.ditto3d.core.skeletonBoundMeshIds
import com.isycat.ditto3d.core.surfaceSnapshot
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.LitFaceGroup
import com.isycat.ditto3d.viewport.NoWebGpu
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.ViewportPresentation
import com.isycat.ditto3d.viewport.WebViewport
import kotlinx.coroutines.launch

internal class BrowserSceneView(private val doc: SceneEditorDocument, private val actor: WasmSceneActor) {
    var presentation: ViewportPresentation? by mutableStateOf(null)
        private set
    private val uploaded = mutableMapOf<Long, SceneObjectInfo>()
    private val materials = mutableMapOf<Long, List<PbrTextureSet>>()
    private var textureRevision = -1L

    /** Whether the kernel gives meshes with the colors of their vertices, and how each mesh was sent. */
    private var showsColors = true
    private val sentColors = mutableMapOf<Long, Boolean>()
    private var requested = 0L
    private var rendering = false
    private var closed = false

    /** The lit face group that the view shows, and the version of its mesh. */
    private var shownLight: Pair<LitFaceGroup, Int>? = null
    private var fetchesLight = false

    init {
        doc.context.scope.launch {
            val surface = WebViewport.open()
            if (closed) {
                surface?.dispose()
            } else {
                presentation = surface ?: NoWebGpu
                refreshMeshes()
            }
        }
    }

    fun refreshFrame() {
        val surface = presentation as? WebViewport ?: return
        val state = doc.state
        val prefs = state.viewportPrefs
        val vertices = state.isInMeshSubEdit
        surface.gridSpots = doc.gridSpots.of(state)
        surface.gridStyle = doc.gridStyle()
        surface.showsBackground = state.showsBackground()
        surface.showsPaint = doc.showsPaint(state)
        surface.outlined = if (state.isInMeshSubEdit) emptyList() else doc.outlined(state).filter(state::isEffectivelyVisible)
        surface.showScene(
            prefs.shadingFor(state.macroMode, state.toolMode),
            doc.channelSolo,
            doc.drawsGrid(state),
            vertices,
            state.projectSettings.shownHeightDepth,
        )
        if (textureRevision != doc.textureRevision) {
            for ((id, slots) in doc.texturesByMesh) {
                if (id in uploaded) syncMaterial(surface, id, slots)
            }
            for (id in materials.keys - doc.texturesByMesh.keys) syncMaterial(surface, id, emptyList())
            textureRevision = doc.textureRevision
        }
        syncLight(surface)
        surface.select(state.activeObjectId)
        surface.invalidateScene()
    }

    fun meshVersion(id: Long): Int = (presentation as? WebViewport)?.meshVersion(id) ?: 0

    fun currentRevision(): Long = requested

    fun applyMeshSnapshot(id: Long, snapshot: JsAny, revision: Long) {
        val surface = presentation as? WebViewport ?: return
        if (closed || id !in uploaded || revision != requested) return
        surface.add(snapshot)
        surface.select(doc.state.activeObjectId)
        syncLight(surface)
    }

    private fun wantedLight(surface: WebViewport): Pair<LitFaceGroup, Int>? =
        doc.faceGroupLight.lit?.takeIf { it.meshId in uploaded && doc.state.isEffectivelyVisible(it.meshId) }
            ?.let { it to surface.meshVersion(it.meshId) }

    /** Shows the faces of the lit group as they are now. They are asked for again only when the group or its mesh has changed. */
    private fun syncLight(surface: WebViewport) {
        val wanted = wantedLight(surface)
        // The light of another group goes at once. Its own faces stay until the new ones are there.
        if (shownLight != null && wanted?.first != shownLight?.first) {
            shownLight = null
            surface.litFaces = null
        }
        if (wanted == null || wanted == shownLight || fetchesLight) return
        fetchesLight = true
        doc.context.scope.launch {
            try {
                var next = wantedLight(surface)
                while (!closed && next != null && next != shownLight) {
                    val group = next.first
                    val faces = actor.faceGroupFill(group.meshId, group.groupId, group.rgba())
                    if (!closed && wantedLight(surface)?.first == group) {
                        surface.litFaces = faces
                        shownLight = next
                    }
                    next = wantedLight(surface)
                }
            } finally {
                fetchesLight = false
            }
        }
    }

    fun updateMaterialDirty(id: Long, slots: List<PbrTextureSet>) {
        val surface = presentation as? WebViewport ?: return
        if (closed || id !in uploaded) return
        syncMaterial(surface, id, slots)
        surface.select(doc.state.activeObjectId)
        surface.invalidateScene()
    }

    // The controller coalesces motion while this mesh is in flight. A hierarchy refresh
    // supersedes any older snapshot, including one for an object removed during a drag.
    suspend fun refreshMesh(id: Long, onShown: () -> Unit = {}) {
        val surface = presentation as? WebViewport ?: return
        val revision = requested
        if (closed || id !in uploaded) return
        val state = doc.state
        surface.gridSpots = doc.gridSpots.of(state)
        surface.gridStyle = doc.gridStyle()
        val overlay = state.isInMeshSubEdit && id in state.selectedIds
        val version = surface.meshVersion(id)
        val snapshot = if (overlay) actor.editSnapshot(id, state.editContext, version) else actor.surfaceSnapshot(id, version)
        if (!closed && revision == requested) {
            surface.add(snapshot)
            surface.select(doc.state.activeObjectId)
            syncLight(surface)
            onShown()
            surface.handles = placeOfHandles(state)
        }
    }

    private fun placeOfHandles(state: SceneDocumentState) =
        state.handlePlace(doc.handleDrag, doc.subSelectionCentroid, doc.bonesBySkeletonId)

    /** Shows the handles where they are now, though no mesh has changed. */
    fun showHandles() {
        val surface = presentation as? WebViewport ?: return
        surface.handles = placeOfHandles(doc.state)
        refreshFrame()
    }

    fun refreshMeshes() {
        val surface = presentation as? WebViewport ?: return
        requested++
        if (rendering || closed) return
        rendering = true
        doc.context.scope.launch {
            try {
                do {
                    val revision = requested
                    synchronize(surface, revision)
                } while (!closed && revision != requested)
                if (!closed) refreshFrame()
            } finally {
                rendering = false
            }
        }
    }

    private suspend fun synchronize(surface: WebViewport, revision: Long) {
        val state = doc.state
        doc.enforceKernelSelectionInvariant(state)
        if (closed || revision != requested) return
        surface.setOverlays(
            symmetryPlane(state),
            Ditto3dConstructionOps.collectOverlays(state),
        )
        val objects = state.objectsById
        for (id in uploaded.keys - objects.keys) {
            surface.remove(id)
            uploaded.remove(id)
            sentColors.remove(id)
            materials.remove(id)
        }
        showsColors = doc.showsPaint(state)
        // Said every time, because meshes that are new show their colors.
        actor.sceneMenu("showVertexColors", 0L, if (showsColors) 1 else 0)
        val boundMeshIds = if (doc.bonesBySkeletonId.isEmpty()) {
            emptySet()
        } else {
            buildSet {
                for (skeletonId in doc.bonesBySkeletonId.keys) addAll(state.skeletonBoundMeshIds(skeletonId))
            }
        }
        val selections = mutableListOf<SelectionInfo>()
        for (id in state.order) {
            if (!syncMeshObject(surface, revision, state, id, boundMeshIds, selections)) return
        }
        updateSelection(state, selections)
        surface.handles = placeOfHandles(state)
    }

    private suspend fun syncMeshObject(
        surface: WebViewport,
        revision: Long,
        state: SceneDocumentState,
        id: Long,
        boundMeshIds: Set<Long>,
        selections: MutableList<SelectionInfo>,
    ): Boolean {
        val obj = state.objectsById[id]?.takeIf { it.isMesh } ?: return true
        val visible = state.isEffectivelyVisible(id)
        val edit = state.isInMeshSubEdit && id in state.selectedIds && visible
        val mayHaveChanged = uploaded[id] !== obj || sentColors[id] != showsColors || followsAnotherObject(id, boundMeshIds)
        if (mayHaveChanged || id == state.activeObjectId || edit) {
            val version = surface.meshVersion(id)
            val snapshot = if (edit) {
                actor.editSnapshot(id, state.editContext, version).also { selections.add(it.selection) }
            } else {
                actor.surfaceSnapshot(id, version)
            }
            if (closed || revision != requested) return false
            surface.add(snapshot)
            uploaded[id] = obj
            sentColors[id] = showsColors
            syncMaterial(surface, id, doc.texturesByMesh[id].orEmpty())
        }
        surface.setShown(id, visible, hiddenBacks = obj.materials.indices.filter { obj.materials[it].hidesBacks })
        return true
    }

    /** Whether a mesh changes with edits of another object. Asking for it again costs little when it has not. */
    private fun followsAnotherObject(id: Long, boundMeshIds: Set<Long>): Boolean =
        id in boundMeshIds || doc.objectModifiers[id].orEmpty().any { it.enabled && it.kind == ObjectModifierKind.Shrinkwrap }

    private fun updateSelection(state: SceneDocumentState, selections: List<SelectionInfo>) {
        val domain = state.activeFeatureDomain
        doc.subSelectionCounts = when (domain) {
            SelectionDomain.Vertex -> SubSelectionCounts(vertices = selections.sumOf { it.vertices })
            SelectionDomain.Edge -> SubSelectionCounts(edges = selections.sumOf { it.edges })
            SelectionDomain.Face -> SubSelectionCounts(faces = selections.sumOf { it.faces })
            null -> SubSelectionCounts()
        }
        if (domain == null) {
            doc.subSelectionCentroid = null
            return
        }
        val centers = selections.mapNotNull { it.center }
        doc.subSelectionCentroid = if (centers.isEmpty()) {
            null
        } else {
            centers.fold(Vec3.ZERO) { sum, point -> sum + Vec3(point.x, point.y, point.z) } * (1f / centers.size)
        }
    }

    private fun syncMaterial(surface: WebViewport, id: Long, slots: List<PbrTextureSet>) {
        if (materials[id].orEmpty().isSameAs(slots)) return
        surface.select(id)
        surface.setMaterialTextures(slots)
        if (slots.isEmpty()) materials.remove(id) else materials[id] = slots
    }

    fun close() {
        closed = true
        (presentation as? WebViewport)?.dispose()
        presentation = null
    }
}
