package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReadValue
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintColorDepth
import com.isycat.ditto3d.core.PaintColorSpace
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlin.math.roundToInt

/** The brush, or the fill layer in its place while one is selected, then the layers and what they are painted on. */
internal fun paintPanels(doc: Ditto3dDocument): List<PanelSpec> {
    val fill = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId && it.kind == "Fill" }
    return listOf(
        if (fill == null) paintBrushPanel(doc) else fillLayerPanel(doc, fill.id),
        paintLayersPanel(doc),
        faceGroupsPanel(doc, ModelToolMode.Paint),
        textureSetPanel(doc),
    )
}

private val UDIM_GRID_OPTIONS = listOf(1 to 1, 2 to 1, 2 to 2, 4 to 1, 4 to 2)

private fun textureSetPanel(doc: Ditto3dDocument): PanelSpec {
    val texSet = doc.activePaintSet?.let(doc.paint::texturesOf)
    val cols = texSet?.udimCols ?: 1
    val rows = texSet?.udimRows ?: 1
    val title = if (cols * rows > 1) Ditto3dStrings.paintTextureTiles(cols = cols, rows = rows) else Ditto3dStrings.paintTextureSet()
    return workspacePanel(PanelKey.TextureSet, title) { TextureSetRows(doc) }
}

private const val MAX_BUMP_STRENGTH = 10.0

@Composable
private fun TextureSetRows(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    SelectRow(
        Ditto3dStrings.paintResolution(),
        (paintSizes + brush.textureResolution).distinct().map { Option(it, Ditto3dStrings.paintPixels("$it")) },
        brush.textureResolution,
        doc.paint::reprojectActiveResolution,
        Ditto3dStrings.paintResolutionTip(),
    )
    val grid = brush.udimCols to brush.udimRows
    SelectRow(
        Ditto3dStrings.paintUdimGrid(),
        (UDIM_GRID_OPTIONS + grid).distinct().map { (cols, rows) -> Option(cols to rows, "$cols×$rows") },
        grid,
        { (cols, rows) -> doc.paint.setUdimGrid(cols, rows) },
        Ditto3dStrings.paintUdimGridTip(),
    )
    SelectRow(
        Ditto3dStrings.paintColorDepth(),
        PaintColorDepth.entries.map { Option(it, it.label) },
        brush.colorDepth,
        { doc.paint.setProjectColorFormat(it, brush.colorSpace, brush.hdrUnclamped) },
        Ditto3dStrings.paintColorDepthTip(),
    )
    SelectRow(
        Ditto3dStrings.paintColorSpace(),
        PaintColorSpace.entries.map { Option(it, it.label) },
        brush.colorSpace,
        { doc.paint.setProjectColorFormat(brush.colorDepth, it, brush.hdrUnclamped) },
        Ditto3dStrings.paintColorSpaceTip(),
    )
    TippedSwitchRow(Ditto3dStrings.paintHdrUnclamped(), Ditto3dStrings.paintHdrUnclampedTip(), brush.hdrUnclamped) {
        doc.paint.setProjectColorFormat(brush.colorDepth, brush.colorSpace, it)
    }
    AmountRow(Ditto3dStrings.paintSeamBlend(), Ditto3dStrings.paintSeamTip(), brush.seamBlendPx.toFloat(), 0.0..8.0, Shown.Pixels) {
        doc.paint.setSeamBlendPx(it.roundToInt())
    }
    ShareRow(
        Ditto3dStrings.paintBumpStrength(),
        Ditto3dStrings.paintBumpStrengthTip(),
        doc.heightStrength / DEFAULT_HEIGHT_STRENGTH,
        0.0..MAX_BUMP_STRENGTH,
    ) { doc.paint.setHeightStrength(it * DEFAULT_HEIGHT_STRENGTH) }
    PropertyRow(Ditto3dStrings.paintStrokes(), tip = Ditto3dStrings.paintStrokesTip()) {
        ReadValue(Ditto3dStrings.paintProjected(doc.paintStrokeCount), Modifier.weight(1f))
        Button(Ditto3dStrings.paintReproject(), { doc.paint.reprojectActiveResolution(brush.textureResolution) })
    }
    HeightDisplacementRows(doc)
    AmountRow(
        Ditto3dStrings.paintDisplace(),
        Ditto3dStrings.paintDisplaceTip(),
        brush.displacementStrength,
        -0.5..0.5,
        doc.lengths(),
    ) { by ->
        doc.paint.updateBrush { it.copy(displacementStrength = by) }
    }
    Button(Ditto3dStrings.paintApplyDisplacement(), { doc.paint.applyCrackFreeDisplacement() })
}
