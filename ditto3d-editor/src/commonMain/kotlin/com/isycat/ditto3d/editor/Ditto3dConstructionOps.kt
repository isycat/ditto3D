package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.ConstructionMath
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.viewport.ConstructionOverlayItem
import kotlinx.coroutines.launch
import toolkit.ui.Icons
import toolkit.ui.MenuItem

private const val POINT_BOUNDS_PAD = 0.25f

/**
 * Construction geometry creation (Plane, Line/Ray, Point) both from standard axes and directly
 * from selected mesh features (vertices, edges, faces) or intersections of other construction elements.
 */
internal object Ditto3dConstructionOps {
    fun constructionAddSubmenu(doc: SceneEditorDocument): MenuItem = MenuItem(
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

    fun addConstruction(doc: SceneEditorDocument, kind: SceneObjectKind, data: ConstructionData, baseName: String) {
        val prev = doc.state
        val id = Ditto3dHierarchyOps.nextVirtualObjectId(prev)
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
        Ditto3dHierarchyOps.commitVirtualState(doc, "Add $name", prev, next)
    }

    fun createPlaneFromSelection(doc: SceneEditorDocument) {
        val meshId = doc.state.selectedIds.firstOrNull { doc.state.objectById(it)?.isMesh == true }
            ?: doc.state.activeObjectId?.takeIf { doc.state.objectById(it)?.isMesh == true }
            ?: return doc.announce("Select a mesh face or 3+ vertices first")
        val ctx = doc.state.editContext
        doc.context.scope.launch {
            val plane = doc.primitives.meshTools.fitConstruction(meshId, ctx, SceneObjectKind.ConstructionPlane)
            if (plane == null) {
                doc.announce("Select a face, 2 edges, or 3+ vertices to fit a Plane")
            } else {
                addConstruction(doc, SceneObjectKind.ConstructionPlane, plane, "Plane")
            }
        }
    }

    fun createLineFromSelection(doc: SceneEditorDocument) {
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
            val line = doc.primitives.meshTools.fitConstruction(meshId, ctx, SceneObjectKind.ConstructionLine)
            if (line == null) {
                doc.announce("Select an edge or 2+ vertices to fit a Line")
            } else {
                addConstruction(doc, SceneObjectKind.ConstructionLine, line, "Line")
            }
        }
    }

    fun createPointFromSelection(doc: SceneEditorDocument) {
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
            val point = doc.primitives.meshTools.fitConstruction(meshId, ctx, SceneObjectKind.ConstructionPoint)
                ?: ConstructionData.Point(doc.state.objectById(meshId)?.bounds?.center ?: Vec3.ZERO)
            addConstruction(doc, SceneObjectKind.ConstructionPoint, point, "Point")
        }
    }

    fun collectOverlays(state: SceneDocumentState): List<ConstructionOverlayItem> = state.order.mapNotNull { id ->
        val obj = state.objectById(id) ?: return@mapNotNull null
        val data = obj.construction ?: return@mapNotNull null
        if (!state.isEffectivelyVisible(id)) return@mapNotNull null
        ConstructionOverlayItem(data = data, selected = id in state.selectedIds)
    }
}
