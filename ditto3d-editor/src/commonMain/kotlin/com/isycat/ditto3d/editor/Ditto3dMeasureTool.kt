package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.FeatureMeasureMath
import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.kernel.RayQuery
import kotlinx.coroutines.launch
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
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
    return MeasuredFeature.Face(meshId, faceIdx, centroid, direction, verts)
}

@Composable
internal fun MeasureHudPill(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val session = doc.measureSession
    if (!session.active) return
    val colors = LocalColors.current
    val shape = RoundedCornerShape(10.dp)
    val unit = doc.state.viewportPrefs.lengthUnit
    val readout = when {
        session.result != null -> {
            val r = session.result
            "${r.featureA.label} ↔ ${r.featureB.label}   |   ${r.formatSummary(unit)}"
        }
        session.featureA != null -> Labels.inputMeasureNext(session.featureA.label)
        else -> Labels.inputMeasureFirst()
    }
    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.panelRaised.copy(alpha = 0.92f))
            .border(1.dp, colors.accent.copy(alpha = 0.65f), shape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ditto3dActionIcons.measure, size = 14.dp, tint = colors.accent)
        Label(readout, style = LocalType.current.small, color = colors.text)
        if (session.featureA != null || session.result != null) {
            IconButton(
                icon = Icons.Trash,
                tooltip = Labels.inputMeasureClear(),
                size = 20.dp,
                iconSize = 12.dp,
                onClick = { Ditto3dMeasureTool.clear(doc) },
            )
        }
        IconButton(
            icon = Icons.Close,
            tooltip = Labels.inputMeasureClose(),
            size = 20.dp,
            iconSize = 12.dp,
            onClick = { Ditto3dMeasureTool.close(doc) },
        )
    }
}
