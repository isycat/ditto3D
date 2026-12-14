package com.isycat.dittomat

fun DittoMatDocument.moveTopLayer(fromIdx: Int, toIdx: Int) {
    val layers = data.layers
    if (fromIdx !in layers.indices || toIdx !in layers.indices || fromIdx == toIdx) return
    val next = layers.toMutableList()
    val moved = next.removeAt(fromIdx)
    next.add(toIdx, moved)
    applyDataEdit("Reorder ${moved.name}", data.copy(layers = next), selectedLayerId)
}

fun DittoMatDocument.removeCustomChannel(name: String) {
    val nextDefs = data.customChannels.filterNot { it.name == name }
    if (nextDefs.size == data.customChannels.size) return
    val nextLayers = stripCustomChannel(data.layers, name)
    if (customSoloChannel == name) customSoloChannel = null
    applyDataEdit("Delete Channel $name", data.copy(customChannels = nextDefs, layers = nextLayers), selectedLayerId)
}

fun DittoMatDocument.renameCustomChannel(oldName: String, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty() || trimmed == oldName) return
    if (data.customChannels.any { it.name.equals(trimmed, ignoreCase = true) }) return
    val nextDefs = data.customChannels.map { if (it.name == oldName) it.copy(name = trimmed) else it }
    val nextLayers = renameCustomChannelInLayers(data.layers, oldName, trimmed)
    if (customSoloChannel == oldName) customSoloChannel = trimmed
    applyDataEdit("Rename Channel $trimmed", data.copy(customChannels = nextDefs, layers = nextLayers), selectedLayerId)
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
