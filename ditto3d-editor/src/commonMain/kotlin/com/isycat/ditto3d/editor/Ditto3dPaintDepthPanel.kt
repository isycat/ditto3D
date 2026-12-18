package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.AnchorMaskChannel
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.PaintColorDepth
import com.isycat.ditto3d.core.PaintColorSpace
import com.isycat.ditto3d.core.PaintStencilPattern
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.TippedFieldRow
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem

private val UDIM_GRID_OPTIONS = listOf(1 to 1, 2 to 1, 2 to 2, 4 to 1, 4 to 2)
private val CHANNEL_OVERRIDE_MODES = listOf(
    PaintBlendMode.Normal,
    PaintBlendMode.Multiply,
    PaintBlendMode.Add,
    PaintBlendMode.Screen,
    PaintBlendMode.Overlay,
    PaintBlendMode.SoftLight,
    PaintBlendMode.HardLight,
    PaintBlendMode.Darken,
    PaintBlendMode.Lighten,
    PaintBlendMode.NormalCombine,
)

private const val STENCIL_SCALE_MIN = 0.05
private const val STENCIL_SCALE_MAX = 4.0
private const val STENCIL_ANGLE_MAX = 360.0
private const val HUNDRED = 100f

private fun fmt2(v: Float): String = (kotlin.math.round(v * HUNDRED) / HUNDRED).toString()

@Composable
internal fun PaintCloneAndStencilRows(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    if (brush.tool == PaintToolKind.Clone) {
        TippedFieldRow(Ditto3dStrings.paintCloneSource(), Ditto3dStrings.paintCloneSourceTip()) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                val src = brush.cloneSource
                val text = if (src == null) {
                    Ditto3dStrings.paintCloneNotSet()
                } else {
                    "${fmt2(src.x)}, ${fmt2(src.y)}, ${fmt2(src.z)}"
                }
                Label(text, style = LocalType.current.small, color = LocalColors.current.textMuted, modifier = Modifier.weight(1f))
                if (src != null) {
                    Button(Ditto3dStrings.paintCloneClear()) { doc.paint.updateBrush { it.copy(cloneSource = null) } }
                }
            }
        }
    }
    if (brush.tool == PaintToolKind.Stencil) {
        TippedFieldRow(Ditto3dStrings.paintStencilPattern(), Ditto3dStrings.paintStencilPatternTip()) {
            DittoDropdown(
                selected = brush.stencilPattern,
                options = PaintStencilPattern.entries,
                label = { it.label },
                onSelect = { pat -> doc.paint.updateBrush { it.copy(stencilPattern = pat) } },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.paintStencilScale(), Ditto3dStrings.paintStencilScaleTip()) {
            DpiMatchedSlider(
                value = brush.stencilScale,
                range = STENCIL_SCALE_MIN..STENCIL_SCALE_MAX,
                onChange = { s -> doc.paint.updateBrush { it.copy(stencilScale = s) } },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.paintStencilAngle(), Ditto3dStrings.paintStencilAngleTip()) {
            DpiMatchedSlider(
                value = brush.stencilAngleDeg,
                range = 0.0..STENCIL_ANGLE_MAX,
                onChange = { deg -> doc.paint.updateBrush { it.copy(stencilAngleDeg = deg) } },
                modifier = Modifier.weight(1f),
                decimals = 0,
                suffix = "°",
            )
        }
    }
}

@Composable
internal fun PaintColorAndUdimRows(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    val currentGrid = brush.udimCols to brush.udimRows
    val gridOptions = if (currentGrid in UDIM_GRID_OPTIONS) UDIM_GRID_OPTIONS else UDIM_GRID_OPTIONS + currentGrid
    TippedFieldRow(Ditto3dStrings.paintUdimGrid(), Ditto3dStrings.paintUdimGridTip()) {
        DittoDropdown(
            selected = currentGrid,
            options = gridOptions,
            label = { (c, r) -> "$c×$r" },
            onSelect = { (c, r) -> doc.paint.setUdimGrid(c, r) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.paintColorDepth(), Ditto3dStrings.paintColorDepthTip()) {
        DittoDropdown(
            selected = brush.colorDepth,
            options = PaintColorDepth.entries,
            label = { it.label },
            onSelect = { depth -> doc.paint.setProjectColorFormat(depth, brush.colorSpace, brush.hdrUnclamped) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.paintColorSpace(), Ditto3dStrings.paintColorSpaceTip()) {
        DittoDropdown(
            selected = brush.colorSpace,
            options = PaintColorSpace.entries,
            label = { it.label },
            onSelect = { space -> doc.paint.setProjectColorFormat(brush.colorDepth, space, brush.hdrUnclamped) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.paintHdrUnclamped(), Ditto3dStrings.paintHdrUnclampedTip()) {
        Checkbox(brush.hdrUnclamped, onChange = { on -> doc.paint.setProjectColorFormat(brush.colorDepth, brush.colorSpace, on) })
    }
}

internal fun paintGroupContextItems(doc: Ditto3dDocument, layer: MaterialLayerItem): List<MenuItem> {
    val groups = doc.materialLayers.filter { it.kind == "Group" && it.id != layer.id }
    val children = buildList {
        if (layer.parentGroupId != 0) {
            add(MenuItem(Ditto3dStrings.paintMoveToRoot()) { doc.paint.moveLayerToGroup(layer.id, 0) })
        }
        groups.forEach { g ->
            add(MenuItem(g.name) { doc.paint.moveLayerToGroup(layer.id, g.id) })
        }
    }
    return if (children.isEmpty()) emptyList() else listOf(MenuItem(Ditto3dStrings.paintMoveToGroup(), children = children))
}

internal fun paintAnchorMaskMenuItems(doc: Ditto3dDocument, layerId: Int): List<MenuItem> {
    val anchors = doc.materialLayers.mapNotNull { it.anchorName?.takeIf(String::isNotBlank) }.distinct()
    if (anchors.isEmpty()) return emptyList()
    val children = anchors.map { anchor ->
        MenuItem(
            label = anchor,
            children = AnchorMaskChannel.entries.map { ch ->
                MenuItem(ch.label) { doc.paint.addAnchorMaskRef(layerId, anchor, ch) }
            },
        )
    }
    return listOf(MenuItem(Ditto3dStrings.paintMaskFromAnchor(), children = children))
}

internal fun paintChannelBlendMenuItems(doc: Ditto3dDocument, layerId: Int, channelCode: Int): List<MenuItem> = listOf(
    MenuItem(
        label = Ditto3dStrings.paintChannelBlend(),
        children = CHANNEL_OVERRIDE_MODES.map { mode ->
            MenuItem(mode.label) { doc.paint.setChannelBlendOverride(layerId, channelCode, enabled = true, blendMode = mode) }
        } + listOf(
            MenuItem.SEPARATOR,
            MenuItem(Ditto3dStrings.paintChannelBlendClear()) {
                doc.paint.setChannelBlendOverride(layerId, channelCode, enabled = false)
            },
        ),
    ),
)
