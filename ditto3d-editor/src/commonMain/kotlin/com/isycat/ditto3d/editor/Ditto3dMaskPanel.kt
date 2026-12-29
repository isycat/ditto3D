package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Drop
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.Looking
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.SwitchRow
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.SmartMask
import com.isycat.ditto3d.i18n.Ditto3dStrings

private const val MAX_SEED = 999.0
private const val OPACITY = -1
private const val SEED = -2

/** The effects that make a layer's mask, the last one on top. The picked one unfolds its settings, and dragging puts them in order. */
@Composable
internal fun MaskEffectRows(doc: Ditto3dDocument, layer: MaterialLayerItem) {
    val effects = layer.maskEffects
    val picked = doc.pickedMaskEffect?.on(layer.id)
    val pick = { index: Int? -> doc.pickedMaskEffect = index?.let { PickedEffect(layer.id, it) } }
    RowsCaption(Ditto3dStrings.maskEffects()) {
        IconButton(
            Ditto3dActionIcons.save,
            Ditto3dStrings.maskSave(),
            { doc.smartSave = SmartSave.Mask(layer.id) },
            size = IconSize.Small,
            enabled = effects.isNotEmpty(),
        )
        MenuButton(DittoIcons.Add, Ditto3dStrings.maskAddEffect(), IconSize.Small) {
            addEffectMenu(doc, layer.id)
        }
    }
    Looking(picked in effects.indices, { pick(null) }) {
        ItemList(
            items = effects.indices.reversed().map { index ->
                val effect = effects[index]
                ListItem(
                    index,
                    doc.paint.maskEffectName(effect),
                    on = effect.enabled,
                    settings = { MaskEffectSettings(doc, layer.id, index, effect) },
                )
            },
            picked = picked,
            onPick = pick,
            onSwitch = { index, on -> doc.paint.changeMaskEffect(layer.id, index) { it.copy(enabled = on) } },
            onRemove = { index ->
                pick(null)
                doc.paint.removeMaskEffect(layer.id, index)
            },
            onMove = { index, to ->
                val order = droppedOrder(effects.size, index, to)
                pick(picked?.let(order::indexOf))
                doc.paint.moveMaskEffect(layer.id, index, order.indexOf(index))
            },
        )
    }
}

/** Where each of [count] effects stands, from the lowest, once the one at [index] is let go at [to] in their list, whose top is the last. */
internal fun droppedOrder(count: Int, index: Int, to: Drop<Int>): List<Int> {
    if (to.at == index) return (0 until count).toList()
    val listed = (count - 1 downTo 0).filter { it != index }
    val place = listed.indexOf(to.at) + if (to.where == Drop.Where.After) 1 else 0
    return (listed.take(place) + index + listed.drop(place)).asReversed()
}

@Composable
private fun MaskEffectSettings(doc: Ditto3dDocument, layerId: Int, index: Int, effect: MaskEffect) {
    val change = { drag: Any?, edit: (MaskEffect) -> MaskEffect -> doc.paint.changeMaskEffect(layerId, index, drag, edit) }
    val done = doc.paint::finishSettingDrag
    BlendRow(Ditto3dStrings.maskBlendTip(), effect.blend) { mode -> change(null) { it.copy(blend = mode) } }
    ShareRow(Ditto3dStrings.paintOpacity(), "", effect.opacity, onDone = done) { value -> change(OPACITY) { it.copy(opacity = value) } }
    if (effect.showsMaps) MaskSourceRow(doc, layerId, index, effect)
    for (setting in effect.settings()) {
        EffectSettingRow(
            setting,
            effect.param(setting.param),
            onChoose = { value -> change(null) { it.withParam(setting.param, value) } },
            onLive = { value -> change(setting.param) { it.withParam(setting.param, value) } },
            onDone = done,
        )
    }
    if (effect.kind.hasSeed) {
        AmountRow(Ditto3dStrings.maskSeed(), "", effect.seed.toFloat(), 0.0..MAX_SEED, Shown.plain(0), done) { value ->
            change(SEED) { it.copy(seed = value.toInt()) }
        }
    }
    if (effect.kind.canInvert) SwitchRow(Ditto3dStrings.maskInvert(), effect.invert, { on -> change(null) { it.copy(invert = on) } })
}

/** Adds an effect to the mask of a layer, which then shows its settings. */
private fun addEffectMenu(doc: Ditto3dDocument, layerId: Int): List<MenuEntry> {
    val at = doc.materialLayers.firstOrNull { it.id == layerId }?.maskEffects?.size ?: 0
    val onAdded = { doc.pickedMaskEffect = PickedEffect(layerId, at) }
    fun item(kind: MaskEffectKind) = MenuItem(kind.label) {
        doc.paint.addMaskEffect(layerId, kind.newEffect())
        onAdded()
    }
    val sources = maskSourceItems(doc, layerId, onAdded)
    return ADDABLE_MASK_GENERATORS.map(::item) + MenuLine + sources + MenuLine + ADDABLE_MASK_FILTERS.map(::item)
}

internal fun maskMenu(doc: Ditto3dDocument, layerId: Int): List<MenuEntry> = buildList {
    add(MenuItem(Ditto3dStrings.paintMaskWhite()) { doc.paint.addMaskFill(layerId, white = true) })
    add(MenuItem(Ditto3dStrings.paintMaskBlack()) { doc.paint.addMaskFill(layerId, white = false) })
    add(MenuLine)
    add(MenuItem(Ditto3dStrings.maskSmartMasks(), submenu = { smartMaskMenu(doc, layerId) }))
    add(MenuItem(Ditto3dStrings.maskAddEffect(), submenu = { addEffectMenu(doc, layerId) }))
    val anchors = anchorMenu(doc, layerId)
    if (anchors.isNotEmpty()) add(MenuItem(Ditto3dStrings.paintMaskFromAnchor(), submenu = { anchors }))
    add(MenuLine)
    add(MenuItem(Ditto3dStrings.paintMaskInvert()) { doc.paint.invertLayerMask(layerId) })
    add(MenuItem(Ditto3dStrings.paintMaskClear()) { doc.paint.clearLayerMask(layerId) })
}

private fun smartMaskMenu(doc: Ditto3dDocument, layerId: Int): List<MenuEntry> = buildList {
    SmartMaskPreset.entries.forEach { preset ->
        add(MenuItem(preset.label) { doc.paint.applySmartMask(layerId, SmartMask(preset.label, smartMaskEffects(preset))) })
    }
    val saved = SmartLibraryStore.library.masks
    if (saved.isNotEmpty()) {
        add(MenuLine)
        saved.forEach { mask -> add(MenuItem(mask.name) { doc.paint.applySmartMask(layerId, mask) }) }
        add(MenuLine)
        add(
            MenuItem(Ditto3dStrings.smartDelete(), submenu = {
                saved.map { mask -> MenuItem(mask.name) { SmartLibraryStore.deleteMask(mask.name) } }
            }),
        )
    }
}
