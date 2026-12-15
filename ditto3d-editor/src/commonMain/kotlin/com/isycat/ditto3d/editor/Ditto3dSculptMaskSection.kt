package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.FlatSegmentItem
import com.isycat.ditto3d.viewport.FlatSegmentedRail
import com.isycat.ditto3d.viewport.TippedFieldRow
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Icons

private val MASK_ROW_GAP = 4.dp

/**
 * Dedicated Sculpt Mask controls in the Sculpt Inspector:
 * non-destructive enable/bypass toggle, Paint/Erase mode rail (`X`), and direct edit buttons
 * (Clear, Invert, Smooth, Sharpen, Grow, Shrink, Cavity, Top Normal, Slice, Extract).
 */
@Composable
internal fun SculptMaskSection(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    val enabled = doc.state.activeObject()?.let { !it.locked } == true
    InspectorSection(
        title = Ditto3dStrings.sculptMaskSection(),
        icon = Icons.Filter,
        defaultCollapsed = false,
    ) {
        TippedFieldRow(
            Ditto3dStrings.sculptMaskEnabled(),
            "Temporarily bypass and hide the sculpt mask without clearing it (Ctrl+Alt+M).",
        ) {
            Checkbox(prefs.maskEnabled, onChange = { on -> doc.actions.setSculptMaskEnabled(on) })
        }
        TippedFieldRow(
            Ditto3dStrings.sculptMaskMode(),
            "Switch Mask brush between painting and erasing (X, or hold Ctrl while dragging).",
        ) {
            FlatSegmentedRail(Modifier.weight(1f)) {
                FlatSegmentItem(Ditto3dStrings.sculptMaskPaint(), !prefs.maskErase) {
                    doc.updateBrushPrefs { it.copy(maskErase = false) }
                    doc.studio.selectBrush(BrushKind.Mask)
                }
                FlatSegmentItem(Ditto3dStrings.sculptMaskErase(), prefs.maskErase) {
                    doc.updateBrushPrefs { it.copy(maskErase = true) }
                    doc.studio.selectBrush(BrushKind.Mask)
                }
            }
        }
        MaskActionPairRow(
            leftLabel = Ditto3dStrings.paintMaskClear(),
            onLeft = { doc.actions.sculptMaskOp("clear") },
            rightLabel = Ditto3dStrings.paintMaskInvert(),
            onRight = { doc.actions.sculptMaskOp("invert") },
            enabled = enabled,
        )
        MaskActionPairRow(
            leftLabel = Ditto3dStrings.brushMaskSmooth(),
            onLeft = { doc.actions.sculptMaskOp("smooth") },
            rightLabel = Ditto3dStrings.meshSharpenMask(),
            onRight = { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "mask-sharpen") },
            enabled = enabled,
        )
        MaskActionPairRow(
            leftLabel = Ditto3dStrings.sculptMaskGrow(),
            onLeft = { doc.actions.sculptMaskOp("grow") },
            rightLabel = Ditto3dStrings.sculptMaskShrink(),
            onRight = { doc.actions.sculptMaskOp("shrink") },
            enabled = enabled,
        )
        MaskActionPairRow(
            leftLabel = Ditto3dStrings.meshMaskByCavity(),
            onLeft = { doc.actions.sculptMaskOp("cavity") },
            rightLabel = Ditto3dStrings.meshMaskByTopNormal(),
            onRight = { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "mask-normal") },
            enabled = enabled,
        )
        MaskActionPairRow(
            leftLabel = Ditto3dStrings.meshSliceMask(),
            onLeft = { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "mask-slice") },
            rightLabel = Ditto3dStrings.sculptMaskExtract(),
            onRight = { Ditto3dRound2Actions.extractMaskToMesh(doc) },
            enabled = enabled,
        )
    }
}

@Composable
private fun MaskActionPairRow(leftLabel: String, onLeft: () -> Unit, rightLabel: String, onRight: () -> Unit, enabled: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MASK_ROW_GAP)) {
        Button(leftLabel, modifier = Modifier.weight(1f), enabled = enabled, onClick = onLeft)
        Button(rightLabel, modifier = Modifier.weight(1f), enabled = enabled, onClick = onRight)
    }
}

fun Ditto3dDocumentActions.setSculptMaskEnabled(enabled: Boolean) {
    doc.updateBrushPrefs { it.copy(maskEnabled = enabled) }
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        doc.setMaskEnabled(id, enabled)
        doc.requestRender()
    }
    doc.announce(if (enabled) Ditto3dStrings.sculptMaskToggleOn() else Ditto3dStrings.sculptMaskToggleOff())
}
