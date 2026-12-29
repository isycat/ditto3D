package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig

/** Where [LiveEdits] keeps what waits for the linked fills of a set, apart from the slots of its layers. */
internal const val LINKED_FILLS = Int.MIN_VALUE + 1

/** One edit for each set with linked fills. Layer ids are only unique within their own set. */
internal fun refreshesBySet(fills: Map<Pair<PaintSet, Int>, FillLayerConfig>): Map<PaintSet, LayerEdit.RefreshFillMaps> =
    fills.entries.groupBy({ it.key.first }) { it.key.second to it.value.materialLink }.mapValues { (_, links) ->
        LayerEdit.RefreshFillMaps(links.mapNotNull { (layer, link) -> link?.let { layer to it } }.toMap())
    }

internal fun LayerEdit.RefreshFillMaps.after(previous: LayerEdit.RefreshFillMaps) =
    LayerEdit.RefreshFillMaps(previous.links + links, previous.maskMaterials + maskMaterials)

/** Leaves out the fills that were removed or got another material while the edit waited. Returns null when none is left. */
internal fun LayerEdit.RefreshFillMaps.stillLinked(
    set: PaintSet,
    fills: Map<Pair<PaintSet, Int>, FillLayerConfig>,
): LayerEdit.RefreshFillMaps? {
    val current = links.filter { (layer, link) -> fills[set to layer]?.materialId == link.id }
    return if (current.isEmpty() && maskMaterials.isEmpty()) null else copy(links = current)
}

/** The fills of this edit with the current names of their materials. */
internal fun LayerEdit.RefreshFillMaps.renamed(
    set: PaintSet,
    fills: Map<Pair<PaintSet, Int>, FillLayerConfig>,
): Map<Pair<PaintSet, Int>, FillLayerConfig> = links.mapNotNull { (layer, link) ->
    fills[set to layer]?.let { (set to layer) to it.copy(materialPresetName = link.name) }
}.toMap()
