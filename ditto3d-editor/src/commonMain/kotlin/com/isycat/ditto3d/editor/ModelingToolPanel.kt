package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Axis
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.PlaneChoice
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.SwitchRow
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.keepsPointer

/** The settings of the modeling tool in use. Apply makes the cut, and Cancel puts the tool away. */
@Composable
internal fun ModelingToolPanel(doc: Ditto3dDocument, session: ModelingToolSession) = OneOffPanel(
    title = session.tool.title(),
    onMain = { Ditto3dModelingTool.commitActive(doc) },
    onCancel = { Ditto3dModelingTool.close(doc) },
    modifier = Modifier.keepsPointer(),
    enabled = session.isReady,
) {
    val set = { change: (ModelingToolSession) -> ModelingToolSession ->
        doc.modelingSession = change(doc.modelingSession)
        doc.toolPreview.refresh()
    }
    when (session.tool) {
        InteractiveModelingTool.LoopCut -> LoopCutRows(session, set)
        InteractiveModelingTool.Slide -> SlideRows(session, set)
        InteractiveModelingTool.Knife -> KnifeRows(session) { Ditto3dModelingTool.clearPlaced(doc) }
        InteractiveModelingTool.Bisect -> BisectRows(session, set)
        InteractiveModelingTool.Bridge -> BridgeRows(session, set)
        InteractiveModelingTool.GridFill, InteractiveModelingTool.None -> Unit
    }
}

/** What a click on the model does next, where the tool in use waits for one. */
internal fun InteractiveModelingTool.nextStep(): String? = when (this) {
    InteractiveModelingTool.LoopCut -> Ditto3dStrings.modelingLoopHint()
    InteractiveModelingTool.Knife -> Ditto3dStrings.modelingKnifeHint()
    InteractiveModelingTool.Bisect -> Ditto3dStrings.modelingBisectHint()
    else -> null
}

private fun InteractiveModelingTool.title(): String = when (this) {
    InteractiveModelingTool.LoopCut -> Ditto3dStrings.modelingToolLoopCut()
    InteractiveModelingTool.Slide -> Ditto3dStrings.modelingToolSlide()
    InteractiveModelingTool.Knife -> Ditto3dStrings.modelingToolKnife()
    InteractiveModelingTool.Bisect -> Ditto3dStrings.modelingToolBisect()
    InteractiveModelingTool.Bridge -> Ditto3dStrings.modelingToolBridge()
    InteractiveModelingTool.GridFill -> Ditto3dStrings.modelingToolGridFill()
    InteractiveModelingTool.None -> ""
}

@Composable
private fun LoopCutRows(session: ModelingToolSession, set: ((ModelingToolSession) -> ModelingToolSession) -> Unit) {
    CountRow(
        name = Ditto3dStrings.modelingLoopCutsLabel(),
        value = session.loopCuts,
        range = 1..MAX_LOOP_CUTS,
        onChange = { v -> set { it.copy(loopCuts = v) } },
        tip = Ditto3dStrings.modelingLoopCutsTip(),
    )
    NumberRow(
        name = Ditto3dStrings.modelingLoopOffsetLabel(),
        value = session.loopOffset,
        range = -MAX_LOOP_OFFSET..MAX_LOOP_OFFSET,
        onSet = { v -> set { it.copy(loopOffset = v) } },
        reading = Reading.Percent,
        tip = Ditto3dStrings.modelingLoopOffsetTip(),
    )
}

@Composable
private fun SlideRows(session: ModelingToolSession, set: ((ModelingToolSession) -> ModelingToolSession) -> Unit) {
    NumberRow(
        name = Ditto3dStrings.modelingSlideFactorLabel(),
        value = session.slideFactor,
        range = -1f..1f,
        onSet = { v -> set { it.copy(slideFactor = v) } },
        reading = Reading.Percent,
        tip = Ditto3dStrings.modelingSlideFactorTip(),
    )
    SwitchRow(Ditto3dStrings.modelingSlideClamp(), session.slideClamp, { on -> set { it.copy(slideClamp = on) } })
    SwitchRow(Ditto3dStrings.modelingSlideEven(), session.slideEven, { on -> set { it.copy(slideEven = on) } })
}

@Composable
private fun KnifeRows(session: ModelingToolSession, onClear: () -> Unit) {
    val placed = session.knifePoints.size
    PlacedPointsRow(Ditto3dStrings.modelingPointsPlaced(), "$placed", Ditto3dStrings.modelingKnifeClear(), onClear.takeIf { placed > 0 })
}

@Composable
private fun BisectRows(session: ModelingToolSession, set: ((ModelingToolSession) -> ModelingToolSession) -> Unit) {
    PropertyRow(Ditto3dStrings.modelingBisectAxisLabel(), tip = Ditto3dStrings.modelingBisectAxisTip()) {
        // The app cuts across an axis, which is the plane of the other two.
        PlaneChoice(
            chosen = Axis.entries[session.bisectAxis.coerceIn(Axis.entries.indices)],
            picked = session.bisectPicked,
            onChoose = { axis -> set { it.copy(bisectAxis = axis.ordinal, bisectPicked = false, bisectPoints = emptyList()) } },
            onPick = { set { it.copy(bisectPicked = true) } },
            modifier = Modifier.weight(1f),
            fill = true,
        )
    }
    if (session.bisectPicked) {
        PlacedPointsRow(
            name = Ditto3dStrings.modelingPointsPlaced(),
            count = "${session.bisectPoints.size} / $BISECT_CLICK_COUNT",
            clear = Ditto3dStrings.modelingKnifeClear(),
            onClear = { set { it.copy(bisectPoints = emptyList()) } }.takeIf { session.bisectPoints.isNotEmpty() },
        )
    }
    SwitchRow(Ditto3dStrings.modelingBisectClearInner(), session.bisectClearInner, { on -> set { it.copy(bisectClearInner = on) } })
    SwitchRow(Ditto3dStrings.modelingBisectClearOuter(), session.bisectClearOuter, { on -> set { it.copy(bisectClearOuter = on) } })
    SwitchRow(Ditto3dStrings.modelingBisectFillCap(), session.bisectFillCap, { on -> set { it.copy(bisectFillCap = on) } })
}

@Composable
private fun BridgeRows(session: ModelingToolSession, set: ((ModelingToolSession) -> ModelingToolSession) -> Unit) = CountRow(
    name = Ditto3dStrings.modelingBridgeSegmentsLabel(),
    value = session.bridgeSegments,
    range = 1..MAX_BRIDGE_SEGS,
    onChange = { v -> set { it.copy(bridgeSegments = v) } },
    tip = Ditto3dStrings.modelingBridgeSegmentsTip(),
)

/** How many points clicks have placed, and a button that takes them back. */
@Composable
internal fun PlacedPointsRow(name: String, count: String, clear: String, onClear: (() -> Unit)?) = PropertyRow(name) {
    ReadValue(count)
    if (onClear != null) IconButton(DittoIcons.Close, clear, onClear)
}
