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
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import kotlinx.coroutines.launch
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import java.lang.foreign.ValueLayout

private const val MEASURE_VERT_NDC_RADIUS = 0.045f
private const val MEASURE_EDGE_NDC_RADIUS = 0.055f
private const val FLOAT_STRIDE = 4L
private const val EDGE_STRIDE = 8L
private const val TRI_STRIDE = 12L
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
        doc.announce(if (nextActive) "Measure Tool: Click first feature" else "Measure Tool Off")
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
            val picked = doc.actor.runOnKernel { scene ->
                snapFeatureOnKernel(scene, query)
            } ?: return@launch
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

    private fun snapFeatureOnKernel(scene: DittoScene, q: MeasurePickQuery): MeasuredFeature? {
        val hit = scene.views.raycastScene(
            RayQuery(q.ray.origin.x, q.ray.origin.y, q.ray.origin.z, q.ray.direction.x, q.ray.direction.y, q.ray.direction.z),
        )
        val orderedMeshes = if (hit != null && hit.meshId in q.meshIds) {
            listOf(hit.meshId) + q.meshIds.filter { it != hit.meshId }
        } else {
            q.meshIds
        }
        val autoMode = q.ctx == EditContext.Object || q.ctx == EditContext.Scene
        if (q.ctx == EditContext.Vertex || autoMode) {
            trySnapVertex(scene, orderedMeshes, q)?.let { return it }
        }
        if (q.ctx == EditContext.Edge || autoMode) {
            trySnapEdge(scene, orderedMeshes, q)?.let { return it }
        }
        return hit?.takeIf { it.meshId in q.meshIds }?.let { readFaceFeature(scene, it.meshId, it.hit.faceIndex) }
    }

    private fun trySnapVertex(scene: DittoScene, meshes: List<Long>, q: MeasurePickQuery): MeasuredFeature.Vertex? {
        for (mid in meshes) {
            val idx = scene.surface.pickElementNdc(mid, q.vp, q.ndcX, q.ndcY, MEASURE_VERT_NDC_RADIUS, edge = false)
            if (idx >= 0) {
                readVertexPos(scene.views.syncRenderView(mid), idx)?.let { return MeasuredFeature.Vertex(mid, idx, it) }
            }
        }
        return null
    }

    private fun trySnapEdge(scene: DittoScene, meshes: List<Long>, q: MeasurePickQuery): MeasuredFeature.Edge? {
        for (mid in meshes) {
            val idx = scene.surface.pickElementNdc(mid, q.vp, q.ndcX, q.ndcY, MEASURE_EDGE_NDC_RADIUS, edge = true)
            if (idx >= 0) {
                readEdgeFeature(scene, mid, idx)?.let { return it }
            }
        }
        return null
    }

    private fun readEdgeFeature(scene: DittoScene, meshId: Long, edgeIdx: Int): MeasuredFeature.Edge? {
        val ov = scene.views.syncEditOverlay(meshId)
        if (edgeIdx !in 0 until ov.edges.edgeCount) return null
        val rv = scene.views.syncRenderView(meshId)
        val v0 = ov.edges.edgePairs.get(ValueLayout.JAVA_INT, edgeIdx.toLong() * EDGE_STRIDE)
        val v1 = ov.edges.edgePairs.get(ValueLayout.JAVA_INT, edgeIdx.toLong() * EDGE_STRIDE + FLOAT_STRIDE)
        val a = readVertexPos(rv, v0)
        val b = readVertexPos(rv, v1)
        return if (a != null && b != null) MeasuredFeature.Edge(meshId, edgeIdx, a, b) else null
    }

    private fun readFaceFeature(scene: DittoScene, meshId: Long, faceIdx: Int): MeasuredFeature.Face? {
        if (faceIdx < 0) return null
        val rv = scene.views.syncRenderView(meshId)
        val t2f = scene.surface.triToFace(meshId)
        val triCount = minOf(rv.triCount, t2f.count)
        val vertSet = LinkedHashSet<Int>()
        var nx = 0f
        var ny = 0f
        var nz = 0f
        for (t in 0 until triCount) {
            if (t2f.triToFace.get(ValueLayout.JAVA_INT, t.toLong() * FLOAT_STRIDE) == faceIdx) {
                val base = t.toLong() * TRI_STRIDE
                val i0 = rv.triIndices.get(ValueLayout.JAVA_INT, base)
                val i1 = rv.triIndices.get(ValueLayout.JAVA_INT, base + FLOAT_STRIDE)
                val i2 = rv.triIndices.get(ValueLayout.JAVA_INT, base + FLOAT_STRIDE * 2L)
                vertSet.add(i0)
                vertSet.add(i1)
                vertSet.add(i2)
                val a = readVertexPos(rv, i0)
                val b = readVertexPos(rv, i1)
                val c = readVertexPos(rv, i2)
                if (a != null && b != null && c != null) {
                    val cross = (b - a).cross(c - a)
                    nx += cross.x
                    ny += cross.y
                    nz += cross.z
                }
            }
        }
        val verts = vertSet.mapNotNull { readVertexPos(rv, it) }
        if (verts.isEmpty()) return null
        val inv = 1f / verts.size.toFloat()
        val centroid = Vec3(
            verts.sumOf { it.x.toDouble() }.toFloat() * inv,
            verts.sumOf { it.y.toDouble() }.toFloat() * inv,
            verts.sumOf { it.z.toDouble() }.toFloat() * inv,
        )
        val nVec = Vec3(nx, ny, nz).takeIf { it.length() > NORMAL_EPS }?.normalized() ?: Vec3.UNIT_Y
        return MeasuredFeature.Face(meshId, faceIdx, centroid, nVec, verts)
    }

    private fun readVertexPos(rv: ZeroCopyRenderView, index: Int): Vec3? {
        if (index !in 0 until rv.vertexCount) return null
        val off = index.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES
        return Vec3(
            rv.moonshineVertices.get(ValueLayout.JAVA_FLOAT, off),
            rv.moonshineVertices.get(ValueLayout.JAVA_FLOAT, off + FLOAT_STRIDE),
            rv.moonshineVertices.get(ValueLayout.JAVA_FLOAT, off + FLOAT_STRIDE * 2L),
        )
    }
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
        session.featureA != null -> "${session.featureA.label} selected — click second feature"
        else -> "Measure: Click first feature (Vertex, Edge, or Face)"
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
                tooltip = "Clear Measurement",
                size = 20.dp,
                iconSize = 12.dp,
                onClick = { Ditto3dMeasureTool.clear(doc) },
            )
        }
        IconButton(
            icon = Icons.Close,
            tooltip = "Exit Measure Tool (Esc)",
            size = 20.dp,
            iconSize = 12.dp,
            onClick = { Ditto3dMeasureTool.close(doc) },
        )
    }
}
