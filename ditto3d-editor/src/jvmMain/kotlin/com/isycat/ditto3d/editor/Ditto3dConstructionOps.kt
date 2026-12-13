package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.ConstructionMath
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import com.isycat.ditto3d.kernel.getSelectedIndices
import com.isycat.ditto3d.viewport.ConstructionOverlayItem
import kotlinx.coroutines.launch
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import toolkit.ui.model.Edit
import java.lang.foreign.ValueLayout

private const val VIRTUAL_ID_BASE = 1_000_000L
private const val FLOAT_BYTES = 4L
private const val EDGE_PAIR_STRIDE = 8L
private const val TRI_STRIDE_BYTES = 12L
private const val NORMAL_EPS = 1e-6f
private const val POINT_BOUNDS_PAD = 0.25f

/**
 * Construction geometry creation (Plane, Line/Ray, Point) both from standard axes and directly
 * from selected mesh features (vertices, edges, faces) or intersections of other construction elements.
 */
internal object Ditto3dConstructionOps {
    fun nextVirtualObjectId(state: SceneDocumentState): Long =
        (state.objectsById.keys.maxOrNull() ?: 0L).coerceAtLeast(VIRTUAL_ID_BASE) + 1L

    fun constructionAddSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "Construction",
        icon = Icons.Grid,
        children = listOf(
            MenuItem("Plane (XY)") {
                addConstruction(doc, SceneObjectKind.ConstructionPlane, ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Z), "Plane XY")
            },
            MenuItem("Plane (XZ)") {
                addConstruction(doc, SceneObjectKind.ConstructionPlane, ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Y), "Plane XZ")
            },
            MenuItem("Plane (YZ)") {
                addConstruction(doc, SceneObjectKind.ConstructionPlane, ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_X), "Plane YZ")
            },
            MenuItem.SEPARATOR,
            MenuItem("Line / Ray (X)") {
                addConstruction(doc, SceneObjectKind.ConstructionLine, ConstructionData.Line(Vec3.ZERO, Vec3.UNIT_X), "Line X")
            },
            MenuItem("Line / Ray (Y)") {
                addConstruction(doc, SceneObjectKind.ConstructionLine, ConstructionData.Line(Vec3.ZERO, Vec3.UNIT_Y), "Line Y")
            },
            MenuItem("Line / Ray (Z)") {
                addConstruction(doc, SceneObjectKind.ConstructionLine, ConstructionData.Line(Vec3.ZERO, Vec3.UNIT_Z), "Line Z")
            },
            MenuItem("Point (Origin)") {
                addConstruction(doc, SceneObjectKind.ConstructionPoint, ConstructionData.Point(Vec3.ZERO), "Point")
            },
            MenuItem.SEPARATOR,
            MenuItem("Plane from Selection") { createPlaneFromSelection(doc) },
            MenuItem("Line from Selection") { createLineFromSelection(doc) },
            MenuItem("Point from Selection") { createPointFromSelection(doc) },
        ),
    )

    fun addConstruction(doc: Ditto3dDocument, kind: SceneObjectKind, data: ConstructionData, baseName: String) {
        val prev = doc.state
        val id = nextVirtualObjectId(prev)
        val count = prev.objectsById.values.count { it.kind == kind } + 1
        val name = "$baseName $count"
        val center = when (data) {
            is ConstructionData.Plane -> data.origin
            is ConstructionData.Line -> data.origin
            is ConstructionData.Point -> data.position
        }
        val pad = Vec3(POINT_BOUNDS_PAD, POINT_BOUNDS_PAD, POINT_BOUNDS_PAD)
        val info = SceneObjectInfo(
            id = id,
            name = name,
            kind = kind,
            location = center,
            bounds = BoundingBox(center - pad, center + pad),
            construction = data,
        )
        val next = prev.withAddedObject(info)
        commitVirtualState(doc, "Add $name", prev, next)
    }

    fun createPlaneFromSelection(doc: Ditto3dDocument) {
        val meshId = doc.state.selectedIds.firstOrNull { doc.state.objectById(it)?.isMesh == true }
            ?: doc.state.activeObjectId?.takeIf { doc.state.objectById(it)?.isMesh == true }
            ?: return doc.announce("Select a mesh face or 3+ vertices first")
        val ctx = doc.state.editContext
        doc.context.scope.launch {
            val plane = doc.actor.runOnKernel { scene ->
                val pts = sampleSelectedMeshPoints(scene, meshId, ctx)
                val fallbackN = estimateFaceNormal(scene, meshId)
                ConstructionMath.fitPlaneFromPoints(pts, fallbackN)
            }
            if (plane == null) {
                doc.announce("Select a face, 2 edges, or 3+ vertices to fit a Plane")
            } else {
                addConstruction(doc, SceneObjectKind.ConstructionPlane, plane, "Plane")
            }
        }
    }

    fun createLineFromSelection(doc: Ditto3dDocument) {
        val planes = doc.state.selectedIds.mapNotNull { doc.state.objectById(it)?.construction as? ConstructionData.Plane }
        if (planes.size >= 2) {
            val line = ConstructionMath.intersectPlanes(planes[0], planes[1])
            if (line != null) {
                addConstruction(doc, SceneObjectKind.ConstructionLine, line, "Intersect Line")
            } else {
                doc.announce("Selected planes are parallel")
            }
            return
        }
        val meshId = doc.state.selectedIds.firstOrNull { doc.state.objectById(it)?.isMesh == true }
            ?: doc.state.activeObjectId?.takeIf { doc.state.objectById(it)?.isMesh == true }
            ?: return doc.announce("Select an edge, 2+ vertices, or 2 planes")
        val ctx = doc.state.editContext
        doc.context.scope.launch {
            val line = doc.actor.runOnKernel { scene ->
                ConstructionMath.fitLineFromPoints(sampleSelectedMeshPoints(scene, meshId, ctx))
            }
            if (line == null) {
                doc.announce("Select an edge or 2+ vertices to fit a Line")
            } else {
                addConstruction(doc, SceneObjectKind.ConstructionLine, line, "Line")
            }
        }
    }

    fun createPointFromSelection(doc: Ditto3dDocument) {
        val lines = doc.state.selectedIds.mapNotNull { doc.state.objectById(it)?.construction as? ConstructionData.Line }
        val planes = doc.state.selectedIds.mapNotNull { doc.state.objectById(it)?.construction as? ConstructionData.Plane }
        if (lines.isNotEmpty() && planes.isNotEmpty()) {
            val pt = ConstructionMath.intersectLinePlane(lines[0], planes[0])
            if (pt != null) {
                addConstruction(doc, SceneObjectKind.ConstructionPoint, pt, "Intersect Point")
            } else {
                doc.announce("Selected line is parallel to plane")
            }
            return
        }
        val meshId = doc.state.selectedIds.firstOrNull { doc.state.objectById(it)?.isMesh == true }
            ?: doc.state.activeObjectId?.takeIf { doc.state.objectById(it)?.isMesh == true }
        if (meshId == null) {
            val selOrigins = doc.state.selectedIds.mapNotNull { doc.state.objectById(it)?.location }
            if (selOrigins.isEmpty()) return doc.announce("Select geometry or Line + Plane first")
            addConstruction(
                doc,
                SceneObjectKind.ConstructionPoint,
                ConstructionData.Point(ConstructionMath.averagePoints(selOrigins)),
                "Point",
            )
            return
        }
        val ctx = doc.state.editContext
        doc.context.scope.launch {
            val pts = doc.actor.runOnKernel { scene -> sampleSelectedMeshPoints(scene, meshId, ctx) }
            val center = if (pts.isNotEmpty()) {
                ConstructionMath.averagePoints(pts)
            } else {
                doc.state.objectById(meshId)?.bounds?.center ?: Vec3.ZERO
            }
            addConstruction(doc, SceneObjectKind.ConstructionPoint, ConstructionData.Point(center), "Point")
        }
    }

    fun collectOverlays(state: SceneDocumentState): List<ConstructionOverlayItem> = state.order.mapNotNull { id ->
        val obj = state.objectById(id) ?: return@mapNotNull null
        val data = obj.construction ?: return@mapNotNull null
        if (!state.isEffectivelyVisible(id)) return@mapNotNull null
        ConstructionOverlayItem(data = data, selected = id in state.selectedIds)
    }

    internal fun commitVirtualState(doc: Ditto3dDocument, label: String, prev: SceneDocumentState, next: SceneDocumentState) {
        doc.state = next
        doc.undo.record(
            object : Edit {
                override val name: String = label
                override fun apply() {
                    doc.state = next
                    doc.requestRender()
                }

                override fun revert() {
                    doc.state = prev
                    doc.requestRender()
                }
            },
        )
        doc.announce(label)
        doc.requestRender()
    }

    private fun sampleSelectedMeshPoints(scene: DittoScene, meshId: Long, ctx: EditContext): List<Vec3> {
        val rv = scene.views.syncRenderView(meshId)
        val vertIndices = when (ctx) {
            EditContext.Vertex -> scene.edit.getSelectedIndices(meshId, SelectionDomain.Vertex)
            EditContext.Edge -> collectEdgeVertexIndices(scene, meshId)
            EditContext.Face -> collectFaceVertexIndices(scene, meshId)
            else -> IntArray(0)
        }
        return vertIndices.distinct().mapNotNull { v -> readVertexPos(rv, v) }
    }

    private fun collectEdgeVertexIndices(scene: DittoScene, meshId: Long): IntArray {
        val ov = scene.views.syncEditOverlay(meshId)
        val out = ArrayList<Int>()
        for (e in 0 until ov.edges.edgeCount) {
            val flag = ov.edges.edgeFlags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt()
            if ((flag and com.isycat.ditto3d.kernel.EditOverlayView.EDGE_SELECTED_BIT) == 0) continue
            out.add(ov.edges.edgePairs.get(ValueLayout.JAVA_INT, e.toLong() * EDGE_PAIR_STRIDE))
            out.add(ov.edges.edgePairs.get(ValueLayout.JAVA_INT, e.toLong() * EDGE_PAIR_STRIDE + FLOAT_BYTES))
        }
        return out.toIntArray()
    }

    private fun collectFaceVertexIndices(scene: DittoScene, meshId: Long): IntArray {
        val selectedFaces = scene.edit.getSelectedIndices(meshId, SelectionDomain.Face).toHashSet()
        if (selectedFaces.isEmpty()) return IntArray(0)
        val t2f = scene.surface.triToFace(meshId)
        val rv = scene.views.syncRenderView(meshId)
        val out = ArrayList<Int>()
        val triCount = minOf(rv.triCount, t2f.count)
        for (t in 0 until triCount) {
            val f = t2f.triToFace.get(ValueLayout.JAVA_INT, t.toLong() * FLOAT_BYTES)
            if (f !in selectedFaces) continue
            val base = t.toLong() * TRI_STRIDE_BYTES
            out.add(rv.triIndices.get(ValueLayout.JAVA_INT, base))
            out.add(rv.triIndices.get(ValueLayout.JAVA_INT, base + FLOAT_BYTES))
            out.add(rv.triIndices.get(ValueLayout.JAVA_INT, base + FLOAT_BYTES * 2L))
        }
        return out.toIntArray()
    }

    private fun estimateFaceNormal(scene: DittoScene, meshId: Long): Vec3? {
        val selectedFaces = scene.edit.getSelectedIndices(meshId, SelectionDomain.Face).toHashSet()
        if (selectedFaces.isEmpty()) return null
        val t2f = scene.surface.triToFace(meshId)
        val rv = scene.views.syncRenderView(meshId)
        var nx = 0f
        var ny = 0f
        var nz = 0f
        val triCount = minOf(rv.triCount, t2f.count)
        for (t in 0 until triCount) {
            if (t2f.triToFace.get(ValueLayout.JAVA_INT, t.toLong() * FLOAT_BYTES) in selectedFaces) {
                val base = t.toLong() * TRI_STRIDE_BYTES
                val a = readVertexPos(rv, rv.triIndices.get(ValueLayout.JAVA_INT, base))
                val b = readVertexPos(rv, rv.triIndices.get(ValueLayout.JAVA_INT, base + FLOAT_BYTES))
                val c = readVertexPos(rv, rv.triIndices.get(ValueLayout.JAVA_INT, base + FLOAT_BYTES * 2L))
                if (a != null && b != null && c != null) {
                    val cross = (b - a).cross(c - a)
                    nx += cross.x
                    ny += cross.y
                    nz += cross.z
                }
            }
        }
        val sum = Vec3(nx, ny, nz)
        return sum.takeIf { it.length() > NORMAL_EPS }?.normalized()
    }

    private fun readVertexPos(rv: ZeroCopyRenderView, index: Int): Vec3? {
        if (index !in 0 until rv.vertexCount) return null
        val off = index.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES
        return Vec3(
            rv.moonshineVertices.get(ValueLayout.JAVA_FLOAT, off),
            rv.moonshineVertices.get(ValueLayout.JAVA_FLOAT, off + FLOAT_BYTES),
            rv.moonshineVertices.get(ValueLayout.JAVA_FLOAT, off + FLOAT_BYTES * 2L),
        )
    }
}
