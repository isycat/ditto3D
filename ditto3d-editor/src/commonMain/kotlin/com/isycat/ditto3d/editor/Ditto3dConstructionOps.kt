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
import com.isycat.ditto3d.viewport.ConstructionOverlayItem
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private const val POINT_BOUNDS_PAD = 0.25f

/** The three kinds of construction geometry. A click on a mesh picks [picks] of it where nothing else is being picked. */
internal enum class ConstructionKind(val objectKind: SceneObjectKind, val picks: EditContext) {
    Plane(SceneObjectKind.ConstructionPlane, EditContext.Face),
    Line(SceneObjectKind.ConstructionLine, EditContext.Edge),
    Point(SceneObjectKind.ConstructionPoint, EditContext.Vertex),
    ;

    val label: String
        get() = when (this) {
            Plane -> Labels.constructionPlane()
            Line -> Labels.constructionLine()
            Point -> Labels.constructionPoint()
        }

    /** What it can be made from. */
    val wants: String
        get() = when (this) {
            Plane -> Labels.constructionPlaneWants()
            Line -> Labels.constructionLineWants()
            Point -> Labels.constructionPointWants()
        }

    /** The word is translated without its number, as a message with a value in it holds invisible marks. */
    fun objectName(count: Int): String = "${if (this == Line) Labels.constructionLineName() else label} $count"
}

/** Construction geometry (Plane, Line / ray, Point) in the scene: how it is made from what is picked, added and drawn. */
internal object Ditto3dConstructionOps {
    fun constructionAddSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = Labels.constructionMenu(),
        icon = Icons.Grid,
        children = ConstructionKind.entries.map { kind -> menuItem(doc, kind) },
    )

    fun menuItem(doc: Ditto3dDocument, kind: ConstructionKind, enabled: Boolean = true): MenuItem =
        MenuItem(kind.label, enabled = enabled) { ConstructionTool.start(doc, kind) }

    fun add(doc: SceneEditorDocument, kind: ConstructionKind, data: ConstructionData) {
        val prev = doc.state
        val name = kind.objectName(prev.objectsById.values.count { it.kind == kind.objectKind } + 1)
        val center = when (data) {
            is ConstructionData.Plane -> data.origin
            is ConstructionData.Line -> data.origin
            is ConstructionData.Point -> data.position
        }
        val pad = Vec3(POINT_BOUNDS_PAD, POINT_BOUNDS_PAD, POINT_BOUNDS_PAD)
        val info = SceneObjectInfo(
            id = doc.virtualIds.next(prev),
            name = name,
            kind = kind.objectKind,
            location = center,
            bounds = BoundingBox(center - pad, center + pad),
            construction = data,
        )
        Ditto3dHierarchyOps.commitVirtualState(doc, Labels.objectAdd(name), prev, prev.withAddedObject(info))
        doc.announce(Labels.constructionAdded(name))
    }

    /** What [kind] is when it is made of what is picked in the scene, or null where that does not fit. */
    suspend fun fit(doc: SceneEditorDocument, kind: ConstructionKind): ConstructionData? {
        val picked = doc.pickedObjects()
        val planes = picked.mapNotNull { it.construction as? ConstructionData.Plane }
        val line = picked.firstNotNullOfOrNull { it.construction as? ConstructionData.Line }
        val mesh = picked.firstOrNull { it.isMesh } ?: doc.state.activeObject()?.takeIf { it.isMesh }
        return when {
            kind == ConstructionKind.Line && planes.size >= 2 -> ConstructionMath.intersectPlanes(planes[0], planes[1])
            kind == ConstructionKind.Point && line != null && planes.isNotEmpty() -> ConstructionMath.intersectLinePlane(line, planes[0])
            doc.state.activeFeatureDomain != null ->
                mesh?.let { doc.primitives.meshTools.fitConstruction(it.id, doc.state.editContext, kind.objectKind) }
            kind == ConstructionKind.Point -> middleOf(mesh, picked)
            else -> null
        }
    }

    private fun middleOf(mesh: SceneObjectInfo?, picked: List<SceneObjectInfo>): ConstructionData.Point? = when {
        mesh != null -> ConstructionData.Point(mesh.bounds.center)
        picked.isNotEmpty() -> ConstructionData.Point(ConstructionMath.averagePoints(picked.map { it.location }))
        else -> null
    }

    /** Whether what is picked can only be meant for [kind], so that it is made with no question. */
    fun asksNothing(doc: SceneEditorDocument, kind: ConstructionKind): Boolean {
        val shapes = doc.pickedObjects().mapNotNull { it.construction }
        val planes = shapes.count { it is ConstructionData.Plane }
        val picking = doc.state.editContext.takeIf { doc.state.activeFeatureDomain != null }
        return when (kind) {
            ConstructionKind.Plane -> picking != null
            ConstructionKind.Line -> picking == EditContext.Vertex || picking == EditContext.Edge || planes >= 2
            ConstructionKind.Point -> picking == EditContext.Vertex || (planes > 0 && shapes.any { it is ConstructionData.Line })
        }
    }

    /** Why nothing could be made of what is picked. */
    fun misfit(doc: SceneEditorDocument, kind: ConstructionKind): String {
        val shapes = doc.pickedObjects().mapNotNull { it.construction }
        val planes = shapes.count { it is ConstructionData.Plane }
        return when {
            kind == ConstructionKind.Line && planes >= 2 -> Labels.constructionPlanesParallel()
            kind == ConstructionKind.Point && planes > 0 && shapes.any { it is ConstructionData.Line } -> Labels.constructionLineParallel()
            else -> Labels.constructionNeeds(kind.label, kind.wants)
        }
    }

    fun collectOverlays(state: SceneDocumentState): List<ConstructionOverlayItem> = state.order.mapNotNull { id ->
        val obj = state.objectById(id) ?: return@mapNotNull null
        val data = obj.construction ?: return@mapNotNull null
        if (!state.isEffectivelyVisible(id)) return@mapNotNull null
        ConstructionOverlayItem(data = data, selected = id in state.selectedIds)
    }
}

internal fun SceneEditorDocument.pickedObjects(): List<SceneObjectInfo> = state.selectedIds.mapNotNull(state::objectById)
