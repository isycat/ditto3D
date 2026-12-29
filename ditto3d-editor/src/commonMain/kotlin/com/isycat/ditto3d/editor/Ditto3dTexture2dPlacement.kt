package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.CubePlace
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.aboveCube

/** Where Paint mode's 2D texture pane stands: a corner pane that is dragged and resized, or the whole space between the panels. */
@Composable
internal fun BoxScope.Texture2dPlacement(doc: Ditto3dDocument, insets: ViewportHudInsets, rootSize: IntSize) {
    val density = LocalDensity.current
    var tex2dOffsetX by remember { mutableStateOf(0f) }
    var tex2dOffsetY by remember { mutableStateOf(0f) }
    var tex2dWidthDp by remember { mutableStateOf(280.dp) }
    var tex2dHeightDp by remember { mutableStateOf(280.dp) }
    if (doc.state.macroMode != MacroMode.Model ||
        doc.state.toolMode != ModelToolMode.Paint ||
        doc.texture2dViewMode == Texture2dViewMode.Hidden
    ) {
        return
    }
    val paneBottomPad = insets.aboveCube(CubePlace.BottomRight, 54.dp)
    val paneEndPad = insets.end
    fun clampTex2dOffsets() {
        with(density) {
            val wPx = tex2dWidthDp.toPx()
            val hPx = tex2dHeightDp.toPx()
            val minX = insets.start.toPx() + wPx + paneEndPad.toPx() - rootSize.width
            val maxX = paneEndPad.toPx() - FLOATING_PANEL_GAP.toPx()
            val minY = HEADS_UP_BELOW_PILL.toPx() + hPx + paneBottomPad.toPx() - rootSize.height
            val maxY = paneBottomPad.toPx() - FLOATING_PANEL_GAP.toPx()
            tex2dOffsetX = tex2dOffsetX.coerceIn(minOf(minX, maxX), maxX)
            tex2dOffsetY = tex2dOffsetY.coerceIn(minOf(minY, maxY), maxY)
        }
    }
    val isExpanded = doc.texture2dViewMode == Texture2dViewMode.Expanded
    val paneMod = if (isExpanded) {
        Modifier
            .fillMaxSize()
            .padding(
                start = insets.start,
                end = insets.end,
                top = HEADS_UP_BELOW_PILL,
                bottom = 68.dp,
            )
    } else {
        Modifier
            .align(Alignment.BottomEnd)
            .padding(bottom = paneBottomPad, end = paneEndPad)
            .offset { IntOffset(tex2dOffsetX.toInt(), tex2dOffsetY.toInt()) }
            .size(width = tex2dWidthDp, height = tex2dHeightDp)
    }
    Texture2dFloatingPane(
        doc = doc,
        expanded = isExpanded,
        modifier = paneMod,
        onDrag = onDrag@{ by ->
            if (isExpanded) return@onDrag
            with(density) {
                tex2dOffsetX += by.x.toPx()
                tex2dOffsetY += by.y.toPx()
            }
            clampTex2dOffsets()
        },
        onSize = onSize@{ by ->
            if (isExpanded) return@onSize
            val oldW = tex2dWidthDp
            val oldH = tex2dHeightDp
            tex2dWidthDp = (tex2dWidthDp + by.x).coerceIn(200.dp, 680.dp)
            tex2dHeightDp = (tex2dHeightDp + by.y).coerceIn(180.dp, 680.dp)
            with(density) {
                tex2dOffsetX += (tex2dWidthDp - oldW).toPx()
                tex2dOffsetY += (tex2dHeightDp - oldH).toPx()
            }
            clampTex2dOffsets()
        },
    )
}
