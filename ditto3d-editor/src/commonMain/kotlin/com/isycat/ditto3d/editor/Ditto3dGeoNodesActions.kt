package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch

internal fun SceneEditorDocument.loadGeoNodesPreset(preset: String) {
    val activeId = geoGraphState.targetMeshId.takeIf { id -> id > 0L && state.objectById(id) != null } ?: 0L
    setGeoGraph(GeoNodesGraphState.preset(preset, targetMeshId = activeId))
    evaluateGeoNodesGraph(spawnNew = false)
}

internal fun SceneEditorDocument.addGeoNode(kind: GeoNodeKind, atX: Float? = null, atY: Float? = null) {
    val cur = geoGraphState
    val id = cur.nextNodeId
    val x = atX ?: LAYOUT_MARGIN_X + ((cur.nodes.size % ADD_WRAP_COLS) * ADD_OFFSET_STEP)
    val y = atY ?: LAYOUT_MARGIN_Y + LAYOUT_ROW_STEP + ((cur.nodes.size / ADD_WRAP_COLS) * ADD_OFFSET_STEP)
    val initialParams = if (kind == GeoNodeKind.SceneObject) {
        val defaultSrc = state.activeObject()?.takeIf { it.isMesh && it.id != cur.targetMeshId }?.id
            ?: state.order.mapNotNull { state.objectById(it) }.firstOrNull { it.isMesh && it.id != cur.targetMeshId }?.id
            ?: 0L
        encodeSceneMeshIdParams(defaultSrc)
    } else {
        kind.defaultParams()
    }
    setGeoGraph(
        cur.copy(
            nodes = cur.nodes + GeoNodeItem(id = id, kind = kind, x = x, y = y, params = initialParams),
            selectedNodeId = id,
            nextNodeId = id + 1,
        ),
    )
}

internal fun SceneEditorDocument.setGeoSceneSourceMesh(nodeId: Int, meshId: Long) {
    val cur = geoGraphState
    val encoded = encodeSceneMeshIdParams(meshId)
    setGeoGraph(
        cur.copy(
            nodes = cur.nodes.map { n -> if (n.id == nodeId) n.copy(params = encoded) else n },
        ),
    )
    if (geoGraphState.autoEvaluate && meshId > 0L) evaluateGeoNodesGraph(spawnNew = false)
}

internal fun SceneEditorDocument.removeGeoNode(nodeId: Int) {
    val cur = geoGraphState
    val remaining = cur.nodes
        .filterNot { it.id == nodeId }
        .map { n ->
            n.copy(
                in0 = if (n.in0 == nodeId) null else n.in0,
                in1 = if (n.in1 == nodeId) null else n.in1,
            )
        }
    setGeoGraph(
        cur.copy(
            nodes = remaining,
            outputNodeId = if (cur.outputNodeId == nodeId) null else cur.outputNodeId,
            selectedNodeId = if (cur.selectedNodeId == nodeId) remaining.lastOrNull()?.id else cur.selectedNodeId,
        ),
    )
    if (geoGraphState.autoEvaluate && geoGraphState.outputNodeId != null) {
        evaluateGeoNodesGraph(spawnNew = false)
    }
}

/** Takes the wires off [cut], then makes [link], as one change. A link that can't be made is left out. */
internal fun SceneEditorDocument.rewireGeoNodes(cut: List<GeoInput>, link: GeoLink?) {
    val bare = cut.fold(geoGraphState) { graph, input -> graph.wired(input, null) }
    val next = if (link == null || bare.refusalOf(link) != null) bare else bare.wired(link.input, link.source)
    setGeoGraph(next)
    if (next.autoEvaluate) evaluateGeoNodesGraph(spawnNew = false)
}

/** Whether every change of the graph shows on its mesh at once. */
internal fun SceneEditorDocument.setGeoLive(live: Boolean) {
    geoGraphState = geoGraphState.copy(autoEvaluate = live)
    geoGraphDirty = true
    if (live) evaluateGeoNodesGraph(spawnNew = false)
}

internal fun SceneEditorDocument.updateGeoNodeParam(nodeId: Int, paramIndex: Int, value: Float) {
    val cur = geoGraphState
    setGeoGraph(
        cur.copy(
            nodes = cur.nodes.map { n ->
                if (n.id != nodeId) {
                    n
                } else {
                    val updated = n.params.toMutableList()
                    while (updated.size <= paramIndex) updated.add(0f)
                    updated[paramIndex] = value
                    n.copy(params = updated)
                }
            },
        ),
    )
    if (geoGraphState.autoEvaluate) evaluateGeoNodesGraph(spawnNew = false)
}

/** Moves the nodes [ids], and the card of the result where [GEO_GROUP_OUTPUT] is among them. */
internal fun SceneEditorDocument.moveGeoNodes(ids: Set<Int>, byX: Float, byY: Float) {
    val cur = geoGraphState
    val movesOutput = GEO_GROUP_OUTPUT in ids
    setGeoGraph(
        cur.copy(
            nodes = cur.nodes.map { if (it.id in ids) it.copy(x = it.x + byX, y = it.y + byY) else it },
            outputX = if (movesOutput) cur.outputX + byX else cur.outputX,
            outputY = if (movesOutput) cur.outputY + byY else cur.outputY,
        ),
    )
}

internal fun SceneEditorDocument.evaluateGeoNodesGraph(spawnNew: Boolean = false) {
    val cur = geoGraphState
    val painted = cur.sources().firstOrNull(::isTextured)
    val bytecode = cur.compileBytecode(keepsUvs = painted != null) ?: return
    history.edit(Ditto3dStrings.geoEditGraph(), if (spawnNew) EditScope() else geoScope(cur)) {
        // An evaluation before this one may have made the mesh only now.
        val target = history.geoGraph.now.targetMeshId.takeIf { !spawnNew && state.objectById(it) != null } ?: 0L
        val resultId = primitives.evaluateGeoGraph(target, bytecode)
        if (resultId <= 0L) return@edit
        if (state.objectById(resultId) == null) {
            val info = primitives.objectInfo(resultId, "GeoNodes ${state.objectsById.size + 1}")
            state = state.withAddedObject(info)
        }
        if (painted != null) projectLayers.doc.showPaintOf(painted, resultId)
        refreshGeometryAfterEdit(resultId)
        history.geoGraph.changeNow { it.copy(targetMeshId = resultId) }
        geoGraphDirty = true
    }
}
private const val ADD_WRAP_COLS = 3
private const val ADD_OFFSET_STEP = 56f
