package com.isycat.dittomat

import com.isycat.compose.ditto.Drop

/**
 * The stack with the layer [id] let go at [to] in a list that has the top layer first. Null where it can't go there: a
 * layer of a group stays in it, and no other goes between the layers of a group, only under the last one.
 */
internal fun List<MatLayer>.reordered(id: String, to: Drop<String>): List<MatLayer>? {
    if (none { it.id == id }) {
        val group = firstOrNull { layer -> layer.children.any { it.id == id } } ?: return null
        val inside = group.children.placed(id, to.at, to.where) ?: return null
        return map { if (it == group) it.copy(children = inside) else it }
    }
    val under = firstOrNull { layer -> layer.children.firstOrNull()?.id == to.at && to.where == Drop.Where.After }
    return placed(id, under?.id ?: to.at, to.where)
}

/** These layers with [id] over or under the one at [at]. Null if that is not among them. */
private fun List<MatLayer>.placed(id: String, at: String, where: Drop.Where): List<MatLayer>? {
    val moved = first { it.id == id }
    val target = firstOrNull { it.id == at && it != moved } ?: return null
    val rest = this - moved
    val index = rest.indexOf(target) + if (where == Drop.Where.Before) 1 else 0
    return rest.take(index) + moved + rest.drop(index)
}

internal fun DittoMatDocument.moveLayer(id: String, to: Drop<String>) {
    val next = data.layers.reordered(id, to) ?: return
    val moved = next.flatMap { it.children + it }.first { it.id == id }
    if (next != data.layers) applyDataEdit("Reorder ${moved.name}", data.copy(layers = next), selectedLayerId)
}

fun DittoMatDocument.removeCustomChannel(name: String) {
    val nextDefs = data.customChannels.filterNot { it.name == name }
    if (nextDefs.size == data.customChannels.size) return
    val nextLayers = stripCustomChannel(data.layers, name)
    if (customSoloChannel == name) customSoloChannel = null
    applyDataEdit("Delete channel $name", data.copy(customChannels = nextDefs, layers = nextLayers), selectedLayerId)
}

fun DittoMatDocument.renameCustomChannel(oldName: String, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty() || trimmed == oldName) return
    if (data.customChannels.any { it.name.equals(trimmed, ignoreCase = true) }) return
    val nextDefs = data.customChannels.map { if (it.name == oldName) it.copy(name = trimmed) else it }
    val nextLayers = renameCustomChannelInLayers(data.layers, oldName, trimmed)
    if (customSoloChannel == oldName) customSoloChannel = trimmed
    applyDataEdit("Rename channel $trimmed", data.copy(customChannels = nextDefs, layers = nextLayers), selectedLayerId)
}

private fun stripCustomChannel(layers: List<MatLayer>, name: String): List<MatLayer> = layers.map { layer ->
    layer.copy(
        customValues = layer.customValues - name,
        children = stripCustomChannel(layer.children, name),
    )
}

private fun renameCustomChannelInLayers(layers: List<MatLayer>, oldName: String, newName: String): List<MatLayer> = layers.map { layer ->
    val v = layer.customValues[oldName]
    val nextVals = if (v != null) (layer.customValues - oldName) + (newName to v) else layer.customValues
    layer.copy(
        customValues = nextVals,
        children = renameCustomChannelInLayers(layer.children, oldName, newName),
    )
}
