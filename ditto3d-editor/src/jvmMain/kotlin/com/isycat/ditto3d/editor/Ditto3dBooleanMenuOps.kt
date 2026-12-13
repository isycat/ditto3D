package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.kernel.LineDrillSpec
import com.isycat.ditto3d.kernel.PlaneSpec
import com.isycat.ditto3d.kernel.booleanSplit
import com.isycat.ditto3d.kernel.lineDrillHole
import com.isycat.ditto3d.kernel.planarCut
import com.isycat.ditto3d.kernel.planarSplit
import kotlinx.coroutines.launch
import toolkit.ui.Icons
import toolkit.ui.MenuItem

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
            label = "Boolean",
            icon = Icons.Tools,
            children = listOf(
                MenuItem("Union", enabled = hasTwoMeshes) { Ditto3dRound3Actions.booleanWithOther(doc, op = BOOL_OP_UNION) },
                MenuItem("Difference (Cut)", enabled = hasTwoMeshes) { Ditto3dRound3Actions.booleanWithOther(doc, op = BOOL_OP_DIFF) },
                MenuItem("Intersection", enabled = hasTwoMeshes) { Ditto3dRound3Actions.booleanWithOther(doc, op = BOOL_OP_INTERSECT) },
                MenuItem("Boolean Split (Both Halves)", enabled = hasTwoMeshes) { runBooleanSplit(doc) },
                MenuItem.SEPARATOR,
                MenuItem("Plane Split (Both Halves)", enabled = hasPlane) { runPlaneSplit(doc) },
                MenuItem("Plane Cut (Keep +Side)", enabled = hasPlane) { runPlaneCut(doc, keepPositive = true) },
                MenuItem("Plane Cut (Keep -Side)", enabled = hasPlane) { runPlaneCut(doc, keepPositive = false) },
                MenuItem("Drill Hole Along Line", enabled = hasLine) { runLineDrill(doc) },
                MenuItem.SEPARATOR,
                MenuItem("Hollow / Shell (Solidify)", enabled = hasMesh) { doc.actions.applyModifier("solidify") },
            ),
        )
    }

    fun runBooleanSplit(doc: Ditto3dDocument) {
        val meshes = resolveTwoMeshes(doc) ?: return doc.announce("Select 2 meshes for Boolean Split")
        val (meshA, meshB) = meshes
        doc.context.scope.launch {
            val result = doc.actor.runOnKernel { scene ->
                val pair = scene.edit.booleanSplit(meshA.id, meshB.id) ?: return@runOnKernel null
                val sOuter = doc.actor.summarizeSync(scene, pair.first)
                val sInner = doc.actor.summarizeSync(scene, pair.second)
                Triple(pair, sOuter, sInner)
            }
            if (result == null) {
                doc.announce("Boolean Split produced no split")
                return@launch
            }
            val (pair, sOuter, sInner) = result
            addSplitPair(doc, meshA, SplitHalf(pair.first, sOuter), SplitHalf(pair.second, sInner), "Boolean Split")
        }
    }

    fun runPlaneSplit(doc: Ditto3dDocument) {
        val mesh = resolveTargetMesh(doc) ?: return doc.announce("Select a mesh and a Construction Plane")
        val plane = resolvePlane(doc) ?: return doc.announce("Add or select a Construction Plane first")
        val spec = plane.toPlaneSpec()
        doc.context.scope.launch {
            val result = doc.actor.runOnKernel { scene ->
                val pair = scene.edit.planarSplit(mesh.id, spec, capHoles = true) ?: return@runOnKernel null
                val sPos = doc.actor.summarizeSync(scene, pair.first)
                val sNeg = doc.actor.summarizeSync(scene, pair.second)
                Triple(pair, sPos, sNeg)
            }
            if (result == null) {
                doc.announce("Plane does not intersect mesh")
                return@launch
            }
            val (pair, sPos, sNeg) = result
            addSplitPair(doc, mesh, SplitHalf(pair.first, sPos), SplitHalf(pair.second, sNeg), "Plane Split")
        }
    }

    fun runPlaneCut(doc: Ditto3dDocument, keepPositive: Boolean) {
        val mesh = resolveTargetMesh(doc) ?: return doc.announce("Select a mesh and a Construction Plane")
        val plane = resolvePlane(doc) ?: return doc.announce("Add or select a Construction Plane first")
        val spec = plane.toPlaneSpec()
        val label = if (keepPositive) "Plane Cut (+Side)" else "Plane Cut (-Side)"
        doc.context.scope.launch {
            val (res, summary) = doc.actor.runOnKernel { scene ->
                val r = scene.edit.planarCut(mesh.id, spec, keepPositive = keepPositive, capHoles = true)
                r to doc.actor.summarizeSync(scene, mesh.id)
            }
            if (res.triCount <= 0) {
                doc.announce("$label produced empty mesh")
                return@launch
            }
            doc.actions.recordKernelUndo(label, mesh.id)
            doc.actions.applySummary(mesh.id, label, summary, announceOp = true)
        }
    }

    fun runLineDrill(doc: Ditto3dDocument) {
        val mesh = resolveTargetMesh(doc) ?: return doc.announce("Select a mesh and a Construction Line")
        val line = resolveLine(doc) ?: return doc.announce("Add or select a Construction Line first")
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
        doc.context.scope.launch {
            val (res, summary) = doc.actor.runOnKernel { scene ->
                val r = scene.edit.lineDrillHole(mesh.id, spec)
                r to doc.actor.summarizeSync(scene, mesh.id)
            }
            if (res.triCount <= 0) {
                doc.announce("Drill Hole failed")
                return@launch
            }
            doc.actions.recordKernelUndo("Drill Hole", mesh.id)
            doc.actions.applySummary(mesh.id, "Drill Hole", summary, announceOp = true)
        }
    }

    private data class SplitHalf(val id: Long, val summary: com.isycat.ditto3d.core.MeshSummary)

    private fun addSplitPair(doc: Ditto3dDocument, source: SceneObjectInfo, halfA: SplitHalf, halfB: SplitHalf, label: String) {
        val objA = SceneObjectInfo(
            id = halfA.id,
            name = "${source.name} A",
            kind = SceneObjectKind.Mesh,
            parentId = source.parentId,
            location = halfA.summary.bounds.center,
            vertexCount = halfA.summary.vertexCount,
            triangleCount = halfA.summary.triangleCount,
            edgeCount = halfA.summary.edgeCount,
            bounds = halfA.summary.bounds,
        )
        val objB = SceneObjectInfo(
            id = halfB.id,
            name = "${source.name} B",
            kind = SceneObjectKind.Mesh,
            parentId = source.parentId,
            location = halfB.summary.bounds.center,
            vertexCount = halfB.summary.vertexCount,
            triangleCount = halfB.summary.triangleCount,
            edgeCount = halfB.summary.edgeCount,
            bounds = halfB.summary.bounds,
        )
        doc.state = doc.state
            .withUpdatedObject(source.id) { it.copy(visible = false) }
            .withAddedObject(objA)
            .withAddedObject(objB)
            .copy(selectedIds = setOf(halfA.id, halfB.id), activeObjectId = halfA.id)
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
