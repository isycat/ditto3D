package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.dittomat.meshMapKinds
import kotlinx.coroutines.launch

/** The materials that the masks of these layers read, and where. */
internal inline fun List<MaterialLayerItem>.forEachMaskMaterial(action: (layerId: Int, effect: Int, link: MaterialLink) -> Unit) =
    forEach { layer -> layer.maskEffects.forEachIndexed { index, effect -> effect.materialLink?.let { action(layer.id, index, it) } } }

/** The materials that the masks of a set read, and where. */
internal suspend fun ScenePaintLayers.maskMaterials(set: PaintSet): Map<FillMapPlace, MaterialLink> = buildMap {
    peekLayers(set).forEachMaskMaterial { layer, effect, link -> put(FillMapPlace(set, layer, effect), link) }
}

/** The sets that show on the objects that may have paint layers. */
internal val ScenePaintLayers.shownSets: List<PaintSet>
    get() = doc.state.order.filter { it in doc.texturesByMesh }.flatMap(doc::shownPaintSets)

/** Evaluates the materials again that masks read, in one set or in all of them. */
internal fun ScenePaintLayers.refreshMaskMaterials(set: PaintSet?, linked: (String) -> Boolean) = doc.context.scope.launch {
    for (target in set?.let(::listOf) ?: paintedSets()) {
        val ids = maskMaterials(target).values.mapNotNull { it.id }.filter { it in materials && linked(it) }
        if (ids.isNotEmpty()) updateLive(target, LINKED_FILLS, LayerEdit.RefreshFillMaps(emptyMap(), ids.toSet()))
    }
}

/** After a scene was added whose materials got other ids, points the masks of a set at them. */
internal suspend fun ScenePaintLayers.relinkMasks(set: PaintSet, ids: Map<String, String>) {
    for (layer in peekLayers(set)) {
        val effects = layer.maskEffects.map { effect -> effect.copy(anchor = effect.materialId?.let(ids::get) ?: effect.anchor) }
        if (effects != layer.maskEffects) executeEdit(set, LayerEdit.MaskEffects(layer.id, effects))
    }
}

private val MaskEffect.followsUvs: Boolean get() = param(MaskEffect.PROJECTION).toInt() == FillProjectionKind.Uv.code

/** Like fills: a mask with a material gets it back as it was set in [before], and any other keeps the maps that the kernel has redrawn. */
internal suspend fun ScenePaintLayers.settleMasksAfterRemesh(set: PaintSet, before: List<MaterialLayerItem>) {
    val moved = mutableSetOf<String>()
    for (layer in before) {
        val effects = layer.maskEffects
        val linked = effects.filter { it.followsUvs && it.materialLink?.let(materials::find) != null }.mapNotNull { it.materialId }
        if (linked.isEmpty()) continue
        val now = peekLayers(set).firstOrNull { it.id == layer.id }?.maskEffects ?: continue
        val settled = now.mapIndexed { index, effect -> if (effect.materialId in linked) effects.getOrElse(index) { effect } else effect }
        executeEdit(set, LayerEdit.MaskEffects(layer.id, settled))
        moved += linked
    }
    if (moved.isNotEmpty()) runEdit(set, LayerEdit.RefreshFillMaps(emptyMap(), moved))
}

/** The materials in masks that have to be evaluated again for new UVs, for the same reasons as those of fills. */
internal suspend fun ScenePaintLayers.maskMaterialsForNewUvs(set: PaintSet): Set<String> =
    peekLayers(set).flatMap { it.maskEffects }.filter { effect ->
        val material = effect.materialLink?.let(materials::find) ?: return@filter false
        (effect.followsUvs && effect == effect.unplaced()) || material.meshMapKinds.isNotEmpty()
    }.mapNotNullTo(mutableSetOf()) { it.materialId }
