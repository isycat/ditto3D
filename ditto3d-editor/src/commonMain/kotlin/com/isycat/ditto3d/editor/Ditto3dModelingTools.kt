package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BisectToolParams
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SnapTargetKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

private const val MAX_LOOP_CUTS = 16
private const val MAX_LOOP_OFFSET = 0.95f
private const val DEFAULT_SLIDE_FACTOR = 0.25f
private const val DEFAULT_BRIDGE_SEGS = 2
private const val MAX_BRIDGE_SEGS = 12
private const val DEFAULT_GRID_SPAN = 2
private const val EDGE_PICK_NDC_RADIUS = 0.06f
private const val MIN_GRID_STEP = 0.05f
private const val MAX_GRID_STEP = 2.0f
private const val PLANE_NORM_EPS = 1e-5f
private const val BISECT_CLICK_COUNT = 2

internal enum class InteractiveModelingTool { None, LoopCut, Slide, Knife, Bisect }

internal data class ModelingToolSession(
    val tool: InteractiveModelingTool = InteractiveModelingTool.None,
    val loopCuts: Int = 1,
    val loopOffset: Float = 0f,
    val loopStartEdge: Int = -1,
    val slideFactor: Float = DEFAULT_SLIDE_FACTOR,
    val slideClamp: Boolean = true,
    val slideEven: Boolean = false,
    val knifePoints: List<Vec3> = emptyList(),
    val bisectPoints: List<Vec3> = emptyList(),
    val bisectAxis: Int = 0,
    val bisectClearInner: Boolean = false,
    val bisectClearOuter: Boolean = false,
    val bisectFillCap: Boolean = true,
    val bridgeSegments: Int = DEFAULT_BRIDGE_SEGS,
    val gridFillSpan: Int = DEFAULT_GRID_SPAN,
    val gridFillOffset: Int = 0,
) {
    val isActive: Boolean get() = tool != InteractiveModelingTool.None
}

internal object Ditto3dModelingTool {
    fun activate(doc: Ditto3dDocument, tool: InteractiveModelingTool) {
        if (doc.state.activeObject()?.isMesh != true) return
        doc.setSceneToolMode(ModelToolMode.MeshEdit)
        doc.modelingSession = doc.modelingSession.copy(
            tool = tool,
            knifePoints = emptyList(),
            bisectPoints = emptyList(),
        )
        doc.liveHeadsUp = when (tool) {
            InteractiveModelingTool.LoopCut -> Ditto3dStrings.modelingLoopHint()
            InteractiveModelingTool.Slide -> Ditto3dStrings.modelingSlideHint()
            InteractiveModelingTool.Knife -> Ditto3dStrings.modelingKnifeHint(count = 0)
            InteractiveModelingTool.Bisect -> Ditto3dStrings.modelingBisectHint()
            InteractiveModelingTool.None -> ""
        }
        doc.requestRender()
    }

    fun close(doc: Ditto3dDocument) {
        if (!doc.modelingSession.isActive) return
        doc.modelingSession = doc.modelingSession.copy(
            tool = InteractiveModelingTool.None,
            knifePoints = emptyList(),
            bisectPoints = emptyList(),
        )
        doc.liveHeadsUp = ""
        doc.requestRender()
    }

    fun toggleSnap(doc: Ditto3dDocument) {
        val next = doc.state.snapSettings.copy(enabled = !doc.state.snapSettings.enabled)
        doc.state = doc.state.copy(snapSettings = next)
        doc.announce(
            if (next.enabled) {
                Ditto3dStrings.snapStatusOn(target = snapTargetLabel(next.target))
            } else {
                Ditto3dStrings.snapStatusOff()
            },
        )
    }

    fun setSnapTarget(doc: Ditto3dDocument, target: SnapTargetKind) {
        val next = doc.state.snapSettings.copy(enabled = true, target = target)
        doc.state = doc.state.copy(snapSettings = next)
        doc.announce(Ditto3dStrings.snapStatusOn(target = snapTargetLabel(target)))
    }

    fun handleViewportClick(doc: Ditto3dDocument, normX: Float, normY: Float): Boolean {
        val meshId = doc.state.activeObjectId ?: return false
        return when (doc.modelingSession.tool) {
            InteractiveModelingTool.LoopCut -> true.also { handleLoopCutClick(doc, meshId, normX, normY) }
            InteractiveModelingTool.Knife -> true.also { handleKnifeClick(doc, meshId, normX, normY) }
            InteractiveModelingTool.Bisect -> true.also { handleBisectClick(doc, meshId, normX, normY) }
            else -> false
        }
    }

    fun commitActive(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val session = doc.modelingSession
        when (session.tool) {
            InteractiveModelingTool.LoopCut -> runLoopCut(doc, meshId, session.loopStartEdge, session.loopCuts, session.loopOffset)
            InteractiveModelingTool.Slide -> runSlide(doc, meshId, session)
            InteractiveModelingTool.Knife -> runKnife(doc, meshId, session.knifePoints)
            InteractiveModelingTool.Bisect -> runBisect(doc, meshId, session)
            InteractiveModelingTool.None -> Unit
        }
    }

    fun runBridgeLoops(doc: Ditto3dDocument, segments: Int = doc.modelingSession.bridgeSegments) {
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            doc.primitives.modeling.bridgeEdgeLoops(meshId, segments.coerceIn(1, MAX_BRIDGE_SEGS))
            doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedBridge())
        }
    }

    fun runGridFill(doc: Ditto3dDocument, span: Int = doc.modelingSession.gridFillSpan, offset: Int = doc.modelingSession.gridFillOffset) {
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            doc.primitives.modeling.gridFill(meshId, span.coerceAtLeast(1), offset)
            doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedGridFill())
        }
    }
}

internal fun snapTargetLabel(target: SnapTargetKind): String = when (target) {
    SnapTargetKind.Grid -> Ditto3dStrings.snapTargetGrid()
    SnapTargetKind.Vertex -> Ditto3dStrings.snapTargetVertex()
    SnapTargetKind.Edge -> Ditto3dStrings.snapTargetEdge()
    SnapTargetKind.Face -> Ditto3dStrings.snapTargetFace()
}

private fun handleLoopCutClick(doc: Ditto3dDocument, meshId: Long, normX: Float, normY: Float) {
    val cam = doc.camera
    val aspect = doc.viewportAspect()
    val ndcX = normX * 2f - 1f
    val ndcY = 1f - normY * 2f
    val vp = cam.viewProjectionMatrix(aspect)
    doc.context.scope.launch {
        val edgeIdx = doc.input.pickElementNdc(meshId, ElementPick(vp, ndcX, ndcY, EDGE_PICK_NDC_RADIUS, edge = true))
        val session = doc.modelingSession
        val startEdge = if (edgeIdx >= 0) edgeIdx else session.loopStartEdge
        doc.modelingSession = session.copy(loopStartEdge = startEdge)
        runLoopCut(doc, meshId, startEdge, session.loopCuts, session.loopOffset)
    }
}

private fun handleKnifeClick(doc: Ditto3dDocument, meshId: Long, normX: Float, normY: Float) {
    val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
    val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
    doc.context.scope.launch {
        val hit = doc.input.raycastMesh(meshId, query) ?: return@launch
        val nextPts = doc.modelingSession.knifePoints + Vec3(hit.posX, hit.posY, hit.posZ)
        doc.modelingSession = doc.modelingSession.copy(knifePoints = nextPts)
        doc.liveHeadsUp = Ditto3dStrings.modelingKnifeHint(count = nextPts.size)
        doc.requestRender()
    }
}

private fun handleBisectClick(doc: Ditto3dDocument, meshId: Long, normX: Float, normY: Float) {
    val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
    val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
    doc.context.scope.launch {
        val hit = doc.input.raycastMesh(meshId, query) ?: return@launch
        val nextPts = doc.modelingSession.bisectPoints + Vec3(hit.posX, hit.posY, hit.posZ)
        if (nextPts.size >= BISECT_CLICK_COUNT) {
            val updated = doc.modelingSession.copy(bisectPoints = nextPts)
            doc.modelingSession = updated
            runBisect(doc, meshId, updated)
        } else {
            doc.modelingSession = doc.modelingSession.copy(bisectPoints = nextPts)
            doc.liveHeadsUp = Ditto3dStrings.modelingBisectHint()
            doc.requestRender()
        }
    }
}

private fun runLoopCut(doc: Ditto3dDocument, meshId: Long, startEdge: Int, cuts: Int, offset: Float) {
    val safeCuts = cuts.coerceIn(1, MAX_LOOP_CUTS)
    val safeOff = offset.coerceIn(-MAX_LOOP_OFFSET, MAX_LOOP_OFFSET)
    doc.context.scope.launch {
        doc.primitives.modeling.loopCutMulti(meshId, startEdge, safeCuts, safeOff)
        doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedLoopCut(cuts = safeCuts))
        Ditto3dModelingTool.close(doc)
    }
}

private fun runSlide(doc: Ditto3dDocument, meshId: Long, session: ModelingToolSession) {
    val inVertexCtx = doc.state.editContext == EditContext.Vertex
    val rawRight = doc.camera.facing().cross(Vec3.UNIT_Y)
    val guide = if (rawRight.length() > PLANE_NORM_EPS) rawRight.normalized() else Vec3.UNIT_X
    doc.context.scope.launch {
        val moved = if (inVertexCtx) {
            doc.primitives.modeling.vertexSlide(meshId, session.slideFactor, guide, session.slideClamp)
        } else {
            doc.primitives.modeling.edgeSlide(meshId, session.slideFactor, session.slideClamp, session.slideEven)
        }
        doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedSlide(count = moved))
        Ditto3dModelingTool.close(doc)
    }
}

private fun runKnife(doc: Ditto3dDocument, meshId: Long, points: List<Vec3>) {
    if (points.size < 2) return
    val viewDir = doc.camera.facing()
    doc.context.scope.launch {
        doc.primitives.modeling.knifeCutPolyline(meshId, points, viewDir)
        doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedKnife())
        Ditto3dModelingTool.close(doc)
    }
}

private fun runBisect(doc: Ditto3dDocument, meshId: Long, session: ModelingToolSession) {
    val center = doc.state.objectsById[meshId]?.bounds?.center ?: Vec3.ZERO
    val (origin, normal) = resolveBisectPlane(center, session, doc.camera.facing())
    val params = BisectToolParams(
        origin = origin,
        normal = normal,
        clearInner = session.bisectClearInner,
        clearOuter = session.bisectClearOuter,
        fillCap = session.bisectFillCap,
    )
    doc.context.scope.launch {
        doc.primitives.modeling.bisectPlane(meshId, params)
        doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.modelingAppliedBisect())
        Ditto3dModelingTool.close(doc)
    }
}

private fun resolveBisectPlane(center: Vec3, session: ModelingToolSession, viewDir: Vec3): Pair<Vec3, Vec3> {
    if (session.bisectPoints.size >= BISECT_CLICK_COUNT) {
        val a = session.bisectPoints[0]
        val b = session.bisectPoints[1]
        val n = (b - a).cross(viewDir)
        if (n.length() > PLANE_NORM_EPS) return a to n.normalized()
    }
    val axisNormal = when (session.bisectAxis) {
        1 -> Vec3.UNIT_Y
        2 -> Vec3.UNIT_Z
        else -> Vec3.UNIT_X
    }
    return center to axisNormal
}

@Composable
internal fun ObjectModelingToolsSection(doc: Ditto3dDocument, meshId: Long) {
    val session = doc.modelingSession
    val snap = doc.state.snapSettings
    InspectorSection(title = Ditto3dStrings.modelingSection(), icon = Icons.Tools) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ModelingToolPickerRows(doc, session)
            ActiveModelingToolControls(doc, session)
            ModelingBridgeAndFillRow(doc, session)
            ModelingSnapControls(doc, snap)
        }
    }
    if (meshId < 0L) Unit
}

@Composable
private fun ModelingToolPickerRows(doc: Ditto3dDocument, session: ModelingToolSession) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.modelingToolLoopCut(), modifier = Modifier.weight(1f)) {
            toggleModelingTool(doc, session, InteractiveModelingTool.LoopCut)
        }
        Button(Ditto3dStrings.modelingToolSlide(), modifier = Modifier.weight(1f)) {
            toggleModelingTool(doc, session, InteractiveModelingTool.Slide)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.modelingToolKnife(), modifier = Modifier.weight(1f)) {
            toggleModelingTool(doc, session, InteractiveModelingTool.Knife)
        }
        Button(Ditto3dStrings.modelingToolBisect(), modifier = Modifier.weight(1f)) {
            toggleModelingTool(doc, session, InteractiveModelingTool.Bisect)
        }
    }
}

private fun toggleModelingTool(doc: Ditto3dDocument, session: ModelingToolSession, tool: InteractiveModelingTool) {
    if (session.tool == tool) Ditto3dModelingTool.close(doc) else Ditto3dModelingTool.activate(doc, tool)
}

@Composable
private fun ActiveModelingToolControls(doc: Ditto3dDocument, session: ModelingToolSession) {
    when (session.tool) {
        InteractiveModelingTool.LoopCut -> LoopCutControls(doc, session)
        InteractiveModelingTool.Slide -> SlideControls(doc, session)
        InteractiveModelingTool.Knife -> KnifeControls(doc, session)
        InteractiveModelingTool.Bisect -> BisectControls(doc, session)
        InteractiveModelingTool.None -> Unit
    }
}

@Composable
private fun LoopCutControls(doc: Ditto3dDocument, session: ModelingToolSession) {
    val colors = LocalColors.current
    val type = LocalType.current
    Label(Ditto3dStrings.modelingLoopHint(), style = type.small, color = colors.textMuted)
    TippedFieldRow(Ditto3dStrings.modelingLoopCutsLabel(), Ditto3dStrings.modelingLoopCutsTip()) {
        DittoSliderField(
            value = session.loopCuts.toFloat(),
            range = 1f..MAX_LOOP_CUTS.toFloat(),
            onChange = { v -> doc.modelingSession = session.copy(loopCuts = v.toInt().coerceIn(1, MAX_LOOP_CUTS)) },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.modelingLoopOffsetLabel(), Ditto3dStrings.modelingLoopOffsetTip()) {
        DittoSliderField(
            value = session.loopOffset,
            range = -MAX_LOOP_OFFSET..MAX_LOOP_OFFSET,
            onChange = { v -> doc.modelingSession = session.copy(loopOffset = v) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    ModelingApplyCancelRow(doc)
}

@Composable
private fun SlideControls(doc: Ditto3dDocument, session: ModelingToolSession) {
    val colors = LocalColors.current
    val type = LocalType.current
    Label(Ditto3dStrings.modelingSlideHint(), style = type.small, color = colors.textMuted)
    TippedFieldRow(Ditto3dStrings.modelingSlideFactorLabel(), Ditto3dStrings.modelingSlideFactorTip()) {
        DittoSliderField(
            value = session.slideFactor,
            range = -1f..1f,
            onChange = { v -> doc.modelingSession = session.copy(slideFactor = v) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LabeledCheckbox(Ditto3dStrings.modelingSlideClamp(), session.slideClamp) {
            doc.modelingSession = session.copy(slideClamp = it)
        }
        LabeledCheckbox(Ditto3dStrings.modelingSlideEven(), session.slideEven) {
            doc.modelingSession = session.copy(slideEven = it)
        }
    }
    ModelingApplyCancelRow(doc)
}

@Composable
private fun KnifeControls(doc: Ditto3dDocument, session: ModelingToolSession) {
    val colors = LocalColors.current
    val type = LocalType.current
    Label(Ditto3dStrings.modelingKnifeHint(count = session.knifePoints.size), style = type.small, color = colors.textMuted)
    if (session.knifePoints.isNotEmpty()) {
        Button(Ditto3dStrings.modelingKnifeClear(), modifier = Modifier.fillMaxWidth()) {
            doc.modelingSession = session.copy(knifePoints = emptyList())
        }
    }
    ModelingApplyCancelRow(doc)
}

@Composable
private fun BisectControls(doc: Ditto3dDocument, session: ModelingToolSession) {
    val colors = LocalColors.current
    val type = LocalType.current
    Label(Ditto3dStrings.modelingBisectHint(), style = type.small, color = colors.textMuted)
    TippedFieldRow(Ditto3dStrings.modelingBisectAxisLabel(), Ditto3dStrings.modelingBisectAxisTip()) {
        DittoDropdown(
            selected = session.bisectAxis,
            options = listOf(0, 1, 2),
            label = { ax ->
                when (ax) {
                    1 -> "Y"
                    2 -> "Z"
                    else -> "X"
                }
            },
            onSelect = { ax -> doc.modelingSession = session.copy(bisectAxis = ax, bisectPoints = emptyList()) },
            modifier = Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LabeledCheckbox(Ditto3dStrings.modelingBisectClearInner(), session.bisectClearInner) {
            doc.modelingSession = session.copy(bisectClearInner = it)
        }
        LabeledCheckbox(Ditto3dStrings.modelingBisectClearOuter(), session.bisectClearOuter) {
            doc.modelingSession = session.copy(bisectClearOuter = it)
        }
    }
    LabeledCheckbox(Ditto3dStrings.modelingBisectFillCap(), session.bisectFillCap) {
        doc.modelingSession = session.copy(bisectFillCap = it)
    }
    ModelingApplyCancelRow(doc)
}

@Composable
private fun ModelingApplyCancelRow(doc: Ditto3dDocument) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.modelingApply(), modifier = Modifier.weight(1f)) { Ditto3dModelingTool.commitActive(doc) }
        Button(Ditto3dStrings.modelingCancel(), modifier = Modifier.weight(1f)) { Ditto3dModelingTool.close(doc) }
    }
}

@Composable
private fun ModelingBridgeAndFillRow(doc: Ditto3dDocument, session: ModelingToolSession) {
    TippedFieldRow(Ditto3dStrings.modelingBridgeSegmentsLabel(), Ditto3dStrings.modelingBridgeSegmentsTip()) {
        DittoSliderField(
            value = session.bridgeSegments.toFloat(),
            range = 1f..MAX_BRIDGE_SEGS.toFloat(),
            onChange = { v -> doc.modelingSession = session.copy(bridgeSegments = v.toInt().coerceIn(1, MAX_BRIDGE_SEGS)) },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.modelingToolBridge(), modifier = Modifier.weight(1f)) {
            Ditto3dModelingTool.runBridgeLoops(doc, session.bridgeSegments)
        }
        Button(Ditto3dStrings.modelingToolGridFill(), modifier = Modifier.weight(1f)) {
            Ditto3dModelingTool.runGridFill(doc, session.gridFillSpan, session.gridFillOffset)
        }
    }
}

@Composable
private fun ModelingSnapControls(doc: Ditto3dDocument, snap: com.isycat.ditto3d.core.SnapSettings) {
    TippedFieldRow(Ditto3dStrings.snapToggleLabel(), Ditto3dStrings.snapToggleTip()) {
        LabeledCheckbox(snapTargetLabel(snap.target), snap.enabled) { en ->
            doc.state = doc.state.copy(snapSettings = snap.copy(enabled = en))
        }
    }
    TippedFieldRow(Ditto3dStrings.snapTargetLabel(), Ditto3dStrings.snapTargetTip()) {
        DittoDropdown(
            selected = snap.target,
            options = SnapTargetKind.entries,
            label = { snapTargetLabel(it) },
            onSelect = { target -> doc.state = doc.state.copy(snapSettings = snap.copy(target = target)) },
            modifier = Modifier.weight(1f),
        )
    }
    if (snap.target == SnapTargetKind.Grid) {
        TippedFieldRow(Ditto3dStrings.snapStepLabel(), Ditto3dStrings.snapStepTip()) {
            DittoSliderField(
                value = snap.gridStep,
                range = MIN_GRID_STEP..MAX_GRID_STEP,
                onChange = { v -> doc.state = doc.state.copy(snapSettings = snap.copy(gridStep = v)) },
                decimals = 2,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LabeledCheckbox(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onChange = onChange)
        Label(label, style = LocalType.current.small, color = LocalColors.current.text)
    }
}
