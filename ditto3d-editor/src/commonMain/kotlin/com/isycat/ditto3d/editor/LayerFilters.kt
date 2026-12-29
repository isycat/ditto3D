package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.LayerFilter
import com.isycat.ditto3d.core.LayerFilterKind
import com.isycat.ditto3d.i18n.Ditto3dStrings

/** Keeps the live edits of filters apart from those of fills and masks. */
private const val FILTER_SLOTS = 1 shl 25

internal val LayerFilterKind.label: String
    get() = when (this) {
        LayerFilterKind.Levels -> Ditto3dStrings.paintFilterLevels()
        LayerFilterKind.Hsl -> Ditto3dStrings.paintFilterHsl()
        LayerFilterKind.PerceptiveHsl -> Ditto3dStrings.paintFilterHslPerceptive()
        LayerFilterKind.Blur -> Ditto3dStrings.paintFilterBlur()
        LayerFilterKind.Sharpen -> Ditto3dStrings.paintFilterSharpen()
        LayerFilterKind.Invert -> Ditto3dStrings.paintFilterInvert()
        LayerFilterKind.HistogramScan -> Ditto3dStrings.maskHistogramScan()
        LayerFilterKind.SlopeBlur -> Ditto3dStrings.maskSlopeBlur()
        LayerFilterKind.Other -> Ditto3dStrings.paintFilterOther()
    }

internal val ADDABLE_LAYER_FILTERS = listOf(
    LayerFilterKind.Levels,
    LayerFilterKind.Hsl,
    LayerFilterKind.PerceptiveHsl,
    LayerFilterKind.HistogramScan,
    LayerFilterKind.Blur,
    LayerFilterKind.SlopeBlur,
    LayerFilterKind.Sharpen,
    LayerFilterKind.Invert,
)

/** A new filter of this kind. Those with a neutral setting start there. */
internal fun LayerFilterKind.newFilter(): LayerFilter {
    val params = when (this) {
        LayerFilterKind.Levels -> listOf(0f, 1f, 1f, 0f, 1f)
        LayerFilterKind.Hsl, LayerFilterKind.PerceptiveHsl -> listOf(0f, 1f, 0f)
        LayerFilterKind.Blur -> listOf(2f)
        LayerFilterKind.Sharpen -> listOf(1f)
        LayerFilterKind.HistogramScan -> listOf(0.5f, 0.5f)
        LayerFilterKind.SlopeBlur -> listOf(4f, 8f, 0f, 16f)
        LayerFilterKind.Invert, LayerFilterKind.Other -> emptyList()
    }
    return LayerFilter(this, params, seed = if (this == LayerFilterKind.SlopeBlur) 1 else 0)
}

internal fun LayerFilterKind.settings(): List<EffectSetting> = when (this) {
    LayerFilterKind.Levels -> levelsSettings()
    LayerFilterKind.Hsl, LayerFilterKind.PerceptiveHsl -> listOf(
        EffectSetting.Angle(0, Ditto3dStrings.paintFilterHue(), fullTurn = 1.0),
        EffectSetting.Share(1, Ditto3dStrings.paintFilterSaturation(), 0.0..MAX_SATURATION),
        EffectSetting.Share(2, Ditto3dStrings.paintFilterLightness(), -1.0..1.0),
    )
    LayerFilterKind.Blur -> blurSettings()
    LayerFilterKind.Sharpen -> sharpenSettings()
    LayerFilterKind.HistogramScan -> coverage()
    LayerFilterKind.SlopeBlur -> slopeBlurSettings()
    LayerFilterKind.Invert, LayerFilterKind.Other -> emptyList()
}

private const val MAX_SATURATION = 4.0

internal fun ScenePaintLayers.layerFilters(layerId: Int): List<LayerFilter> =
    doc.materialLayers.firstOrNull { it.id == layerId }?.filters.orEmpty()

/**
 * Replaces a layer's filters and shows them at once. Edits with the same [drag] in a row are one undo step,
 * until [finishSettingDrag].
 */
internal fun ScenePaintLayers.setLayerFilters(layerId: Int, filters: List<LayerFilter>, label: String, drag: Any? = null) {
    val set = doc.activePaintSet ?: return
    val continues = continuesDrag(drag)
    val placed = filters.mapIndexed { index, filter -> filter.copy(source = index) }
    doc.materialLayers = doc.materialLayers.map { if (it.id == layerId) it.copy(filters = placed) else it }
    updateLive(set, FILTER_SLOTS + layerId, LayerEdit.Filters(layerId, filters, undoLabel = label.takeUnless { continues }))
}

internal fun ScenePaintLayers.changeLayerFilter(layerId: Int, index: Int, drag: Any? = null, change: (LayerFilter) -> LayerFilter) {
    val filters = layerFilters(layerId)
    val current = filters.getOrNull(index) ?: return
    val changed = change(current)
    if (changed == current) return
    val next = filters.toMutableList().also { it[index] = changed }
    setLayerFilters(layerId, next, Ditto3dStrings.maskChange(current.kind.label), drag?.let { listOf(FILTER_SLOTS, layerId, index, it) })
}

internal fun ScenePaintLayers.addLayerFilter(layerId: Int, kind: LayerFilterKind) =
    setLayerFilters(layerId, layerFilters(layerId) + kind.newFilter(), Ditto3dStrings.maskAdd(kind.label))

internal fun ScenePaintLayers.removeLayerFilter(layerId: Int, index: Int) {
    val filters = layerFilters(layerId)
    val removed = filters.getOrNull(index) ?: return
    setLayerFilters(layerId, filters.filterIndexed { at, _ -> at != index }, Ditto3dStrings.maskRemove(removed.kind.label))
}

/** Puts the filters into another [order], which holds the place that each of them has now. */
internal fun ScenePaintLayers.orderLayerFilters(layerId: Int, order: List<Int>) =
    setLayerFilters(layerId, layerFilters(layerId).let { filters -> order.map(filters::get) }, Ditto3dStrings.paintFilterReorder())
