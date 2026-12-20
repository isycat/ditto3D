package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BoundaryDeformKind
import com.isycat.ditto3d.core.SculptAdvancedBrushDabSpec
import com.isycat.ditto3d.core.SculptLassoTrimParams
import com.isycat.ditto3d.core.SculptMaskedTransform
import com.isycat.ditto3d.core.SculptPivotModeKind
import com.isycat.ditto3d.core.SculptStampDabSpec
import com.isycat.ditto3d.core.SculptTrimPlane
import com.isycat.ditto3d.core.StencilMappingKind
import com.isycat.ditto3d.core.StencilStampPreset
import com.isycat.ditto3d.core.VdmStampPreset
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.TippedFieldRow
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.model.Edit
import kotlin.math.PI

private const val DEFAULT_EXTRACT_THICK = 0.06f
private const val DEFAULT_EXTRACT_THRESH = 0.5f
private const val MAX_EXTRACT_THICK = 0.35f
private const val DEFAULT_BEVEL_DEG = 60f
private const val MIN_BEVEL_DEG = 15f
private const val MAX_BEVEL_DEG = 150f
private const val MAX_STAMP_DEG = 180f
private const val MIN_STAMP_SCALE = 0.25f
private const val MAX_STAMP_SCALE = 4.0f
private const val MIN_PIVOT_SCALE = 0.2f
private const val MAX_PIVOT_SCALE = 3.0f
private const val MAX_PIVOT_MOVE = 2.0f
private const val DEG_TO_RAD_F = (PI / 180.0).toFloat()
private const val LINE_TRIM_CLICKS = 2
private const val MIN_LASSO_CLICKS = 3
private const val EPS_LEN = 1e-5f
private const val HALF_BOX_FRAC = 0.5f

internal enum class SculptToolkitTool {
    None,
    LineTrim,
    LassoTrim,
    VdmStamp,
    StencilStamp,
    MultiPlaneScrape,
    BoundaryDeform,
    SceneProject,
}

internal data class SculptToolkitSession(
    val tool: SculptToolkitTool = SculptToolkitTool.None,
    val vdmPreset: VdmStampPreset = VdmStampPreset.Horn,
    val stencilPreset: StencilStampPreset = StencilStampPreset.RakeLines,
    val stencilMapping: StencilMappingKind = StencilMappingKind.Rake,
    val stampAngleDeg: Float = 0f,
    val stampScale: Float = 1f,
    val scrapeAngleDeg: Float = DEFAULT_BEVEL_DEG,
    val boundaryMode: BoundaryDeformKind = BoundaryDeformKind.Bend,
    val projectTargetId: Long = 0L,
    val extractThickness: Float = DEFAULT_EXTRACT_THICK,
    val pivotMode: SculptPivotModeKind = SculptPivotModeKind.UnmaskedCenter,
    val pivotPos: Vec3 = Vec3.ZERO,
    val transformMoveY: Float = 0f,
    val transformRotDeg: Float = 0f,
    val transformScale: Float = 1f,
    val pendingPoints: List<Vec3> = emptyList(),
    val lastDabPos: Vec3? = null,
    val dabIndex: Long = 0L,
) {
    val isActive: Boolean get() = tool != SculptToolkitTool.None
    val isGestureTool: Boolean get() = tool == SculptToolkitTool.LineTrim || tool == SculptToolkitTool.LassoTrim
    val isBrushTool: Boolean get() = isActive && !isGestureTool
}

internal object Ditto3dSculptToolkit {
    fun selectTool(doc: Ditto3dDocument, tool: SculptToolkitTool) {
        doc.sculptToolkitSession = doc.sculptToolkitSession.copy(
            tool = tool,
            pendingPoints = emptyList(),
            lastDabPos = null,
            dabIndex = 0L,
        )
        doc.liveHeadsUp = when (tool) {
            SculptToolkitTool.LineTrim -> Ditto3dStrings.sculptTkLineTrimHint()
            SculptToolkitTool.LassoTrim -> Ditto3dStrings.sculptTkLassoHint(count = 0)
            else -> ""
        }
        doc.requestRender()
    }

    fun close(doc: Ditto3dDocument) {
        if (!doc.sculptToolkitSession.isActive) return
        selectTool(doc, SculptToolkitTool.None)
    }

    fun handleViewportClick(doc: Ditto3dDocument, normX: Float, normY: Float): Boolean {
        val session = doc.sculptToolkitSession
        if (!session.isGestureTool) return false
        val meshId = doc.state.activeObjectId ?: return false
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        doc.context.scope.launch {
            val hit = doc.input.raycastMesh(meshId, query) ?: return@launch
            val pt = Vec3(hit.posX, hit.posY, hit.posZ)
            val next = doc.sculptToolkitSession.pendingPoints + pt
            if (session.tool == SculptToolkitTool.LineTrim && next.size >= LINE_TRIM_CLICKS) {
                executeLineTrim(doc, meshId, next[0], next[1])
            } else {
                doc.sculptToolkitSession = doc.sculptToolkitSession.copy(pendingPoints = next)
                if (session.tool == SculptToolkitTool.LassoTrim) {
                    doc.liveHeadsUp = Ditto3dStrings.sculptTkLassoHint(count = next.size)
                }
            }
        }
        return true
    }

    fun handleBrushDab(doc: Ditto3dDocument, normX: Float, normY: Float, ctrl: Boolean): Boolean {
        val session = doc.sculptToolkitSession
        if (!session.isBrushTool) return false
        val meshId = doc.state.activeObjectId ?: return false
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        doc.context.scope.launch {
            val hit = doc.input.raycastMesh(meshId, query) ?: return@launch
            val pos = Vec3(hit.posX, hit.posY, hit.posZ)
            val nrm = Vec3(hit.normX, hit.normY, hit.normZ)
            val prev = doc.sculptToolkitSession.lastDabPos
            val dabIdx = doc.sculptToolkitSession.dabIndex
            val dir = if (prev != null && (pos - prev).length() > EPS_LEN) (pos - prev).normalized() else Vec3.UNIT_X
            doc.sculptToolkitSession = doc.sculptToolkitSession.copy(lastDabPos = pos, dabIndex = dabIdx + 1L)
            dispatchToolkitBrushDab(doc, meshId, ToolkitDabInput(pos, nrm, dir, ctrl, dabIdx))
        }
        return true
    }

    fun commitLassoTrim(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val pts = doc.sculptToolkitSession.pendingPoints
        if (pts.size < MIN_LASSO_CLICKS) return
        val fwd = doc.camera.facing()
        val rawU = fwd.cross(Vec3.UNIT_Y)
        val axisU = if (rawU.length() > EPS_LEN) rawU.normalized() else Vec3.UNIT_X
        val axisV = axisU.cross(fwd).normalized()
        val polyUv = pts.map { p -> p.dot(axisU) to p.dot(axisV) }
        doc.context.scope.launch {
            doc.primitives.sculptToolkit.lassoTrim(meshId, SculptLassoTrimParams(polyUv, axisU, axisV, invert = false))
            doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.sculptTkDoneTrim())
            close(doc)
        }
    }

    fun runBoxTrim(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val b = doc.state.objectsById[meshId]?.bounds ?: return
        val midY = b.min.y + (b.max.y - b.min.y) * HALF_BOX_FRAC
        doc.context.scope.launch {
            doc.primitives.sculptToolkit.boxTrim(meshId, Vec3(b.min.x, midY, b.min.z), b.max)
            doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.sculptTkDoneTrim())
        }
    }

    fun runMaskExtract(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val srcName = doc.state.objectsById[meshId]?.name ?: Ditto3dStrings.actionMenuMesh()
        val thick = doc.sculptToolkitSession.extractThickness
        doc.context.scope.launch {
            val newId = doc.primitives.sculptToolkit.maskExtract(meshId, DEFAULT_EXTRACT_THRESH, thick)
            if (newId <= 0L) return@launch
            val info = doc.primitives.objectInfo(newId, Ditto3dStrings.meshExtractedMask(srcName))
            doc.undo.perform(
                object : Edit {
                    override val name: String = Ditto3dStrings.sculptTkMaskExtract()
                    override fun apply() {
                        doc.state = doc.state.withAddedObject(info, select = true)
                        doc.requestRender()
                    }
                    override fun revert() {
                        doc.state = doc.state.withRemovedObject(info.id)
                        doc.requestRender()
                    }
                },
            )
            doc.announce(Ditto3dStrings.sculptTkMaskExtract())
        }
    }

    fun runMaskSlice(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            doc.primitives.sculptToolkit.maskSlice(meshId, DEFAULT_EXTRACT_THRESH)
            doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.sculptTkDoneSlice())
        }
    }

    fun computePivot(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val s = doc.sculptToolkitSession
        val surf = doc.cameraController.lastHoverHit ?: doc.state.objectsById[meshId]?.bounds?.center ?: Vec3.ZERO
        doc.context.scope.launch {
            val pivot = doc.primitives.sculptToolkit.computePivot(meshId, s.pivotMode, surf) ?: return@launch
            doc.sculptToolkitSession = doc.sculptToolkitSession.copy(pivotPos = pivot)
            doc.announce(Ditto3dStrings.sculptTkDonePivot())
        }
    }

    fun applyMaskedTransform(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val s = doc.sculptToolkitSession
        val spec = SculptMaskedTransform(
            pivot = s.pivotPos,
            translate = Vec3(0f, s.transformMoveY, 0f),
            rotAxis = Vec3.UNIT_Y,
            rotAngleRad = s.transformRotDeg * DEG_TO_RAD_F,
            scale = Vec3(s.transformScale, s.transformScale, s.transformScale),
        )
        doc.context.scope.launch {
            val moved = doc.primitives.sculptToolkit.sculptTransform(meshId, spec)
            doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.sculptTkDoneTransform(count = moved))
        }
    }
}

private suspend fun executeLineTrim(doc: Ditto3dDocument, meshId: Long, a: Vec3, b: Vec3) {
    val n = (b - a).cross(doc.camera.facing())
    val normal = if (n.length() > EPS_LEN) n.normalized() else Vec3.UNIT_Y
    doc.primitives.sculptToolkit.lineTrim(meshId, SculptTrimPlane(a, normal, fillCap = true))
    doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.sculptTkDoneTrim())
    Ditto3dSculptToolkit.close(doc)
}

private data class ToolkitDabInput(val pos: Vec3, val nrm: Vec3, val dir: Vec3, val ctrl: Boolean, val dabIndex: Long)

private suspend fun dispatchToolkitBrushDab(doc: Ditto3dDocument, meshId: Long, input: ToolkitDabInput) {
    val s = doc.sculptToolkitSession
    val prefs = doc.state.brushPrefs
    val angleRad = s.stampAngleDeg * DEG_TO_RAD_F
    val dyn = applySculptBrushDynamics(
        SculptDabInput(input.pos, input.nrm, prefs.radius, prefs.strength, input.dabIndex),
        prefs,
    )
    val pos = dyn.pos
    val nrm = input.nrm
    val dir = input.dir
    val ctrl = input.ctrl
    val radius = dyn.radius
    val strength = dyn.strength
    val modified = when (s.tool) {
        SculptToolkitTool.VdmStamp -> doc.primitives.sculptToolkit.applyStampDab(
            meshId,
            SculptStampDabSpec.Vdm(s.vdmPreset, pos, nrm, dir, radius, strength, angleRad, ctrl),
        )
        SculptToolkitTool.StencilStamp -> doc.primitives.sculptToolkit.applyStampDab(
            meshId,
            SculptStampDabSpec.Textured(
                s.stencilPreset,
                s.stencilMapping,
                pos,
                nrm,
                dir,
                radius,
                strength,
                angleRad,
                s.stampScale,
                ctrl,
            ),
        )
        SculptToolkitTool.MultiPlaneScrape -> doc.primitives.sculptToolkit.applyBrushDab(
            meshId,
            SculptAdvancedBrushDabSpec.MultiPlaneScrape(pos, nrm, dir, radius, strength, s.scrapeAngleDeg * DEG_TO_RAD_F, ctrl),
        )
        SculptToolkitTool.BoundaryDeform -> doc.primitives.sculptToolkit.applyBrushDab(
            meshId,
            SculptAdvancedBrushDabSpec.Boundary(pos, nrm, dir * radius, radius, strength, s.boundaryMode),
        )
        SculptToolkitTool.SceneProject -> {
            val targetId = resolveProjectTarget(doc, meshId, s.projectTargetId)
            if (targetId <= 0L) {
                0
            } else {
                doc.primitives.sculptToolkit.applyBrushDab(
                    meshId,
                    SculptAdvancedBrushDabSpec.SceneProject(targetId, pos, Vec3.ZERO, radius, strength),
                )
            }
        }
        else -> 0
    }
    if (modified > 0) doc.requestFastRender()
}

private fun resolveProjectTarget(doc: Ditto3dDocument, meshId: Long, current: Long): Long {
    if (current > 0L && current != meshId && doc.state.objectsById[current]?.isMesh == true) return current
    return doc.state.order.mapNotNull { doc.state.objectsById[it] }.firstOrNull { it.isMesh && it.id != meshId }?.id ?: 0L
}

private fun sculptToolLabel(tool: SculptToolkitTool): String = when (tool) {
    SculptToolkitTool.None -> Ditto3dStrings.sculptTkNone()
    SculptToolkitTool.LineTrim -> Ditto3dStrings.sculptTkLineTrim()
    SculptToolkitTool.LassoTrim -> Ditto3dStrings.sculptTkLassoTrim()
    SculptToolkitTool.VdmStamp -> Ditto3dStrings.sculptTkVdm()
    SculptToolkitTool.StencilStamp -> Ditto3dStrings.sculptTkStencil()
    SculptToolkitTool.MultiPlaneScrape -> Ditto3dStrings.sculptTkMultiScrape()
    SculptToolkitTool.BoundaryDeform -> Ditto3dStrings.sculptTkBoundary()
    SculptToolkitTool.SceneProject -> Ditto3dStrings.sculptTkSceneProject()
}

@Composable
internal fun SculptToolkitSection(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()?.takeIf { it.isMesh } ?: return
    val s = doc.sculptToolkitSession
    InspectorSection(title = Ditto3dStrings.sculptToolkitSection(), icon = Icons.Tools) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TippedFieldRow(Ditto3dStrings.sculptToolkitModeLabel(), Ditto3dStrings.sculptToolkitModeTip()) {
                DittoDropdown(
                    selected = s.tool,
                    options = SculptToolkitTool.entries,
                    label = ::sculptToolLabel,
                    onSelect = { Ditto3dSculptToolkit.selectTool(doc, it) },
                    modifier = Modifier.weight(1f),
                )
            }
            SculptToolkitActiveToolParams(doc, active.id, s)
            SculptToolkitTrimAndMaskRow(doc, s)
            SculptToolkitPivotControls(doc, s)
        }
    }
}

@Composable
private fun SculptToolkitActiveToolParams(doc: Ditto3dDocument, meshId: Long, s: SculptToolkitSession) {
    val colors = LocalColors.current
    val type = LocalType.current
    when (s.tool) {
        SculptToolkitTool.LineTrim -> Label(Ditto3dStrings.sculptTkLineTrimHint(), style = type.small, color = colors.textMuted)
        SculptToolkitTool.LassoTrim -> {
            Label(Ditto3dStrings.sculptTkLassoHint(count = s.pendingPoints.size), style = type.small, color = colors.textMuted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(Ditto3dStrings.modelingApply(), modifier = Modifier.weight(1f)) { Ditto3dSculptToolkit.commitLassoTrim(doc) }
                Button(Ditto3dStrings.modelingCancel(), modifier = Modifier.weight(1f)) { Ditto3dSculptToolkit.close(doc) }
            }
        }
        SculptToolkitTool.VdmStamp -> SculptVdmControls(doc, s)
        SculptToolkitTool.StencilStamp -> SculptStencilControls(doc, s)
        SculptToolkitTool.MultiPlaneScrape -> TippedFieldRow(
            Ditto3dStrings.sculptTkBevelAngleLabel(),
            Ditto3dStrings.sculptTkBevelAngleTip(),
        ) {
            DittoSliderField(
                value = s.scrapeAngleDeg,
                range = MIN_BEVEL_DEG..MAX_BEVEL_DEG,
                onChange = { doc.sculptToolkitSession = s.copy(scrapeAngleDeg = it) },
                decimals = 0,
                suffix = "°",
                modifier = Modifier.weight(1f),
            )
        }
        SculptToolkitTool.BoundaryDeform -> SculptBoundaryControls(doc, s)
        SculptToolkitTool.SceneProject -> SculptSceneProjectControls(doc, meshId, s)
        SculptToolkitTool.None -> Unit
    }
}

@Composable
private fun SculptVdmControls(doc: Ditto3dDocument, s: SculptToolkitSession) {
    TippedFieldRow(Ditto3dStrings.sculptTkVdmPresetLabel(), Ditto3dStrings.sculptTkVdmPresetTip()) {
        DittoDropdown(
            selected = s.vdmPreset,
            options = VdmStampPreset.entries,
            label = { p ->
                when (p) {
                    VdmStampPreset.Horn -> Ditto3dStrings.sculptTkVdmHorn()
                    VdmStampPreset.Ear -> Ditto3dStrings.sculptTkVdmEar()
                    VdmStampPreset.Scale -> Ditto3dStrings.sculptTkVdmScale()
                    VdmStampPreset.Rivet -> Ditto3dStrings.sculptTkVdmRivet()
                }
            },
            onSelect = { doc.sculptToolkitSession = s.copy(vdmPreset = it) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.sculptTkAngleLabel(), Ditto3dStrings.sculptTkAngleTip()) {
        DittoSliderField(
            value = s.stampAngleDeg,
            range = -MAX_STAMP_DEG..MAX_STAMP_DEG,
            onChange = { doc.sculptToolkitSession = s.copy(stampAngleDeg = it) },
            decimals = 0,
            suffix = "°",
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SculptStencilControls(doc: Ditto3dDocument, s: SculptToolkitSession) {
    TippedFieldRow(Ditto3dStrings.sculptTkStencilPresetLabel(), Ditto3dStrings.sculptTkStencilPresetTip()) {
        DittoDropdown(
            selected = s.stencilPreset,
            options = StencilStampPreset.entries,
            label = { p ->
                when (p) {
                    StencilStampPreset.RakeLines -> Ditto3dStrings.sculptTkStencilRake()
                    StencilStampPreset.Scales -> Ditto3dStrings.sculptTkStencilScales()
                    StencilStampPreset.Pores -> Ditto3dStrings.sculptTkStencilPores()
                    StencilStampPreset.BrickTile -> Ditto3dStrings.sculptTkStencilBrick()
                }
            },
            onSelect = { doc.sculptToolkitSession = s.copy(stencilPreset = it) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.sculptTkMappingLabel(), Ditto3dStrings.sculptTkMappingTip()) {
        DittoDropdown(
            selected = s.stencilMapping,
            options = StencilMappingKind.entries,
            label = { m ->
                when (m) {
                    StencilMappingKind.AreaPlane -> Ditto3dStrings.sculptTkMapArea()
                    StencilMappingKind.ViewPlane -> Ditto3dStrings.sculptTkMapView()
                    StencilMappingKind.Tiled -> Ditto3dStrings.sculptTkMapTiled()
                    StencilMappingKind.Stencil -> Ditto3dStrings.sculptTkMapStencil()
                    StencilMappingKind.Rake -> Ditto3dStrings.sculptTkMapRake()
                }
            },
            onSelect = { doc.sculptToolkitSession = s.copy(stencilMapping = it) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.sculptTkScaleLabel(), Ditto3dStrings.sculptTkScaleTip()) {
        DittoSliderField(
            value = s.stampScale,
            range = MIN_STAMP_SCALE..MAX_STAMP_SCALE,
            onChange = { doc.sculptToolkitSession = s.copy(stampScale = it) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SculptBoundaryControls(doc: Ditto3dDocument, s: SculptToolkitSession) {
    TippedFieldRow(Ditto3dStrings.sculptTkBoundaryModeLabel(), Ditto3dStrings.sculptTkBoundaryModeTip()) {
        DittoDropdown(
            selected = s.boundaryMode,
            options = BoundaryDeformKind.entries,
            label = { m ->
                when (m) {
                    BoundaryDeformKind.Bend -> Ditto3dStrings.sculptTkBndBend()
                    BoundaryDeformKind.Twist -> Ditto3dStrings.sculptTkBndTwist()
                    BoundaryDeformKind.Expand -> Ditto3dStrings.sculptTkBndExpand()
                    BoundaryDeformKind.Inflate -> Ditto3dStrings.sculptTkBndInflate()
                    BoundaryDeformKind.Smooth -> Ditto3dStrings.sculptTkBndSmooth()
                }
            },
            onSelect = { doc.sculptToolkitSession = s.copy(boundaryMode = it) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SculptSceneProjectControls(doc: Ditto3dDocument, meshId: Long, s: SculptToolkitSession) {
    val others = doc.state.order.mapNotNull { doc.state.objectsById[it] }.filter { it.isMesh && it.id != meshId }
    val selected = resolveProjectTarget(doc, meshId, s.projectTargetId)
    val options = listOf(0L) + others.map { it.id }
    val names = others.associate { it.id to it.name }
    TippedFieldRow(Ditto3dStrings.sculptTkProjectTargetLabel(), Ditto3dStrings.sculptTkProjectTargetTip()) {
        DittoDropdown(
            selected = selected.takeIf { it in options } ?: 0L,
            options = options,
            label = { id -> if (id == 0L) Ditto3dStrings.modTargetNone() else (names[id] ?: "#$id") },
            onSelect = { id -> doc.sculptToolkitSession = s.copy(projectTargetId = id) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SculptToolkitTrimAndMaskRow(doc: Ditto3dDocument, s: SculptToolkitSession) {
    TippedFieldRow(Ditto3dStrings.sculptTkThicknessLabel(), Ditto3dStrings.sculptTkThicknessTip()) {
        DittoSliderField(
            value = s.extractThickness,
            range = 0f..MAX_EXTRACT_THICK,
            onChange = { doc.sculptToolkitSession = s.copy(extractThickness = it) },
            decimals = 3,
            modifier = Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.sculptTkBoxTrim(), modifier = Modifier.weight(1f)) { Ditto3dSculptToolkit.runBoxTrim(doc) }
        Button(Ditto3dStrings.sculptTkMaskExtract(), modifier = Modifier.weight(1f)) { Ditto3dSculptToolkit.runMaskExtract(doc) }
        Button(Ditto3dStrings.sculptTkMaskSlice(), modifier = Modifier.weight(1f)) { Ditto3dSculptToolkit.runMaskSlice(doc) }
    }
}

@Composable
private fun SculptToolkitPivotControls(doc: Ditto3dDocument, s: SculptToolkitSession) {
    TippedFieldRow(Ditto3dStrings.sculptTkPivotModeLabel(), Ditto3dStrings.sculptTkPivotModeTip()) {
        DittoDropdown(
            selected = s.pivotMode,
            options = listOf(
                SculptPivotModeKind.Origin,
                SculptPivotModeKind.UnmaskedCenter,
                SculptPivotModeKind.MaskBorder,
                SculptPivotModeKind.SurfacePoint,
            ),
            label = { m ->
                when (m) {
                    SculptPivotModeKind.Origin -> Ditto3dStrings.sculptTkPivotOrigin()
                    SculptPivotModeKind.UnmaskedCenter -> Ditto3dStrings.sculptTkPivotUnmasked()
                    SculptPivotModeKind.MaskBorder -> Ditto3dStrings.sculptTkPivotBorder()
                    else -> Ditto3dStrings.sculptTkPivotSurface()
                }
            },
            onSelect = { doc.sculptToolkitSession = s.copy(pivotMode = it) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.sculptTkPivotMoveY(), Ditto3dStrings.sculptTkPivotMoveYTip()) {
        DittoSliderField(
            value = s.transformMoveY,
            range = -MAX_PIVOT_MOVE..MAX_PIVOT_MOVE,
            onChange = { doc.sculptToolkitSession = s.copy(transformMoveY = it) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.sculptTkPivotRotDeg(), Ditto3dStrings.sculptTkPivotRotDegTip()) {
        DittoSliderField(
            value = s.transformRotDeg,
            range = -MAX_STAMP_DEG..MAX_STAMP_DEG,
            onChange = { doc.sculptToolkitSession = s.copy(transformRotDeg = it) },
            decimals = 0,
            suffix = "°",
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.sculptTkPivotScale(), Ditto3dStrings.sculptTkPivotScaleTip()) {
        DittoSliderField(
            value = s.transformScale,
            range = MIN_PIVOT_SCALE..MAX_PIVOT_SCALE,
            onChange = { doc.sculptToolkitSession = s.copy(transformScale = it) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.sculptTkPivotCompute(), modifier = Modifier.weight(1f)) { Ditto3dSculptToolkit.computePivot(doc) }
        Button(Ditto3dStrings.sculptTkPivotApply(), modifier = Modifier.weight(1f)) { Ditto3dSculptToolkit.applyMaskedTransform(doc) }
    }
}
