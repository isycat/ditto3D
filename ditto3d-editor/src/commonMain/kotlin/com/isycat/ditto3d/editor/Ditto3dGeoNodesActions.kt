package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import kotlinx.coroutines.launch

private fun SceneEditorDocument.setGeoGraph(next: GeoNodesGraphState) {
    geoGraphState = next
    geoGraphDirty = true
}

internal fun SceneEditorDocument.loadGeoNodesPreset(preset: String) {
    val activeId = geoGraphState.targetMeshId.takeIf { id -> id > 0L && state.objectById(id) != null } ?: 0L
    setGeoGraph(GeoNodesGraphState.preset(preset, targetMeshId = activeId))
    evaluateGeoNodesGraph(spawnNew = false)
}

internal fun SceneEditorDocument.addGeoNode(kind: GeoNodeKind) {
    val cur = geoGraphState
    val id = cur.nextNodeId
    val x = LAYOUT_MARGIN_X + ((cur.nodes.size % ADD_WRAP_COLS) * ADD_OFFSET_STEP)
    val y = LAYOUT_MARGIN_Y + LAYOUT_ROW_STEP + ((cur.nodes.size / ADD_WRAP_COLS) * ADD_OFFSET_STEP)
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

internal fun SceneEditorDocument.connectGeoNodes(sourceId: Int, targetId: Int, slot: Int): Boolean {
    val cur = geoGraphState
    val src = cur.nodeById(sourceId)
    val dst = cur.nodeById(targetId)
    val req = dst?.let { if (slot == 0) it.kind.input0 else it.kind.input1 }
    val valid = src != null && req != null && req.accepts(src.kind.output) && !cur.wouldCreateCycle(sourceId, targetId)
    if (valid) {
        setGeoGraph(
            cur.copy(
                nodes = cur.nodes.map { n ->
                    when {
                        n.id != targetId -> n
                        slot == 0 -> n.copy(in0 = sourceId)
                        else -> n.copy(in1 = sourceId)
                    }
                },
            ),
        )
        if (geoGraphState.autoEvaluate) evaluateGeoNodesGraph(spawnNew = false)
    }
    return valid
}

internal fun SceneEditorDocument.disconnectGeoInput(targetId: Int, slot: Int) {
    val cur = geoGraphState
    setGeoGraph(
        cur.copy(
            nodes = cur.nodes.map { n ->
                when {
                    n.id != targetId -> n
                    slot == 0 -> n.copy(in0 = null)
                    else -> n.copy(in1 = null)
                }
            },
        ),
    )
    if (geoGraphState.autoEvaluate) evaluateGeoNodesGraph(spawnNew = false)
}

internal fun SceneEditorDocument.setGeoOutputNode(nodeId: Int) {
    val cur = geoGraphState
    val node = cur.nodeById(nodeId) ?: return
    if (node.kind.output != GeoSocketType.Mesh) return
    setGeoGraph(cur.copy(outputNodeId = nodeId))
    if (geoGraphState.autoEvaluate) evaluateGeoNodesGraph(spawnNew = false)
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

internal fun SceneEditorDocument.moveGeoNode(nodeId: Int, x: Float, y: Float) {
    val cur = geoGraphState
    setGeoGraph(
        cur.copy(
            nodes = cur.nodes.map { if (it.id == nodeId) it.copy(x = x, y = y) else it },
        ),
    )
}

internal fun SceneEditorDocument.evaluateGeoNodesGraph(spawnNew: Boolean = false) {
    val cur = geoGraphState
    val bytecode = cur.compileBytecode() ?: return
    val existingTarget = if (spawnNew) {
        0L
    } else {
        cur.targetMeshId.takeIf { id -> id > 0L && state.objectById(id) != null } ?: 0L
    }
    context.scope.launch {
        val resultId = primitives.evaluateGeoGraph(existingTarget, bytecode)
        if (resultId <= 0L) return@launch
        val objName = state.objectById(resultId)?.name ?: "GeoNodes ${state.objectsById.size + 1}"
        val info = primitives.objectInfo(resultId, objName)
        if (state.objectById(resultId) != null) {
            state = state.withUpdatedObject(resultId) {
                it.copy(
                    location = info.bounds.center,
                    vertexCount = info.vertexCount,
                    triangleCount = info.triangleCount,
                    edgeCount = info.edgeCount,
                    bounds = info.bounds,
                )
            }
        } else {
            state = state.withAddedObject(
                SceneObjectInfo(
                    id = resultId,
                    name = objName,
                    kind = SceneObjectKind.Mesh,
                    location = info.bounds.center,
                    vertexCount = info.vertexCount,
                    triangleCount = info.triangleCount,
                    edgeCount = info.edgeCount,
                    bounds = info.bounds,
                ),
            )
        }
        setGeoGraph(geoGraphState.copy(targetMeshId = resultId))
        requestRender()
    }
}

private const val ADD_WRAP_COLS = 3
private const val ADD_OFFSET_STEP = 56f
