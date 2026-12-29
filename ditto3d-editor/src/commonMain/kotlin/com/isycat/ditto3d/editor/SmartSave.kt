package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.LayerFilter
import com.isycat.ditto3d.core.LayerFilterKind
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.SavedMaterial
import com.isycat.ditto3d.core.SmartLayer
import com.isycat.ditto3d.core.SmartMask
import com.isycat.ditto3d.core.SmartMaterial
import com.isycat.ditto3d.i18n.Ditto3dStrings

/** What the name dialog is about to save. */
internal sealed interface SmartSave {
    data class Mask(val layerId: Int) : SmartSave
    data class Material(val groupId: Int) : SmartSave
}

internal fun ScenePaintLayers.saveSmart(what: SmartSave, name: String) {
    val leftOut = when (what) {
        is SmartSave.Mask -> {
            SmartLibraryStore.save(smartMaskOf(what.layerId, name))
            picturesLeftOut { it.id == what.layerId }
        }
        is SmartSave.Material -> {
            val (material, skipped) = smartMaterialOf(what.groupId, name)
            if (material.layers.isNotEmpty()) SmartLibraryStore.save(material)
            when {
                material.layers.isEmpty() -> Ditto3dStrings.smartNothingToSave()
                skipped > 0 -> Ditto3dStrings.smartSkippedLayers(count = skipped)
                else -> picturesLeftOut { it.parentGroupId == what.groupId }
            }
        }
    }
    if (leftOut == null) doc.announceBriefly(Ditto3dStrings.smartSaved(name)) else doc.notice(leftOut)
}

/** What to tell the user when the masks of [saved] layers read pictures, which are not saved with them. */
private fun ScenePaintLayers.picturesLeftOut(saved: (MaterialLayerItem) -> Boolean): String? {
    val read = doc.materialLayers.filter(saved).flatMap { it.maskEffects }
    return if (read.any { it.kind == MaskEffectKind.Picture }) Ditto3dStrings.smartSkippedPictures() else null
}

/** What works on any mesh. A picture from a file is kept with the scene alone, and an effect of another version not at all. */
private fun List<MaskEffect>.reusable(): List<MaskEffect> =
    filter { it.kind != MaskEffectKind.Other && it.kind != MaskEffectKind.Picture }.map { it.copy(source = MaskEffect.NEW) }

private fun ScenePaintLayers.savedMaterialsOf(effects: List<MaskEffect>): List<SavedMaterial> {
    effects.forEach { materials.keep(it.materialLink) }
    return materials.save(effects.mapNotNull { it.materialId }.toSet())
}

/** The mask of a layer with the materials that it reads. */
internal fun ScenePaintLayers.smartMaskOf(layerId: Int, name: String): SmartMask =
    maskEffects(layerId).reusable().let { SmartMask(name, it, savedMaterialsOf(it)) }

/** The fill layers of a group, and how many of its other layers belong to this mesh alone and are left out. */
internal fun ScenePaintLayers.smartMaterialOf(groupId: Int, name: String): Pair<SmartMaterial, Int> {
    val set = doc.activePaintSet
    val children = doc.materialLayers.filter { it.parentGroupId == groupId }
    val layers = children.mapNotNull { layer ->
        val fill = set?.let { fillConfigs[it to layer.id] }.takeIf { layer.kind == "Fill" } ?: return@mapNotNull null
        SmartLayer(
            name = layer.name,
            fill = fill,
            effects = layer.maskEffects.reusable(),
            opacity = layer.opacity,
            blend = PaintBlendMode.fromCode(layer.blendMode),
            channels = layer.channelMask,
            anchor = layer.anchorName,
            filters = layer.filters.filter { it.kind != LayerFilterKind.Other }.map { it.copy(source = LayerFilter.NEW) },
        )
    }
    layers.forEach { materials.keep(it.fill.materialLink) }
    val inFills = materials.save(layers.mapNotNull { it.fill.materialId }.toSet())
    val inMasks = savedMaterialsOf(layers.flatMap { it.effects })
    return SmartMaterial(name, layers, (inFills + inMasks).distinctBy { it.id }) to children.size - layers.size
}

/** Adds a saved smart material as a group. Its materials come with it, so it works where they were never opened. */
internal fun ScenePaintLayers.applySmartMaterial(material: SmartMaterial) {
    if (material.layers.isEmpty()) return
    val ids = materials.restore(material.materials)
    val layers = material.layers.map { layer ->
        layer.copy(fill = layer.fill.copy(materialId = layer.fill.materialId?.let { ids[it] ?: it }), effects = layer.effects.relinked(ids))
    }
    editActive(LayerEdit.Smart(layers, group = material.name), material.name)
}
