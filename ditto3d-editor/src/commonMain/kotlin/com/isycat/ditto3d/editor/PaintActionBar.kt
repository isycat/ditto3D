package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Tool
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.appshell.keys.KeyDeclaration
import toolkit.ui.Icons

internal fun paintTools(doc: Ditto3dDocument): List<List<Tool>> {
    fun tool(kind: PaintToolKind, icon: ImageVector, key: KeyDeclaration? = null) =
        Tool(paintToolLabel(kind), icon, key?.let(doc::toolKeys).orEmpty(), on = doc.state.paintBrush.tool == kind) {
            doc.paint.updateBrush { it.copy(tool = kind) }
        }
    return listOf(
        listOf(
            tool(PaintToolKind.Brush, Icons.Paint, Ditto3dKeys.paintToolBrush),
            tool(PaintToolKind.Eraser, Icons.Erase, Ditto3dKeys.paintToolEraser),
            tool(PaintToolKind.Smudge, Icons.Smooth, Ditto3dKeys.paintToolSmudge),
            tool(PaintToolKind.Clone, Icons.Duplicate, Ditto3dKeys.paintToolClone),
            tool(PaintToolKind.Stencil, Icons.Grid, Ditto3dKeys.paintToolStencil),
            tool(PaintToolKind.PolygonFill, Ditto3dActionIcons.polyFill, Ditto3dKeys.paintToolPolyFill),
            maskTool(doc),
        ),
        listOf(tool(PaintToolKind.Eyedropper, Icons.Search)),
    )
}

internal fun paintToolLabel(kind: PaintToolKind): String = when (kind) {
    PaintToolKind.Brush -> Ditto3dStrings.paintToolBrush()
    PaintToolKind.Eraser -> Ditto3dStrings.paintToolEraser()
    PaintToolKind.Smudge -> Ditto3dStrings.paintToolSmudge()
    PaintToolKind.Clone -> Ditto3dStrings.paintToolClone()
    PaintToolKind.Stencil -> Ditto3dStrings.paintToolStencil()
    PaintToolKind.PolygonFill -> Ditto3dStrings.paintToolPolyFill()
    PaintToolKind.MaskPaint -> Ditto3dStrings.paintToolMask()
    PaintToolKind.Eyedropper -> Ditto3dStrings.paintToolEyedropper()
}

/** Paints the layer's mask; pressed again, it turns from showing to hiding and back. */
private fun maskTool(doc: Ditto3dDocument): Tool {
    val brush = doc.state.paintBrush
    val name = paintToolLabel(PaintToolKind.MaskPaint)
    val inHand = brush.tool == PaintToolKind.MaskPaint
    val (icon, tip) = when {
        !inHand -> Ditto3dActionIcons.brushMask to name
        brush.maskPaintWhite ->
            Ditto3dActionIcons.maskReveal to Ditto3dStrings.paintMaskClickToHide(tool = name, mode = Ditto3dStrings.paintMaskPaintWhite())
        else ->
            Ditto3dActionIcons.maskHide to Ditto3dStrings.paintMaskClickToReveal(tool = name, mode = Ditto3dStrings.paintMaskPaintBlack())
    }
    return Tool(tip, icon, doc.toolKeys(Ditto3dKeys.paintToolMask), on = inHand) { doc.activateOrTogglePaintMaskTool() }
}

internal fun Ditto3dDocument.activateOrTogglePaintMaskTool() {
    val brush = state.paintBrush
    if (brush.tool == PaintToolKind.MaskPaint) {
        val nextWhite = !brush.maskPaintWhite
        paint.updateBrush { it.copy(maskPaintWhite = nextWhite) }
        announce(if (nextWhite) Ditto3dStrings.paintMaskPaintWhite() else Ditto3dStrings.paintMaskPaintBlack())
    } else {
        paint.updateBrush { it.copy(tool = PaintToolKind.MaskPaint) }
    }
}
