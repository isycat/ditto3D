package com.isycat.ditto3d.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.FloatingContent
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.Side
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.floating
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.FeatureMeasureMath
import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.core.projector
import com.isycat.ditto3d.kernel.RayQuery
import kotlinx.coroutines.launch
import kotlin.math.abs
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private const val MEASURE_VERT_NDC_RADIUS = 0.045f
private const val MEASURE_EDGE_NDC_RADIUS = 0.055f
private const val NORMAL_EPS = 1e-6f

/**
 * CAD-grade feature-snapping Measure tool: snaps directly onto actual geometry features
 * (Vertex, Edge, Face) across visible meshes and displays only non-redundant measurements
 * (single distance when exact, min/max only when distinct, angle when meaningful).
 */
internal object Ditto3dMeasureTool {
    fun toggle(doc: Ditto3dDocument) {
        val nextActive = !doc.measureSession.active
        doc.constructionTool = null
        doc.measureSession = if (nextActive) {
            MeasureSessionState(active = true)
        } else {
            MeasureSessionState(active = false)
        }
        doc.announce(if (nextActive) Labels.inputMeasureOn() else Labels.inputMeasureOff())
        doc.requestRender()
    }

    fun clear(doc: Ditto3dDocument) {
        doc.measureSession = MeasureSessionState(active = doc.measureSession.active)
        doc.requestRender()
    }

    fun close(doc: Ditto3dDocument) {
        doc.measureSession = MeasureSessionState(active = false)
        doc.requestRender()
    }

    fun pickAt(doc: Ditto3dDocument, normX: Float, normY: Float) {
        val snap = doc.state
        val meshIds = snap.order.filter { id ->
            val obj = snap.objectById(id)
            obj != null && obj.isMesh && snap.isEffectivelyVisible(id)
        }
        if (meshIds.isEmpty()) return
        val cam = doc.camera
        val aspect = doc.viewportAspect()
        val ndcX = normX * 2f - 1f
        val ndcY = 1f - normY * 2f
        val vp = cam.viewProjectionMatrix(aspect)
        val ray = cam.screenRay(normX, normY, aspect)
        val query = MeasurePickQuery(meshIds, snap.editContext, vp, ndcX, ndcY, ray)
        doc.context.scope.launch {
            val picked = snapFeatureOnKernel(doc, query) ?: return@launch
            val cur = doc.measureSession
            val next = if (cur.featureA == null || cur.result != null) {
                MeasureSessionState(active = true, featureA = picked, result = null)
            } else {
                val res = FeatureMeasureMath.measure(cur.featureA, picked)
                MeasureSessionState(active = true, featureA = cur.featureA, result = res)
            }
            doc.measureSession = next
            doc.requestRender()
        }
    }

    private data class MeasurePickQuery(
        val meshIds: List<Long>,
        val ctx: EditContext,
        val vp: FloatArray,
        val ndcX: Float,
        val ndcY: Float,
        val ray: com.isycat.ditto3d.core.Ray3,
    )

    private suspend fun snapFeatureOnKernel(doc: Ditto3dDocument, q: MeasurePickQuery): MeasuredFeature? {
        val hit = doc.raycaster.raycastScene(
            RayQuery(q.ray.origin.x, q.ray.origin.y, q.ray.origin.z, q.ray.direction.x, q.ray.direction.y, q.ray.direction.z),
        )
        val orderedMeshes = if (hit != null && hit.meshId in q.meshIds) {
            listOf(hit.meshId) + q.meshIds.filter { it != hit.meshId }
        } else {
            q.meshIds
        }
        val autoMode = q.ctx == EditContext.Object || q.ctx == EditContext.Scene
        if (q.ctx == EditContext.Vertex || autoMode) {
            trySnapVertex(doc, orderedMeshes, q)?.let { return it }
        }
        if (q.ctx == EditContext.Edge || autoMode) {
            trySnapEdge(doc, orderedMeshes, q)?.let { return it }
        }
        return hit?.takeIf { it.meshId in q.meshIds }?.let { doc.input.face(it.meshId, it.hit.faceIndex) }
    }

    private suspend fun trySnapVertex(doc: Ditto3dDocument, meshes: List<Long>, q: MeasurePickQuery): MeasuredFeature.Vertex? {
        for (mid in meshes) {
            val idx = doc.input.pickElementNdc(mid, ElementPick(q.vp, q.ndcX, q.ndcY, MEASURE_VERT_NDC_RADIUS, edge = false))
            if (idx >= 0) {
                doc.input.vertex(mid, idx)?.let { return MeasuredFeature.Vertex(mid, idx, it) }
            }
        }
        return null
    }

    private suspend fun trySnapEdge(doc: Ditto3dDocument, meshes: List<Long>, q: MeasurePickQuery): MeasuredFeature.Edge? {
        for (mid in meshes) {
            val idx = doc.input.pickElementNdc(mid, ElementPick(q.vp, q.ndcX, q.ndcY, MEASURE_EDGE_NDC_RADIUS, edge = true))
            if (idx >= 0) {
                doc.input.edge(mid, idx)?.let { return it }
            }
        }
        return null
    }
}

internal fun measuredFace(meshId: Long, faceIdx: Int, verts: List<Vec3>, triangles: List<Vec3>): MeasuredFeature.Face? {
    if (verts.isEmpty()) return null
    var normal = Vec3.ZERO
    for (i in triangles.indices step 3) {
        val a = triangles[i]
        normal += (triangles[i + 1] - a).cross(triangles[i + 2] - a)
    }
    val centroid = verts.fold(Vec3.ZERO) { acc, point -> acc + point } * (1f / verts.size)
    val direction = if (normal.length() > NORMAL_EPS) normal.normalized() else Vec3.UNIT_Y
    return MeasuredFeature.Face(meshId, faceIdx, centroid, direction, verts, triangles)
}

/** How far the readout stands from the lower edge: clear of the bar. */
internal val MEASURE_ABOVE_BAR = 72.dp
private val READOUT_HEIGHT = 36.dp
private val LABEL_BESIDE_LINE = 12.dp
private val PICKED_EDGE_WIDTH = 3.dp

/** The long arrow: the short one is drawn as a colored emoji where the font lacks it. */
private const val BOTH_WAYS = "\u27F7"
private val LINE_WIDTH = 1.5.dp
private val END_RADIUS = 5.dp

/** Where a label of [size] starts that stands [gap] beside the middle of the line from [a] to [b], to the right of an upright one. */
internal fun besideLine(a: Offset, b: Offset, size: Size, gap: Float): Offset {
    val along = b - a
    val length = along.getDistance()
    val across = when {
        length == 0f -> Offset(1f, 0f)
        along.y > 0f -> Offset(along.y, -along.x) / length
        else -> Offset(-along.y, along.x) / length
    }
    val reach = gap + (abs(across.x) * size.width + abs(across.y) * size.height) / 2f
    return (a + b) / 2f + across * reach - Offset(size.width, size.height) / 2f
}

@Composable
internal fun MeasureHudPill(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val session = doc.measureSession
    if (!session.active) return
    val unit = doc.state.viewportPrefs.lengthUnit
    val readout = when {
        session.result != null -> {
            val r = session.result
            "${r.featureA.label} $BOTH_WAYS ${r.featureB.label}   |   ${r.formatSummary(unit)}"
        }
        session.featureA != null -> Labels.inputMeasureNext(session.featureA.label)
        else -> Labels.inputMeasureFirst()
    }
    Row(
        modifier = modifier.floating(Floating.Bar).height(READOUT_HEIGHT).padding(start = 12.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FloatingContent {
            Icon(Ditto3dActionIcons.measure, null, size = 16.dp, tint = Ditto.colors.primary)
            Text(readout)
            if (session.featureA != null || session.result != null) {
                IconButton(
                    DittoIcons.Delete,
                    Labels.inputMeasureClear(),
                    { Ditto3dMeasureTool.clear(doc) },
                    size = IconSize.Small,
                    tipSide = Side.Above,
                )
            }
            IconButton(
                DittoIcons.Close,
                Labels.inputMeasureClose(),
                { Ditto3dMeasureTool.close(doc) },
                size = IconSize.Small,
                keys = listOf("Esc"),
                tipSide = Side.Above,
            )
        }
    }
}

/** The measured features and the line between them, drawn on the model with its length beside it. */
@Composable
internal fun MeasureOnModel(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val session = doc.measureSession
    val features = session.result?.let { listOf(it.featureA, it.featureB) } ?: listOfNotNull(session.featureA)
    if (features.isEmpty()) return
    val picked = Ditto.colors.primary
    BoxWithConstraints(modifier) {
        val projector = doc.shownCamera.projector(constraints.maxWidth, constraints.maxHeight)
        fun onView(point: Vec3): Offset? {
            val px = projector?.project(point) ?: return null
            return if (px.isValid) Offset(px.x, px.y) else null
        }
        val ends = (session.result?.let { listOf(it.lineA, it.lineB) } ?: features.map { it.anchor }).mapNotNull(::onView)
        Canvas(Modifier.fillMaxSize()) {
            for (edge in features.filterIsInstance<MeasuredFeature.Edge>()) {
                val a = onView(edge.a)
                val b = onView(edge.b)
                if (a != null && b != null) drawLine(picked, a, b, PICKED_EDGE_WIDTH.toPx(), StrokeCap.Round)
            }
            if (ends.size == 2) drawLine(Color.White, ends[0], ends[1], LINE_WIDTH.toPx())
            for (end in ends) {
                drawCircle(Color.White, END_RADIUS.toPx(), end)
                drawCircle(Color.Black, END_RADIUS.toPx(), end, style = Stroke(LINE_WIDTH.toPx()))
            }
        }
        val result = session.result
        if (result != null && ends.size == 2) {
            Box(
                Modifier
                    .layout { measurable, limits ->
                        val label = measurable.measure(limits.copy(minWidth = 0, minHeight = 0))
                        layout(limits.maxWidth, limits.maxHeight) {
                            label.place(
                                besideLine(
                                    ends[0],
                                    ends[1],
                                    Size(label.width.toFloat(), label.height.toFloat()),
                                    LABEL_BESIDE_LINE.toPx(),
                                ).round(),
                            )
                        }
                    }
                    .floating(Floating.Tooltip)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                val length = result.formatLine(doc.state.viewportPrefs.lengthUnit)
                FloatingContent { Text(length, style = Ditto.type.small.copy(fontWeight = FontWeight.SemiBold)) }
            }
        }
    }
}
