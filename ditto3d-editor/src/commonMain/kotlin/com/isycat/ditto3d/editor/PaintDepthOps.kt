package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.AnchorMaskChannel
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.PaintColorDepth
import com.isycat.ditto3d.core.PaintColorSpace
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val MAX_UDIM_COLS = 4
private const val MAX_UDIM_ROWS = 4
private const val UP_SINGULARITY_DOT = 0.96f

internal fun ScenePaintLayers.addGroupLayer(name: String = Ditto3dStrings.paintGroupDefaultName(), passThrough: Boolean = true) =
    editActive(LayerEdit.AddGroup(name, passThrough), Ditto3dStrings.paintAddGroup())

internal fun ScenePaintLayers.moveLayerToGroup(layerId: Int, groupId: Int) =
    editActive(LayerEdit.MoveToGroup(layerId, groupId), Ditto3dStrings.paintMoveToGroup())

internal fun ScenePaintLayers.addAnchorMaskRef(
    layerId: Int,
    anchorName: String,
    channel: AnchorMaskChannel = AnchorMaskChannel.BaseColor,
    invert: Boolean = false,
) = editActive(
    LayerEdit.AnchorMaskRef(layerId, anchorName, channel.code, invert),
    Ditto3dStrings.paintAnchorMask(anchorName),
)

internal fun ScenePaintLayers.setChannelBlendOverride(
    layerId: Int,
    channelId: Int,
    enabled: Boolean,
    blendMode: PaintBlendMode = PaintBlendMode.Normal,
    opacity: Float = 1f,
) = editActive(LayerEdit.ChannelOverride(layerId, channelId, enabled, blendMode.code, opacity))

internal fun ScenePaintLayers.setProjectColorFormat(depth: PaintColorDepth, space: PaintColorSpace, hdrUnclamped: Boolean) {
    doc.state = doc.state.copy(
        paintBrush = doc.state.paintBrush.copy(
            colorDepth = depth,
            colorSpace = space,
            hdrUnclamped = hdrUnclamped,
        ),
    )
    editActive(LayerEdit.ColorFormat(depth.code, space.code, hdrUnclamped))
}

internal fun ScenePaintLayers.setUdimGrid(cols: Int, rows: Int) {
    val c = cols.coerceIn(1, MAX_UDIM_COLS)
    val r = rows.coerceIn(1, MAX_UDIM_ROWS)
    val res = doc.state.paintBrush.textureResolution.coerceIn(ScenePaintLayers.MIN_TILE_RES, ScenePaintLayers.MAX_TILE_RES)
    doc.state = doc.state.copy(
        paintBrush = doc.state.paintBrush.copy(udimCols = c, udimRows = r),
        uvPrefs = doc.state.uvPrefs.copy(udimTiles = (c * r).coerceAtLeast(1)),
    )
    editActive(LayerEdit.ResizeUdim(res, c, r), Ditto3dStrings.paintTextureTiles(cols = c, rows = r))
}

internal fun ScenePaintLayers.importMaterialXXml(xml: String) {
    if (xml.isBlank()) return
    editActive(LayerEdit.ImportMaterialX(xml), Ditto3dStrings.paintImportMtlx())
}

internal fun ScenePaintLayers.pickAndImportMaterialX() {
    doc.context.scope.launch {
        val chosen = Ditto3dHostHooks.onPickImportFile?.invoke() ?: return@launch
        val bytes = readSceneFileBytes(doc.context, chosen)
        importMaterialXXml(bytes.decodeToString())
    }
}

internal fun stencilCameraAxes(facing: Vec3): Pair<Vec3, Vec3> {
    val f = facing.normalized()
    val refUp = if (abs(f.y) > UP_SINGULARITY_DOT) Vec3.UNIT_Z else Vec3.UNIT_Y
    val right = refUp.cross(f).normalized()
    val up = f.cross(right).normalized()
    return right to up
}
