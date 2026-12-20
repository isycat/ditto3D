@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SelectionInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.WasmSceneActor
import com.isycat.ditto3d.core.editSnapshot
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.core.surfaceSnapshot
import com.isycat.ditto3d.viewport.NoWebGpu
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.ViewportPresentation
import com.isycat.ditto3d.viewport.WebViewport
import kotlinx.coroutines.launch

internal class BrowserSceneView(private val doc: SceneEditorDocument, private val actor: WasmSceneActor) {
    var presentation: ViewportPresentation? by mutableStateOf(null)
        private set
    private val uploaded = mutableMapOf<Long, SceneObjectInfo>()
    private val materials = mutableMapOf<Long, PbrTextureSet>()
    private var textureRevision = -1L
    private var requested = 0L
    private var rendering = false
    private var closed = false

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
        surface.showScene(
            prefs.shadingFor(state.macroMode, state.toolMode),
            doc.channelSolo,
            prefs.showGridFor(state.macroMode, state.toolMode),
            vertices,
            prefs.effectiveHeightDisplacementScale,
        )
        if (textureRevision != doc.textureRevision) {
            for ((id, slots) in doc.texturesByMesh) {
                if (id in uploaded) syncMaterial(surface, id, slots.firstOrNull())
            }
            for (id in materials.keys - doc.texturesByMesh.keys) syncMaterial(surface, id, null)
            textureRevision = doc.textureRevision
        }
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
    }

    fun updateMaterialDirty(id: Long, texture: PbrTextureSet) {
        val surface = presentation as? WebViewport ?: return
        if (closed || id !in uploaded) return
        syncMaterial(surface, id, texture)
        surface.select(doc.state.activeObjectId)
        surface.invalidateScene()
    }

    // The controller coalesces motion while this mesh is in flight. A hierarchy refresh
    // supersedes any older snapshot, including one for an object removed during a drag.
    suspend fun refreshMesh(id: Long) {
        val surface = presentation as? WebViewport ?: return
        val revision = requested
        if (closed || id !in uploaded) return
        val state = doc.state
        val overlay = state.isInMeshSubEdit
        val version = surface.meshVersion(id)
        val snapshot = if (overlay) actor.editSnapshot(id, state.editContext, version) else actor.surfaceSnapshot(id, version)
        if (!closed && revision == requested) {
            surface.add(snapshot)
            surface.select(doc.state.activeObjectId)
        }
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
        surface.setOverlays(
            symmetryPlane(state),
            Ditto3dConstructionOps.collectOverlays(state),
            Ditto3dHierarchyOps.collectBoneOverlays(doc),
            doc.measureSession.toOverlayData(),
        )
        val objects = state.objectsById
        for (id in uploaded.keys - objects.keys) {
            surface.remove(id)
            uploaded.remove(id)
            materials.remove(id)
        }
        val selected = state.selectedIds.ifEmpty { setOfNotNull(state.activeObjectId) }
        val overlay = state.isInMeshSubEdit
        val selections = mutableListOf<SelectionInfo>()
        for (id in state.order) {
            val obj = objects[id]?.takeIf { it.isMesh } ?: continue
            val edit = overlay && id in selected && state.isEffectivelyVisible(id)
            if (uploaded[id] !== obj || id == state.activeObjectId || edit) {
                val version = surface.meshVersion(id)
                val snapshot = if (edit) {
                    actor.editSnapshot(id, state.editContext, version).also { selections.add(it.selection) }
                } else {
                    actor.surfaceSnapshot(id, version)
                }
                if (closed || revision != requested) return
                surface.add(snapshot)
                uploaded[id] = obj
                syncMaterial(surface, id, doc.texturesByMesh[id]?.firstOrNull())
            }
            surface.setVisible(id, state.isEffectivelyVisible(id))
        }
        updateSelection(selections)
    }

    private fun updateSelection(selections: List<SelectionInfo>) {
        doc.subSelectionCounts = SubSelectionCounts(
            selections.sumOf { it.vertices },
            selections.sumOf { it.edges },
            selections.sumOf { it.faces },
        )
        val centers = selections.mapNotNull { it.center }
        doc.subSelectionCentroid = if (centers.isEmpty()) {
            null
        } else {
            centers.fold(Vec3.ZERO) { sum, point -> sum + Vec3(point.x, point.y, point.z) } * (1f / centers.size)
        }
    }

    private fun syncMaterial(surface: WebViewport, id: Long, texture: PbrTextureSet?) {
        if (materials[id] === texture) return
        surface.select(id)
        surface.setMaterialTextures(texture)
        if (texture == null) materials.remove(id) else materials[id] = texture
    }

    fun close() {
        closed = true
        (presentation as? WebViewport)?.dispose()
        presentation = null
    }
}
