package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.i18n.Ditto3dStrings

internal fun ScenePaintLayers.toggleLayerVisible(layerId: Int) {
    val current = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    val next = current.copy(visible = !current.visible)
    doc.materialLayers = doc.materialLayers.map { if (it.id == layerId) next else it }
    editActive(LayerEdit.Props(next), if (next.visible) Ditto3dStrings.actionShow() else Ditto3dStrings.actionHide())
}

internal fun ScenePaintLayers.toggleLayerChannel(layerId: Int, channelBit: Int) {
    val layer = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    editActive(LayerEdit.Props(layer.copy(channelMask = layer.channelMask xor channelBit)), Ditto3dStrings.paintLayerChannels())
}

internal fun ScenePaintLayers.addMaskFill(layerId: Int, white: Boolean) = editActive(
    LayerEdit.FillMask(layerId, white),
    if (white) Ditto3dStrings.paintMaskWhite() else Ditto3dStrings.paintMaskBlack(),
)

internal fun ScenePaintLayers.invertLayerMask(layerId: Int) = editActive(LayerEdit.InvertMask(layerId), Ditto3dStrings.paintMaskInvert())
internal fun ScenePaintLayers.clearLayerMask(layerId: Int) = editActive(LayerEdit.ClearMask(layerId), Ditto3dStrings.paintMaskClear())

internal fun Ditto3dPaintController.updateFillLayer(
    layerId: Int,
    refreshMaterial: Boolean = false,
    transform: (FillLayerConfig) -> FillLayerConfig,
) {
    val set = doc.activePaintSet ?: return
    val previous = fillConfigFor(layerId)
    val next = transform(previous)
    materials.keep(next.materialLink)
    fills.show(set to layerId) { it + ((set to layerId) to next) }
    val edit = LayerEdit.ConfigureFill(layerId, next, refreshMaterial || previous.materialLink != next.materialLink)
    updateLive(set, layerId, edit)
}

internal fun ScenePaintLayers.updateLayerProps(layerId: Int, opacity: Float, blendMode: Int) {
    val set = doc.activePaintSet ?: return
    val current = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    val next = current.copy(opacity = opacity, blendMode = blendMode)
    doc.materialLayers = doc.materialLayers.map { if (it.id == layerId) next else it }
    updateLive(set, -layerId, LayerEdit.Props(next))
}

internal fun ScenePaintLayers.setSeamBlendPx(seamBlendPx: Int) {
    val clamped = seamBlendPx.coerceIn(0, 8)
    doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(seamBlendPx = clamped))
    doc.activePaintSet?.let { updateLive(it, Int.MIN_VALUE, LayerEdit.SeamBlend(clamped)) }
}

internal fun ScenePaintLayers.setPaintFaceGroup(next: Int?) = editActive(LayerEdit.ActiveFaceGroup(next))

internal fun ScenePaintLayers.maskPaintLayerToGroup(layerId: Int, group: Int, featherPx: Float) =
    editActive(LayerEdit.FaceGroupMask(layerId, group, featherPx), Ditto3dStrings.paintMaskGroup(group))
