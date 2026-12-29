package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.kernel.LineDrillSpec
import com.isycat.ditto3d.kernel.PlaneSpec
import kotlinx.coroutines.launch
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private const val DEFAULT_DRILL_RADIUS_RATIO = 0.18f
private const val MIN_DRILL_RADIUS = 0.08f
private const val BOOL_OP_UNION = 0
private const val BOOL_OP_DIFF = 1
private const val BOOL_OP_INTERSECT = 2

/**
 * Top-bar `Boolean` menu and construction-driven CSG / planar split / planar cut / line drill actions.
 */
internal object Ditto3dBooleanMenuOps {
    fun booleanMenu(doc: Ditto3dDocument): MenuItem {
        val targetMesh = resolveTargetMesh(doc)
        val hasMesh = targetMesh != null && !targetMesh.locked
        val hasTwoMeshes = hasMesh && doc.state.order.count {
            val o = doc.state.objectById(it)
            o != null && o.isMesh && o.visible
        } >= 2
        val hasPlane = hasMesh && resolvePlane(doc) != null
        val hasLine = hasMesh && resolveLine(doc) != null
        return MenuItem(
            label = Labels.meshBoolean(),
            icon = Ditto3dActionIcons.booleanVenn,
            children = listOf(
                MenuItem(Labels.meshJoin(), enabled = hasTwoMeshes) { Ditto3dRound3Actions.booleanWithOther(doc, op = BOOL_OP_UNION) },
                MenuItem(Labels.meshCut(), enabled = hasTwoMeshes) { Ditto3dRound3Actions.booleanWithOther(doc, op = BOOL_OP_DIFF) },
                MenuItem(Labels.meshIntersection(), enabled = hasTwoMeshes) {
                    Ditto3dRound3Actions.booleanWithOther(doc, op = BOOL_OP_INTERSECT)
                },
                MenuItem(Labels.meshBooleanSplitBothHalves(), enabled = hasTwoMeshes) { runBooleanSplit(doc) },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshPlaneSplitBothHalves(), enabled = hasPlane) { runPlaneSplit(doc) },
                MenuItem(Labels.meshKeepPositive(), enabled = hasPlane) { runPlaneCut(doc, keepPositive = true) },
                MenuItem(Labels.meshKeepNegative(), enabled = hasPlane) { runPlaneCut(doc, keepPositive = false) },
                MenuItem(Labels.meshDrillHoleAlongLine(), enabled = hasLine) { runLineDrill(doc) },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshHollowShellSolidify(), enabled = hasMesh) { doc.actions.applyModifier("solidify") },
            ),
        )
    }

    fun runBooleanSplit(doc: Ditto3dDocument) {
        val meshes = resolveTwoMeshes(doc) ?: return doc.notice(Labels.meshSelectTwoMeshes())
        val (meshA, meshB) = meshes
        doc.history.edit(Labels.meshBooleanSplit(), EditScope(listOf(meshA.id, meshB.id))) {
            val pair = doc.booleanSplit(meshA.id, meshB.id)
            if (pair == null) {
                doc.notice(Labels.meshBooleanSplitProducedNoSplit())
                return@edit
            }
            addSplitPair(doc, meshA, pair, Labels.meshBooleanSplit())
        }
    }

    fun runPlaneSplit(doc: Ditto3dDocument) {
        val mesh = resolveTargetMesh(doc) ?: return doc.notice(Labels.meshSelectAMeshAndAConstructionPlane())
        val plane = resolvePlane(doc) ?: return doc.notice(Labels.meshAddOrSelectAConstructionPlaneFirst())
        val spec = plane.toPlaneSpec()
        doc.history.edit(Labels.meshPlaneSplit(), EditScope.mesh(mesh.id)) {
            val pair = doc.planarSplit(mesh.id, spec, capHoles = true)
            if (pair == null) {
                doc.notice(Labels.meshPlaneDoesNotIntersectMesh())
                return@edit
            }
            addSplitPair(doc, mesh, pair, Labels.meshPlaneSplit())
        }
    }

    fun runPlaneCut(doc: Ditto3dDocument, keepPositive: Boolean) {
        val mesh = resolveTargetMesh(doc) ?: return doc.notice(Labels.meshSelectAMeshAndAConstructionPlane())
        val plane = resolvePlane(doc) ?: return doc.notice(Labels.meshAddOrSelectAConstructionPlaneFirst())
        val spec = plane.toPlaneSpec()
        val label = if (keepPositive) Labels.meshCutPositive() else Labels.meshCutNegative()
        doc.history.edit(label, EditScope.mesh(mesh.id)) {
            if (doc.planarCut(mesh.id, spec, keepPositive = keepPositive, capHoles = true) <= 0) {
                doc.notice(Labels.meshEmptyMesh(label))
                return@edit
            }
            doc.refreshGeometryAfterEdit(mesh.id, label)
        }
    }

    fun runLineDrill(doc: Ditto3dDocument) {
        val mesh = resolveTargetMesh(doc) ?: return doc.notice(Labels.meshSelectAMeshAndAConstructionLine())
        val line = resolveLine(doc) ?: return doc.notice(Labels.meshAddOrSelectAConstructionLineFirst())
        val radius = (mesh.bounds.radius * DEFAULT_DRILL_RADIUS_RATIO).coerceAtLeast(MIN_DRILL_RADIUS)
        val spec = LineDrillSpec(
            ox = line.origin.x,
            oy = line.origin.y,
            oz = line.origin.z,
            dx = line.direction.x,
            dy = line.direction.y,
            dz = line.direction.z,
            radius = radius,
        )
        doc.history.edit(Labels.meshDrillHole(), EditScope.mesh(mesh.id)) {
            if (doc.lineDrillHole(mesh.id, spec) <= 0) {
                doc.notice(Labels.meshDrillHoleFailed())
                return@edit
            }
            doc.refreshGeometryAfterEdit(mesh.id, Labels.meshDrillHole())
        }
    }

    private suspend fun addSplitPair(doc: Ditto3dDocument, source: SceneObjectInfo, ids: Pair<Long, Long>, label: String) {
        val objA = doc.primitives.objectInfo(ids.first, Labels.meshFirstHalf(source.name)).copy(parentId = source.parentId)
        val objB = doc.primitives.objectInfo(ids.second, Labels.meshSecondHalf(source.name)).copy(parentId = source.parentId)
        doc.state = doc.state
            .withUpdatedObject(source.id) { it.copy(visible = false) }
            .withAddedObject(objA)
            .withAddedObject(objB)
            .withSelection(setOf(ids.first, ids.second), activeId = ids.first)
        if (source.visible) doc.primitives.setVisible(source.id, false)
        doc.announce(label)
        doc.requestRender()
    }

    private fun resolveTargetMesh(doc: Ditto3dDocument): SceneObjectInfo? =
        doc.state.selectedIds.mapNotNull { doc.state.objectById(it) }.firstOrNull { it.isMesh }
            ?: doc.state.activeObject()?.takeIf { it.isMesh }
            ?: doc.state.order.mapNotNull { doc.state.objectById(it) }.firstOrNull { it.isMesh && it.visible }

    private fun resolveTwoMeshes(doc: Ditto3dDocument): Pair<SceneObjectInfo, SceneObjectInfo>? {
        val selected = doc.state.selectedIds.mapNotNull { doc.state.objectById(it) }.filter { it.isMesh }
        if (selected.size >= 2) return selected[0] to selected[1]
        val first = resolveTargetMesh(doc)
        val second = first?.let { f ->
            doc.state.order.mapNotNull { doc.state.objectById(it) }
                .firstOrNull { it.isMesh && it.visible && it.id != f.id }
        }
        return if (first != null && second != null) first to second else null
    }

    private fun resolvePlane(doc: Ditto3dDocument): ConstructionData.Plane? =
        doc.state.selectedIds.mapNotNull { doc.state.objectById(it)?.construction as? ConstructionData.Plane }.firstOrNull()
            ?: doc.state.order.mapNotNull { doc.state.objectById(it) }
                .firstOrNull { it.visible && it.construction is ConstructionData.Plane }?.construction as? ConstructionData.Plane

    private fun resolveLine(doc: Ditto3dDocument): ConstructionData.Line? =
        doc.state.selectedIds.mapNotNull { doc.state.objectById(it)?.construction as? ConstructionData.Line }.firstOrNull()
            ?: doc.state.order.mapNotNull { doc.state.objectById(it) }
                .firstOrNull { it.visible && it.construction is ConstructionData.Line }?.construction as? ConstructionData.Line

    private fun ConstructionData.Plane.toPlaneSpec(): PlaneSpec = PlaneSpec(origin.x, origin.y, origin.z, normal.x, normal.y, normal.z)
}
