package com.isycat.ditto3d.editor

/**
 * The layer that a stroke on [set] goes to: [chosen], or else the topmost one that the stroke can paint. The panel shows the
 * layers of one set, and any selected mesh can be painted, so those of another one are read.
 */
internal inline fun ScenePaintLayers.strokeLayer(
    set: PaintSet,
    chosen: Int?,
    mask: Boolean,
    read: () -> List<MaterialLayerItem>,
    addPaintLayer: () -> Int,
): Int {
    val active = doc.activePaintSet == set
    val fits = { layer: MaterialLayerItem -> mask || layer.kind == "Paint" }
    val shown = if (active) doc.materialLayers.find { it.id == chosen } else null
    if (shown != null && fits(shown)) return shown.id
    val layers = read().filter(fits)
    val layer = layers.find { it.id == chosen }?.id ?: layers.lastOrNull()?.id ?: addPaintLayer()
    if (active && doc.activePaintLayerId != layer) doc.activePaintLayerId = layer
    return layer
}

/** The layer that is selected on [set]. Only the set in the panel has one. */
internal fun ScenePaintLayers.chosenLayer(set: PaintSet): Int? = doc.activePaintLayerId.takeIf { doc.activePaintSet == set }

/** A custom channel that the brush paints, with its value and the one that the eraser puts back. */
internal data class CustomBrushChannel(val name: String, val value: Float, val storage: ChannelStorage) {
    val default: Float get() = storage.default
}

/** The custom channels that a stroke paints: those switched on for the brush, or else the soloed one when it paints no other. */
internal fun ScenePaintLayers.customBrushChannels(standardMask: Int): List<CustomBrushChannel> {
    val solo = doc.customChannelSolo.takeIf { standardMask == 0 }
    if (customBrushEnabled.isEmpty() && solo == null) return emptyList()
    val storages = channelStorages()
    val enabled = if (storages.isEmpty()) emptyList() else storages.keys.filter { customBrushEnabled[it] == true }
    val painted = enabled.ifEmpty { listOfNotNull(solo) }
    return if (painted.isEmpty()) {
        emptyList()
    } else {
        painted.map { name ->
            val storage = storages[name] ?: ChannelStorage()
            CustomBrushChannel(name, (customBrushValues[name] ?: storage.default).coerceIn(0f, 1f), storage)
        }
    }
}
