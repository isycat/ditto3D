package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.SmartMask
import com.isycat.ditto3d.i18n.Ditto3dStrings

/** Keeps the live edits of masks apart from those of fills, which use the layer's id as their slot. */
private const val MASK_SLOTS = 1 shl 24

internal fun ScenePaintLayers.maskEffects(layerId: Int): List<MaskEffect> =
    doc.materialLayers.firstOrNull { it.id == layerId }?.maskEffects.orEmpty()

/**
 * Replaces a layer's mask effects and shows them at once. Edits with the same [drag] in a row are one undo step,
 * until [finishSettingDrag].
 */
internal fun ScenePaintLayers.setMaskEffects(
    layerId: Int,
    effects: List<MaskEffect>,
    label: String,
    drag: Any? = null,
    pictures: Map<String, FillMapPixels> = emptyMap(),
) {
    val set = doc.activePaintSet ?: return
    val continues = continuesDrag(drag)
    effects.forEach { materials.keep(it.materialLink) }
    doc.materialLayers = doc.materialLayers.map { layer ->
        if (layer.id != layerId) {
            layer
        } else {
            val placed = effects.mapIndexed { index, effect -> effect.copy(source = index) }
            layer.copy(maskEffects = placed, hasMask = layer.hasMask || placed.isNotEmpty())
        }
    }
    val edit = LayerEdit.MaskEffects(layerId, effects, undoLabel = label.takeUnless { continues }, pictures)
    updateLive(set, MASK_SLOTS + layerId, edit)
}

/** Whether an edit goes on with the [drag] of the edit before it. */
internal fun ScenePaintLayers.continuesDrag(drag: Any?): Boolean {
    val continues = drag != null && drag == settingDrag
    settingDrag = drag
    return continues
}

internal fun ScenePaintLayers.finishSettingDrag() {
    settingDrag = null
}

internal fun ScenePaintLayers.changeMaskEffect(layerId: Int, index: Int, drag: Any? = null, change: (MaskEffect) -> MaskEffect) {
    val effects = maskEffects(layerId)
    val current = effects.getOrNull(index) ?: return
    val changed = change(current)
    if (changed == current) return
    val next = effects.toMutableList().also { it[index] = changed }
    setMaskEffects(layerId, next, Ditto3dStrings.maskChange(current.kind.label), drag?.let { Triple(layerId, index, it) })
}

/** Adds an effect above the others. A generator narrows what is already masked, because it would hide it otherwise. */
internal fun ScenePaintLayers.addMaskEffect(layerId: Int, effect: MaskEffect, pictures: Map<String, FillMapPixels> = emptyMap()) {
    val layer = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    val narrows = layer.hasMask && !effect.kind.isFilter
    val added = if (narrows) effect.copy(blend = PaintBlendMode.Multiply) else effect
    setMaskEffects(layerId, layer.maskEffects + added, Ditto3dStrings.maskAdd(effect.kind.label), pictures = pictures)
}

internal fun ScenePaintLayers.removeMaskEffect(layerId: Int, index: Int) {
    val effects = maskEffects(layerId)
    val removed = effects.getOrNull(index) ?: return
    setMaskEffects(layerId, effects.filterIndexed { at, _ -> at != index }, Ditto3dStrings.maskRemove(removed.kind.label))
}

internal fun ScenePaintLayers.moveMaskEffect(layerId: Int, from: Int, to: Int) {
    val effects = maskEffects(layerId).toMutableList()
    if (from !in effects.indices || to !in effects.indices) return
    effects.add(to, effects.removeAt(from))
    setMaskEffects(layerId, effects, Ditto3dStrings.maskReorder())
}

/** Puts a smart mask on a layer in place of its other mask effects. What is painted on the mask stays. */
internal fun ScenePaintLayers.applySmartMask(layerId: Int, mask: SmartMask) {
    val layer = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    val painted = layer.hasMask && layer.maskEffects.isEmpty()
    val effects = mask.effects.relinked(materials.restore(mask.materials)).mapIndexed { index, effect ->
        if (index == 0 && painted && !effect.kind.isFilter) effect.copy(blend = PaintBlendMode.Multiply) else effect
    }
    setMaskEffects(layerId, effects, mask.name)
}
