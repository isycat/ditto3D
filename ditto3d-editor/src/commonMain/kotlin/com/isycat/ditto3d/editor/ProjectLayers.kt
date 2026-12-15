package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintedScene
import com.isycat.ditto3d.core.ProjectLayerInfo
import com.isycat.ditto3d.core.ProjectPaint

internal expect suspend fun Ditto3dPaintController.restoreStack(mesh: Long, bytes: ByteArray)

internal fun ScenePaintLayers.hasProjectExtras(): Boolean = customChannels.isNotEmpty() ||
    doc.objectModifiers.values.any { it.isNotEmpty() } ||
    doc.geoGraphDirty ||
    doc.geoGraphState.targetMeshId > 0L

internal fun ScenePaintLayers.appendProjectPaint(scene: ByteArray, stacks: Map<Long, ByteArray>, ids: List<Long>): ByteArray {
    val layers = ids.mapIndexedNotNull { ordinal, id ->
        val data = stacks[id] ?: return@mapIndexedNotNull null
        val fills = fillConfigs.filterKeys { it.first == id }.mapKeys { it.key.second }
        ProjectLayerInfo(ordinal, data.size, fills)
    }
    val modifiers = ids.mapIndexedNotNull { ordinal, id ->
        val slots = doc.objectModifiers[id].orEmpty()
        if (slots.isEmpty()) null else ordinal to slots.map { it.toSavedSlot() }
    }.toMap()
    val geoGraph = if (doc.geoGraphDirty || doc.geoGraphState.targetMeshId > 0L) {
        doc.geoGraphState.toSavedGraph(ids)
    } else {
        null
    }
    val project = ProjectPaint(layers, customChannels.toList(), modifiers, geoGraph)
    return project.append(scene, layers.map { stacks.getValue(ids[it.mesh]) })
}

internal suspend fun Ditto3dPaintController.restoreProjectPaint(bytes: ByteArray, paint: PaintedScene, ids: List<Long>) {
    require(paint.index.stacks.all { it.mesh in ids.indices })
    var offset = paint.offset
    for (layer in paint.index.stacks) {
        val id = ids[layer.mesh]
        restoreStack(id, bytes.copyOfRange(offset, offset + layer.length))
        offset += layer.length
        layer.fills.forEach { (key, value) -> fillConfigs[id to key] = value }
        val textures = readStack(id).second
        doc.texturesByMesh = doc.texturesByMesh + (id to listOf(textures))
        doc.textureRevision++
    }
    for (channel in paint.index.channels) if (channel !in customChannels) customChannels.add(channel)
}

internal fun ScenePaintLayers.projectNames(): Map<Long, String> =
    doc.state.objectsById.filterValues { it.isMesh }.mapValues { it.value.name }
