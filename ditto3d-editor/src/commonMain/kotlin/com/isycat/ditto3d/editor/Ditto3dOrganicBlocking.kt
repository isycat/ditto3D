package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.SwitchRow
import com.isycat.ditto3d.core.BezierControlPoint
import com.isycat.ditto3d.core.BezierCurveSpec
import com.isycat.ditto3d.core.CurveProfileKind
import com.isycat.ditto3d.core.MetaballElementSpec
import com.isycat.ditto3d.core.MetaballFieldSpec
import com.isycat.ditto3d.core.MetaballPrimKind
import com.isycat.ditto3d.core.NurbsControlPoint
import com.isycat.ditto3d.core.NurbsSurfaceSpec
import com.isycat.ditto3d.core.OrganicObjectData
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch
import toolkit.ui.Icons
import kotlin.math.PI

private const val MAX_BEZIER_RADIUS = 0.8f
private const val MIN_BEZIER_RADIUS = 0.02f
private const val MIN_BEZIER_SIDES = 3
private const val MAX_BEZIER_SIDES = 32
private const val MIN_BEZIER_SAMPLES = 4
private const val MAX_BEZIER_SAMPLES = 32
private const val MIN_TAPER = 0.1f
private const val MAX_TAPER = 2.5f
private const val MAX_TWIST = (2 * PI).toFloat()
private const val NURBS_GRID_DIM = 4
private const val MIN_NURBS_RES = 4
private const val MAX_NURBS_RES = 32
private const val MIN_NURBS_WEIGHT = 0.2f
private const val MAX_NURBS_WEIGHT = 5.0f
private const val MIN_META_THRESH = 0.15f
private const val MAX_META_THRESH = 0.85f
private const val MIN_META_VOXEL = 0.06f
private const val MAX_META_VOXEL = 0.35f
private const val NURBS_PATCH_HALF = 1.5f
private const val NURBS_DEGREE = 3
private const val META_OFFSET_STEP = 0.45f
private const val META_DEFAULT_RAD = 0.6f

/** Where a new last point of a curve stands from the one before it. */
private val NEXT_POINT = Vec3(0.75f, 0.25f, 0f)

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
        val edit = Any()
        val change = { all: Map<Long, OrganicObjectData> -> all + (meshId to next) }
        doc.history.organic.show(edit, change)
        doc.context.scope.launch {
            try {
                val name = doc.state.objectById(meshId)?.name.orEmpty()
                doc.history.run(name, EditScope.mesh(meshId, merge = "organic")) {
                    doc.history.organic.change(change)
                    evaluateOrganic(doc, meshId, next)
                    doc.refreshGeometryAfterEdit(meshId)
                }
            } finally {
                doc.history.organic.done(edit)
            }
        }
    }

    fun convertToMesh(doc: Ditto3dDocument, meshId: Long) {
        doc.history.edit(Ditto3dStrings.organicBakeMesh(), EditScope()) { doc.history.organic.change { it - meshId } }
    }
}

private fun spawnOrganic(doc: Ditto3dDocument, label: String, data: OrganicObjectData) {
    doc.history.edit(label, EditScope()) {
        val newId = evaluateOrganic(doc, 0L, data)
        if (newId <= 0L) return@edit
        doc.history.organic.changeNow { it + (newId to data) }
        doc.addObjects(listOf(doc.primitives.objectInfo(newId, label)), label)
    }
}

private suspend fun evaluateOrganic(doc: Ditto3dDocument, targetId: Long, data: OrganicObjectData): Long = when (data) {
    is OrganicObjectData.Bezier -> doc.primitives.organic.evaluateBezierCurve(targetId, data.spec)
    is OrganicObjectData.Nurbs -> doc.primitives.organic.evaluateNurbsSurface(targetId, Ditto3dOrganicBlocking.buildNurbsSpec(data))
    is OrganicObjectData.Metaball -> doc.primitives.organic.evaluateMetaballField(targetId, data.spec)
}

/** The settings of a curve, surface or metaball, while the object can still be changed as one. */
internal fun organicPanel(doc: Ditto3dDocument, meshId: Long): PanelSpec? {
    val data = doc.organicObjectsById[meshId] ?: return null
    val (title, icon) = when (data) {
        is OrganicObjectData.Bezier -> Ditto3dStrings.organicSectionBezier() to Icons.Spline
        is OrganicObjectData.Nurbs -> Ditto3dStrings.organicSectionNurbs() to Icons.Grid
        is OrganicObjectData.Metaball -> Ditto3dStrings.organicSectionMetaball() to Ditto3dActionIcons.organicMesh
    }
    return workspacePanel(
        key = PanelKey.Organic,
        title = title,
        icon = icon,
        actions = { AddToOrganicButton(data) { Ditto3dOrganicBlocking.updateOrganic(doc, meshId, it) } },
        menu = {
            listOfNotNull(
                removeLastItem(data) { Ditto3dOrganicBlocking.updateOrganic(doc, meshId, it) },
                MenuItem(Ditto3dStrings.organicBakeMesh()) { Ditto3dOrganicBlocking.convertToMesh(doc, meshId) },
            )
        },
    ) { OrganicRows(doc, meshId, data) }
}

/** A curve gets a point after its last one, and a metaball field a shape of the kind picked. */
@Composable
private fun AddToOrganicButton(data: OrganicObjectData, set: (OrganicObjectData) -> Unit) = when (data) {
    is OrganicObjectData.Bezier -> IconButton(DittoIcons.Add, Ditto3dStrings.organicPointAdd(), {
        val tip = data.spec.points.last()
        set(OrganicObjectData.Bezier(data.spec.copy(points = data.spec.points + tip.copy(pos = tip.pos + NEXT_POINT))))
    })
    is OrganicObjectData.Metaball -> AddFromMenuButton(Ditto3dStrings.organicMetaAdd()) {
        val elements = data.spec.elements
        fun item(name: String, element: MetaballElementSpec) = MenuItem(name) {
            set(OrganicObjectData.Metaball(data.spec.copy(elements = elements + element)))
        }
        val beside = Vec3((elements.size - 1) * META_OFFSET_STEP, 0.6f, 0f)
        listOf(
            item(Ditto3dStrings.organicMetaAddBall(), MetaballElementSpec(MetaballPrimKind.Ball, beside, radius = META_DEFAULT_RAD)),
            item(
                Ditto3dStrings.organicMetaAddCapsule(),
                MetaballElementSpec(MetaballPrimKind.Capsule, Vec3(0f, 0.5f, 0f), Vec3(0f, 1.5f, 0f), radius = 0.4f),
            ),
            item(
                Ditto3dStrings.organicMetaAddCut(),
                MetaballElementSpec(MetaballPrimKind.Ball, Vec3(0f, 0.6f, 0.35f), radius = 0.45f, negative = true),
            ),
        )
    }
    is OrganicObjectData.Nurbs -> Unit
}

/** Takes the last point of a curve or the last shape of a metaball field away, as long as enough stay. */
private fun removeLastItem(data: OrganicObjectData, set: (OrganicObjectData) -> Unit): MenuItem? = when (data) {
    is OrganicObjectData.Bezier -> MenuItem(Ditto3dStrings.organicPointRemove(), enabled = data.spec.points.size > 2) {
        set(OrganicObjectData.Bezier(data.spec.copy(points = data.spec.points.dropLast(1))))
    }
    is OrganicObjectData.Metaball -> MenuItem(Ditto3dStrings.organicMetaRemove(), enabled = data.spec.elements.size > 1) {
        set(OrganicObjectData.Metaball(data.spec.copy(elements = data.spec.elements.dropLast(1))))
    }
    is OrganicObjectData.Nurbs -> null
}

@Composable
private fun OrganicRows(doc: Ditto3dDocument, meshId: Long, data: OrganicObjectData) {
    val length = doc.sceneLength()
    val set = { next: OrganicObjectData -> Ditto3dOrganicBlocking.updateOrganic(doc, meshId, next) }
    when (data) {
        is OrganicObjectData.Bezier -> BezierRows(data.spec, length) { set(OrganicObjectData.Bezier(it)) }
        is OrganicObjectData.Nurbs -> NurbsRows(data, length, set)
        is OrganicObjectData.Metaball -> MetaballRows(data.spec, length) { set(OrganicObjectData.Metaball(it)) }
    }
}

private fun CurveProfileKind.label(): String = when (this) {
    CurveProfileKind.Circle -> Ditto3dStrings.organicProfCircle()
    CurveProfileKind.Square -> Ditto3dStrings.organicProfSquare()
    CurveProfileKind.Ribbon -> Ditto3dStrings.organicProfRibbon()
    CurveProfileKind.Star -> Ditto3dStrings.organicProfStar()
}

@Composable
private fun BezierRows(spec: BezierCurveSpec, length: SceneLength, set: (BezierCurveSpec) -> Unit) {
    SelectRow(
        name = Ditto3dStrings.organicProfileLabel(),
        options = CurveProfileKind.entries.map { Option(it, it.label()) },
        chosen = spec.profile,
        onChoose = { set(spec.copy(profile = it)) },
        tip = Ditto3dStrings.organicProfileTip(),
    )
    NumberRow(
        name = Ditto3dStrings.organicRadiusLabel(),
        value = spec.baseRadius,
        range = MIN_BEZIER_RADIUS..MAX_BEZIER_RADIUS,
        onSet = { set(spec.copy(baseRadius = it)) },
        reading = length.fineReading,
        tip = Ditto3dStrings.organicRadiusTip(),
    )
    CountRow(
        name = Ditto3dStrings.organicSidesLabel(),
        value = spec.sides,
        range = MIN_BEZIER_SIDES..MAX_BEZIER_SIDES,
        onChange = { set(spec.copy(sides = it)) },
        tip = Ditto3dStrings.organicSidesTip(),
    )
    CountRow(
        name = Ditto3dStrings.organicSamplesLabel(),
        value = spec.samplesPerSeg,
        range = MIN_BEZIER_SAMPLES..MAX_BEZIER_SAMPLES,
        onChange = { set(spec.copy(samplesPerSeg = it)) },
        tip = Ditto3dStrings.organicSamplesTip(),
    )
    BezierTipRows(spec, set)
    SwitchRow(Ditto3dStrings.organicCyclicLabel(), spec.cyclic, { set(spec.copy(cyclic = it)) })
    SwitchRow(Ditto3dStrings.organicCapsLabel(), spec.fillCaps, { set(spec.copy(fillCaps = it)) })
}

/** The last point of the curve: its size and its turn. */
@Composable
private fun BezierTipRows(spec: BezierCurveSpec, set: (BezierCurveSpec) -> Unit) {
    val tip = spec.points.last()
    fun setTip(point: BezierControlPoint) = set(spec.copy(points = spec.points.dropLast(1) + point))
    NumberRow(
        name = Ditto3dStrings.organicPointTaper(),
        value = tip.radius,
        range = MIN_TAPER..MAX_TAPER,
        onSet = { setTip(tip.copy(radius = it)) },
        reading = Reading.Percent,
        tip = Ditto3dStrings.organicPointTaperTip(),
    )
    NumberRow(
        name = Ditto3dStrings.organicPointTwist(),
        value = tip.tilt,
        range = -MAX_TWIST..MAX_TWIST,
        onSet = { setTip(tip.copy(tilt = it)) },
        reading = Reading.Radians,
        tip = Ditto3dStrings.organicPointTwistTip(),
    )
}

@Composable
private fun NurbsRows(data: OrganicObjectData.Nurbs, length: SceneLength, set: (OrganicObjectData) -> Unit) {
    CountRow(
        name = Ditto3dStrings.organicNurbsResLabel(),
        value = data.res,
        range = MIN_NURBS_RES..MAX_NURBS_RES,
        onChange = { set(data.copy(res = it)) },
        tip = Ditto3dStrings.organicNurbsResTip(),
    )
    NumberRow(
        name = Ditto3dStrings.organicNurbsDomeLabel(),
        value = data.domeHeight,
        range = -NURBS_PATCH_HALF..NURBS_PATCH_HALF,
        onSet = { set(data.copy(domeHeight = it)) },
        reading = length.reading,
        tip = Ditto3dStrings.organicNurbsDomeTip(),
    )
    NumberRow(
        name = Ditto3dStrings.organicNurbsWeightLabel(),
        value = data.centerWeight,
        range = MIN_NURBS_WEIGHT..MAX_NURBS_WEIGHT,
        onSet = { set(data.copy(centerWeight = it)) },
        tip = Ditto3dStrings.organicNurbsWeightTip(),
    )
}

@Composable
private fun MetaballRows(spec: MetaballFieldSpec, length: SceneLength, set: (MetaballFieldSpec) -> Unit) {
    NumberRow(
        name = Ditto3dStrings.organicMetaThreshLabel(),
        value = spec.threshold,
        range = MIN_META_THRESH..MAX_META_THRESH,
        onSet = { set(spec.copy(threshold = it)) },
        reading = Reading.Percent,
        tip = Ditto3dStrings.organicMetaThreshTip(),
    )
    NumberRow(
        name = Ditto3dStrings.organicMetaVoxelLabel(),
        value = spec.voxelSize,
        range = MIN_META_VOXEL..MAX_META_VOXEL,
        onSet = { set(spec.copy(voxelSize = it)) },
        reading = length.fineReading,
        tip = Ditto3dStrings.organicMetaVoxelTip(),
    )
    PropertyRow(Ditto3dStrings.organicMetaCount()) { ReadValue("${spec.elements.size}") }
}
