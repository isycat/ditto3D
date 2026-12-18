package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BezierControlPoint
import com.isycat.ditto3d.core.BezierCurveSpec
import com.isycat.ditto3d.core.CurveProfileKind
import com.isycat.ditto3d.core.MetaballElementSpec
import com.isycat.ditto3d.core.MetaballFieldSpec
import com.isycat.ditto3d.core.MetaballPrimKind
import com.isycat.ditto3d.core.NurbsControlPoint
import com.isycat.ditto3d.core.NurbsSurfaceSpec
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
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
import toolkit.ui.model.Edit
import kotlin.math.PI

private const val MAX_BEZIER_RADIUS = 0.8f
private const val MIN_BEZIER_RADIUS = 0.02f
private const val MIN_BEZIER_SIDES = 3
private const val MAX_BEZIER_SIDES = 32
private const val MIN_BEZIER_SAMPLES = 4
private const val MAX_BEZIER_SAMPLES = 32
private const val MIN_TAPER = 0.1f
private const val MAX_TAPER = 2.5f
private const val MAX_TWIST_DEG = 360f
private const val NURBS_GRID_DIM = 4
private const val MIN_NURBS_RES = 4
private const val MAX_NURBS_RES = 32
private const val MIN_NURBS_WEIGHT = 0.2f
private const val MAX_NURBS_WEIGHT = 5.0f
private const val MIN_META_THRESH = 0.15f
private const val MAX_META_THRESH = 0.85f
private const val MIN_META_VOXEL = 0.06f
private const val MAX_META_VOXEL = 0.35f
private const val DEG_TO_RAD_ORG = (PI / 180.0).toFloat()
private const val RAD_TO_DEG_ORG = (180.0 / PI).toFloat()
private const val NURBS_PATCH_HALF = 1.5f
private const val NURBS_DEGREE = 3
private const val META_OFFSET_STEP = 0.45f
private const val META_DEFAULT_RAD = 0.6f

private val DEFAULT_BEZIER_POINTS = listOf(
    BezierControlPoint(Vec3(-1.5f, 0.2f, 0f), radius = 1.0f, tilt = 0f),
    BezierControlPoint(Vec3(-0.5f, 1.0f, 0.4f), radius = 1.15f, tilt = 0f),
    BezierControlPoint(Vec3(0.5f, 0.4f, -0.4f), radius = 0.85f, tilt = 0f),
    BezierControlPoint(Vec3(1.5f, 1.2f, 0f), radius = 0.5f, tilt = 0f),
)

private val DEFAULT_METABALL_ELEMENTS = listOf(
    MetaballElementSpec(MetaballPrimKind.Ball, Vec3(-0.45f, 0.6f, 0f), radius = META_DEFAULT_RAD),
    MetaballElementSpec(MetaballPrimKind.Ball, Vec3(0.45f, 0.6f, 0f), radius = META_DEFAULT_RAD),
    MetaballElementSpec(MetaballPrimKind.Capsule, Vec3(0f, 0.6f, 0f), Vec3(0f, 1.35f, 0f), radius = 0.42f),
)

internal sealed interface OrganicObjectData {
    data class Bezier(val spec: BezierCurveSpec) : OrganicObjectData
    data class Nurbs(val domeHeight: Float = 0.85f, val centerWeight: Float = 1.5f, val res: Int = 16) : OrganicObjectData
    data class Metaball(val spec: MetaballFieldSpec) : OrganicObjectData
}

internal object Ditto3dOrganicBlocking {
    fun defaultBezierSpec(): BezierCurveSpec = BezierCurveSpec(points = DEFAULT_BEZIER_POINTS)

    fun buildNurbsSpec(data: OrganicObjectData.Nurbs): NurbsSurfaceSpec {
        val grid = buildList {
            for (v in 0 until NURBS_GRID_DIM) {
                val fv = v.toFloat() / (NURBS_GRID_DIM - 1)
                val z = (fv * 2f - 1f) * NURBS_PATCH_HALF
                for (u in 0 until NURBS_GRID_DIM) {
                    val fu = u.toFloat() / (NURBS_GRID_DIM - 1)
                    val x = (fu * 2f - 1f) * NURBS_PATCH_HALF
                    val interior = u in 1..(NURBS_GRID_DIM - 2) && v in 1..(NURBS_GRID_DIM - 2)
                    val y = if (interior) data.domeHeight else 0f
                    val w = if (interior) data.centerWeight else 1f
                    add(NurbsControlPoint(Vec3(x, y, z), weight = w))
                }
            }
        }
        return NurbsSurfaceSpec(NURBS_GRID_DIM, NURBS_GRID_DIM, NURBS_DEGREE, NURBS_DEGREE, grid, data.res, data.res)
    }

    fun defaultMetaballSpec(): MetaballFieldSpec = MetaballFieldSpec(elements = DEFAULT_METABALL_ELEMENTS)

    fun addBezierCurve(doc: Ditto3dDocument) =
        spawnOrganic(doc, Ditto3dStrings.organicAddBezier(), OrganicObjectData.Bezier(defaultBezierSpec()))

    fun addNurbsSurface(doc: Ditto3dDocument) = spawnOrganic(doc, Ditto3dStrings.organicAddNurbs(), OrganicObjectData.Nurbs())

    fun addMetaballCluster(doc: Ditto3dDocument) =
        spawnOrganic(doc, Ditto3dStrings.organicAddMetaball(), OrganicObjectData.Metaball(defaultMetaballSpec()))

    fun updateOrganic(doc: Ditto3dDocument, meshId: Long, next: OrganicObjectData) {
        doc.organicObjectsById = doc.organicObjectsById + (meshId to next)
        doc.context.scope.launch {
            evaluateOrganic(doc, meshId, next)
            val name = doc.state.objectsById[meshId]?.name.orEmpty()
            val info = doc.primitives.objectInfo(meshId, name)
            doc.state = doc.state.withUpdatedObject(meshId) {
                it.copy(
                    vertexCount = info.vertexCount,
                    triangleCount = info.triangleCount,
                    edgeCount = info.edgeCount,
                    bounds = info.bounds,
                )
            }
            doc.requestRender()
        }
    }

    fun convertToMesh(doc: Ditto3dDocument, meshId: Long) {
        doc.organicObjectsById = doc.organicObjectsById - meshId
    }
}

private fun spawnOrganic(doc: Ditto3dDocument, label: String, data: OrganicObjectData) {
    doc.context.scope.launch {
        val newId = evaluateOrganic(doc, 0L, data)
        if (newId <= 0L) return@launch
        val info = doc.primitives.objectInfo(newId, label)
        doc.undo.perform(
            object : Edit {
                override val name: String = label
                override fun apply() {
                    doc.organicObjectsById = doc.organicObjectsById + (newId to data)
                    doc.state = doc.state.withAddedObject(info, select = true)
                    doc.requestRender()
                }
                override fun revert() {
                    doc.organicObjectsById = doc.organicObjectsById - newId
                    doc.state = doc.state.withRemovedObject(newId)
                    doc.requestRender()
                }
            },
        )
    }
}

private suspend fun evaluateOrganic(doc: Ditto3dDocument, targetId: Long, data: OrganicObjectData): Long = when (data) {
    is OrganicObjectData.Bezier -> doc.primitives.organic.evaluateBezierCurve(targetId, data.spec)
    is OrganicObjectData.Nurbs -> doc.primitives.organic.evaluateNurbsSurface(targetId, Ditto3dOrganicBlocking.buildNurbsSpec(data))
    is OrganicObjectData.Metaball -> doc.primitives.organic.evaluateMetaballField(targetId, data.spec)
}

@Composable
internal fun ObjectOrganicSection(doc: Ditto3dDocument, meshId: Long) {
    val data = doc.organicObjectsById[meshId] ?: return
    val title = when (data) {
        is OrganicObjectData.Bezier -> Ditto3dStrings.organicSectionBezier()
        is OrganicObjectData.Nurbs -> Ditto3dStrings.organicSectionNurbs()
        is OrganicObjectData.Metaball -> Ditto3dStrings.organicSectionMetaball()
    }
    InspectorSection(title = title, icon = Icons.Spline) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (data) {
                is OrganicObjectData.Bezier -> BezierControls(doc, meshId, data.spec)
                is OrganicObjectData.Nurbs -> NurbsControls(doc, meshId, data)
                is OrganicObjectData.Metaball -> MetaballControls(doc, meshId, data.spec)
            }
            Button(Ditto3dStrings.organicBakeMesh(), modifier = Modifier.fillMaxWidth()) {
                Ditto3dOrganicBlocking.convertToMesh(doc, meshId)
            }
        }
    }
}

@Composable
private fun BezierControls(doc: Ditto3dDocument, meshId: Long, spec: BezierCurveSpec) {
    TippedFieldRow(Ditto3dStrings.organicProfileLabel(), Ditto3dStrings.organicProfileTip()) {
        DittoDropdown(
            selected = spec.profile,
            options = CurveProfileKind.entries,
            label = { p ->
                when (p) {
                    CurveProfileKind.Circle -> Ditto3dStrings.organicProfCircle()
                    CurveProfileKind.Square -> Ditto3dStrings.organicProfSquare()
                    CurveProfileKind.Ribbon -> Ditto3dStrings.organicProfRibbon()
                    CurveProfileKind.Star -> Ditto3dStrings.organicProfStar()
                }
            },
            onSelect = { Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Bezier(spec.copy(profile = it))) },
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.organicRadiusLabel(), Ditto3dStrings.organicRadiusTip()) {
        DittoSliderField(
            value = spec.baseRadius,
            range = MIN_BEZIER_RADIUS..MAX_BEZIER_RADIUS,
            onChange = { Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Bezier(spec.copy(baseRadius = it))) },
            decimals = 3,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.organicSidesLabel(), Ditto3dStrings.organicSidesTip()) {
        DittoSliderField(
            value = spec.sides.toFloat(),
            range = MIN_BEZIER_SIDES.toFloat()..MAX_BEZIER_SIDES.toFloat(),
            onChange = {
                Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Bezier(spec.copy(sides = it.toInt())))
            },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.organicSamplesLabel(), Ditto3dStrings.organicSamplesTip()) {
        DittoSliderField(
            value = spec.samplesPerSeg.toFloat(),
            range = MIN_BEZIER_SAMPLES.toFloat()..MAX_BEZIER_SAMPLES.toFloat(),
            onChange = {
                Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Bezier(spec.copy(samplesPerSeg = it.toInt())))
            },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
    BezierTipAndPointsRow(doc, meshId, spec)
}

@Composable
private fun BezierTipAndPointsRow(doc: Ditto3dDocument, meshId: Long, spec: BezierCurveSpec) {
    val lastPt = spec.points.last()
    TippedFieldRow(Ditto3dStrings.organicPointTaper(), Ditto3dStrings.organicPointTaperTip()) {
        DittoSliderField(
            value = lastPt.radius,
            range = MIN_TAPER..MAX_TAPER,
            onChange = { r ->
                val updated = spec.points.dropLast(1) + lastPt.copy(radius = r)
                Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Bezier(spec.copy(points = updated)))
            },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.organicPointTwist(), Ditto3dStrings.organicPointTwistTip()) {
        DittoSliderField(
            value = lastPt.tilt * RAD_TO_DEG_ORG,
            range = -MAX_TWIST_DEG..MAX_TWIST_DEG,
            onChange = { deg ->
                val updated = spec.points.dropLast(1) + lastPt.copy(tilt = deg * DEG_TO_RAD_ORG)
                Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Bezier(spec.copy(points = updated)))
            },
            decimals = 0,
            suffix = "°",
            modifier = Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OrganicCheckRow(Ditto3dStrings.organicCyclicLabel(), spec.cyclic) {
            Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Bezier(spec.copy(cyclic = it)))
        }
        OrganicCheckRow(Ditto3dStrings.organicCapsLabel(), spec.fillCaps) {
            Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Bezier(spec.copy(fillCaps = it)))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.organicPointAdd(), modifier = Modifier.weight(1f)) {
            val nextPos = lastPt.pos + Vec3(0.75f, 0.25f, 0f)
            Ditto3dOrganicBlocking.updateOrganic(
                doc,
                meshId,
                OrganicObjectData.Bezier(spec.copy(points = spec.points + lastPt.copy(pos = nextPos))),
            )
        }
        Button(Ditto3dStrings.organicPointRemove(), modifier = Modifier.weight(1f), enabled = spec.points.size > 2) {
            Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Bezier(spec.copy(points = spec.points.dropLast(1))))
        }
    }
}

@Composable
private fun NurbsControls(doc: Ditto3dDocument, meshId: Long, data: OrganicObjectData.Nurbs) {
    TippedFieldRow(Ditto3dStrings.organicNurbsResLabel(), Ditto3dStrings.organicNurbsResTip()) {
        DittoSliderField(
            value = data.res.toFloat(),
            range = MIN_NURBS_RES.toFloat()..MAX_NURBS_RES.toFloat(),
            onChange = { Ditto3dOrganicBlocking.updateOrganic(doc, meshId, data.copy(res = it.toInt())) },
            decimals = 0,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.organicNurbsDomeLabel(), Ditto3dStrings.organicNurbsDomeTip()) {
        DittoSliderField(
            value = data.domeHeight,
            range = -NURBS_PATCH_HALF..NURBS_PATCH_HALF,
            onChange = { Ditto3dOrganicBlocking.updateOrganic(doc, meshId, data.copy(domeHeight = it)) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.organicNurbsWeightLabel(), Ditto3dStrings.organicNurbsWeightTip()) {
        DittoSliderField(
            value = data.centerWeight,
            range = MIN_NURBS_WEIGHT..MAX_NURBS_WEIGHT,
            onChange = { Ditto3dOrganicBlocking.updateOrganic(doc, meshId, data.copy(centerWeight = it)) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MetaballControls(doc: Ditto3dDocument, meshId: Long, spec: MetaballFieldSpec) {
    val colors = LocalColors.current
    val type = LocalType.current
    Label(Ditto3dStrings.organicMetaCount(count = spec.elements.size), style = type.small, color = colors.textMuted)
    TippedFieldRow(Ditto3dStrings.organicMetaThreshLabel(), Ditto3dStrings.organicMetaThreshTip()) {
        DittoSliderField(
            value = spec.threshold,
            range = MIN_META_THRESH..MAX_META_THRESH,
            onChange = { Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Metaball(spec.copy(threshold = it))) },
            decimals = 2,
            modifier = Modifier.weight(1f),
        )
    }
    TippedFieldRow(Ditto3dStrings.organicMetaVoxelLabel(), Ditto3dStrings.organicMetaVoxelTip()) {
        DittoSliderField(
            value = spec.voxelSize,
            range = MIN_META_VOXEL..MAX_META_VOXEL,
            onChange = { Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Metaball(spec.copy(voxelSize = it))) },
            decimals = 3,
            modifier = Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.organicMetaAddBall(), modifier = Modifier.weight(1f)) {
            val offset = (spec.elements.size - 1) * META_OFFSET_STEP
            val next = MetaballElementSpec(MetaballPrimKind.Ball, Vec3(offset, 0.6f, 0f), radius = META_DEFAULT_RAD)
            Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Metaball(spec.copy(elements = spec.elements + next)))
        }
        Button(Ditto3dStrings.organicMetaAddCapsule(), modifier = Modifier.weight(1f)) {
            val next = MetaballElementSpec(MetaballPrimKind.Capsule, Vec3(0f, 0.5f, 0f), Vec3(0f, 1.5f, 0f), radius = 0.4f)
            Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Metaball(spec.copy(elements = spec.elements + next)))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(Ditto3dStrings.organicMetaAddCut(), modifier = Modifier.weight(1f)) {
            val next = MetaballElementSpec(MetaballPrimKind.Ball, Vec3(0f, 0.6f, 0.35f), radius = 0.45f, negative = true)
            Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Metaball(spec.copy(elements = spec.elements + next)))
        }
        Button(Ditto3dStrings.organicMetaRemove(), modifier = Modifier.weight(1f), enabled = spec.elements.size > 1) {
            Ditto3dOrganicBlocking.updateOrganic(doc, meshId, OrganicObjectData.Metaball(spec.copy(elements = spec.elements.dropLast(1))))
        }
    }
}

@Composable
private fun OrganicCheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onChange = onChange)
        Label(label, style = LocalType.current.small, color = LocalColors.current.text)
    }
}
