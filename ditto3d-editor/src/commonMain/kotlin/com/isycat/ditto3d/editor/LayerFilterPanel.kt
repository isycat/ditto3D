package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.Looking
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.ditto3d.core.LayerFilter
import com.isycat.ditto3d.core.LayerFilterKind
import com.isycat.ditto3d.i18n.Ditto3dStrings

/** The filters over what a layer shows, the last one on top. The picked one unfolds its settings, and dragging puts them in order. */
@Composable
internal fun LayerFilterRows(doc: Ditto3dDocument, layer: MaterialLayerItem) {
    val filters = layer.filters
    val picked = doc.pickedFilter?.on(layer.id)
    val pick = { index: Int? -> doc.pickedFilter = index?.let { PickedEffect(layer.id, it) } }
    RowsCaption(Ditto3dStrings.paintLayerFilters()) {
        MenuButton(DittoIcons.Add, Ditto3dStrings.paintFilterAdd(), IconSize.Small) {
            addFilterMenu(doc, layer)
        }
    }
    Looking(picked in filters.indices, { pick(null) }) {
        ItemList(
            items = filters.indices.reversed().map { index ->
                val filter = filters[index]
                ListItem(index, filter.kind.label, on = filter.enabled, settings = { LayerFilterSettings(doc, layer.id, index, filter) })
            },
            picked = picked,
            onPick = pick,
            onSwitch = { index, on -> doc.paint.changeLayerFilter(layer.id, index) { it.copy(enabled = on) } },
            onRemove = { index ->
                pick(null)
                doc.paint.removeLayerFilter(layer.id, index)
            },
            onMove = { index, to ->
                val order = droppedOrder(filters.size, index, to)
                pick(picked?.let(order::indexOf))
                doc.paint.orderLayerFilters(layer.id, order)
            },
        )
    }
}

@Composable
private fun LayerFilterSettings(doc: Ditto3dDocument, layerId: Int, index: Int, filter: LayerFilter) {
    val change = { drag: Any?, edit: (LayerFilter) -> LayerFilter -> doc.paint.changeLayerFilter(layerId, index, drag, edit) }
    if (filter.kind == LayerFilterKind.Other) return
    FilterChannels(filter.channels) { bit -> change(null) { it.copy(channels = it.channels xor bit) } }
    for (setting in filter.kind.settings()) {
        EffectSettingRow(
            setting,
            filter.param(setting.param),
            onChoose = { value -> change(null) { it.withParam(setting.param, value) } },
            onLive = { value -> change(setting.param) { it.withParam(setting.param, value) } },
            onDone = doc.paint::finishSettingDrag,
        )
    }
}

/** Adds a filter to [layer], which then shows its settings. */
private fun addFilterMenu(doc: Ditto3dDocument, layer: MaterialLayerItem): List<MenuEntry> = ADDABLE_LAYER_FILTERS.map { kind ->
    MenuItem(kind.label) {
        doc.paint.addLayerFilter(layer.id, kind)
        doc.pickedFilter = PickedEffect(layer.id, layer.filters.size)
    }
}

internal fun filterMenu(doc: Ditto3dDocument, layer: MaterialLayerItem): List<MenuEntry> = buildList {
    addAll(addFilterMenu(doc, layer))
    if (layer.filters.isEmpty()) return@buildList
    add(MenuLine)
    add(
        MenuItem(Ditto3dStrings.paintFilterClear()) {
            doc.paint.setLayerFilters(layer.id, emptyList(), Ditto3dStrings.paintFilterClear())
        },
    )
}
