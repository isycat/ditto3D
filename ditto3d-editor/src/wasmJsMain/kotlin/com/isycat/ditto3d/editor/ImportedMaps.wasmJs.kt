@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.toJsBytes
import com.isycat.ditto3d.core.toJsInts

/** The most that the pictures of a model make the layers of a mesh larger. */
private const val IMPORTED_EDGE = 2048

/** In place of a material slot, for maps that the whole layer shows. */
private const val WHOLE_LAYER = -1

internal fun FillMapPixels.toJsMaps(): JsArray<JsAny?> = JsArray<JsAny?>().also { maps ->
    listOfNotNull(baseArgb, aormArgb, emissiveArgb, normalArgb).forEachIndexed { index, pixels -> maps[index] = pixels.toJsInts() }
}

internal fun PaintTileShape.tileSizeFor(imported: FillMapPixels?): Int {
    val finest = imported?.let { maxOf(it.width, it.height) } ?: 0
    return if (columns > 1) tileSize else maxOf(tileSize, finest.coerceAtMost(IMPORTED_EDGE))
}

internal suspend fun Ditto3dPaintController.showFillPixels(set: PaintSet, layerId: Int, maps: FillMapPixels) {
    doc.actor.paintCommand(set, "importedMaps", layerId, WHOLE_LAYER, maps.width, maps.height, maps = maps.toJsMaps())
}

internal suspend fun Ditto3dPaintController.showPixels(set: PaintSet, edit: LayerEdit.Pixels) = with(edit) {
    val data = JsArray<JsAny?>()
    data[0] = pixels.bytes.toJsBytes()
    data[1] = coverage?.bytes?.toJsBytes()
    data[2] = channel.name?.encodeToByteArray()?.toJsBytes()
    val shape = with(pixels) { listOf(width, height, components, depth.ordinal) }
    val color = if (channel.isSrgb) 1 else 0
    val shown = doc.actor.paintCommandRaw(
        set,
        "pixels",
        listOf(layerId, channel.code) + shape + listOf(color, coverage?.depth?.ordinal ?: 0),
        data,
    )
    check((shown as? JsNumber)?.toInt() == 1) { "The channel could not be set" }
}

/** Makes a layer show the pictures that a model came with. */
internal suspend fun Ditto3dPaintController.showImportedMaps(set: PaintSet, layerId: Int, maps: FillMapPixels) {
    showFillPixels(set, layerId, maps)
    doc.actor.paintCommand(set, "name", layerId, maps = textArgument(ScenePaintLayers.IMPORTED_MATERIAL_LAYER_NAME))
}

/** Gives the layer that shows a model's own textures their normal map, on the materials that the layers are for. */
internal suspend fun Ditto3dPaintController.showImportedNormals(set: PaintSet, layerId: Int, maps: FillMapPixels) {
    val slots = set.slot?.let { it..it } ?: 0..doc.sceneFiles.materialNames(set.mesh).lastIndex.coerceAtLeast(0)
    for (slot in slots) {
        doc.actor.paintCommand(set, "importedMaps", layerId, slot, maps.width, maps.height, maps = maps.toJsMaps())
    }
    doc.actor.paintCommand(set, "joinImportedMaps")
}
