package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Axis
import com.isycat.compose.ditto.AxisChoice
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Reference
import com.isycat.compose.ditto.ReferenceField
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.keepsPointer
import kotlinx.coroutines.launch
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/** What the panel of a plane, line or point is set to: one through the origin along [axis], or one made of what is picked. */
internal data class ConstructionToolState(val kind: ConstructionKind, val axis: Axis = Axis.X, val fromSelection: Boolean = false) {
    fun fixed(): ConstructionData {
        val direction = when (axis) {
            Axis.X -> Vec3.UNIT_X
            Axis.Y -> Vec3.UNIT_Y
            Axis.Z -> Vec3.UNIT_Z
        }
        return when (kind) {
            ConstructionKind.Plane -> ConstructionData.Plane(Vec3.ZERO, direction)
            ConstructionKind.Line -> ConstructionData.Line(Vec3.ZERO, direction)
            ConstructionKind.Point -> ConstructionData.Point(Vec3.ZERO)
        }
    }
}

/**
 * The Plane, Line / ray and Point tools. One started with a fitting pick makes its thing at once. Any other opens its
 * panel, and waits there: a click on a mesh picks from it, one beside it does nothing, Enter says what is missing.
 */
internal object ConstructionTool {
    fun start(doc: Ditto3dDocument, kind: ConstructionKind) {
        val waiting = doc.constructionTool?.kind == kind
        doc.context.scope.launch {
            val made = if (Ditto3dConstructionOps.asksNothing(doc, kind)) Ditto3dConstructionOps.fit(doc, kind) else null
            when {
                made != null -> finish(doc, kind, made)
                waiting -> cancel(doc)
                else -> {
                    doc.closeOpenTools()
                    doc.weightTransfer = null
                    doc.measureSession = MeasureSessionState()
                    doc.constructionTool = ConstructionToolState(kind)
                }
            }
        }
    }

    fun cancel(doc: SceneEditorDocument) {
        doc.constructionTool = null
    }

    fun apply(doc: SceneEditorDocument) {
        val tool = doc.constructionTool ?: return
        if (!tool.fromSelection) return finish(doc, tool.kind, tool.fixed())
        doc.context.scope.launch {
            val made = Ditto3dConstructionOps.fit(doc, tool.kind)
            if (made == null) doc.notice(Ditto3dConstructionOps.misfit(doc, tool.kind)) else finish(doc, tool.kind, made)
        }
    }

    private fun finish(doc: SceneEditorDocument, kind: ConstructionKind, data: ConstructionData) {
        doc.constructionTool = null
        Ditto3dConstructionOps.add(doc, kind, data)
    }

    /** Picks what is under the pointer for the tool that waits, or takes it back where it was picked. */
    fun pickAt(doc: Ditto3dDocument, normX: Float, normY: Float) {
        val tool = doc.constructionTool ?: return
        val aspect = doc.viewportAspect()
        val viewProjection = doc.camera.viewProjectionMatrix(aspect)
        val ray = doc.camera.screenRay(normX, normY, aspect)
        val near = { edge: Boolean -> ElementPick(viewProjection, normX * 2f - 1f, 1f - normY * 2f, PICK_NDC_DIST, edge) }
        doc.context.scope.launch {
            val hit = doc.raycaster.raycastScene(ray.query())
            val meshId = targetMesh(doc, tool, hit?.meshId) ?: return@launch
            val domain = doc.state.activeFeatureDomain ?: return@launch
            doc.primitives.setMode(meshId, MeshMode.Edit)
            val index = if (domain == SelectionDomain.Face) {
                hit?.hit?.faceIndex ?: -1
            } else {
                doc.input.pickElementNdc(meshId, near(domain == SelectionDomain.Edge))
            }
            if (index < 0) return@launch
            doc.input.setSelected(meshId, domain, index, !doc.input.isSelected(meshId, domain, index))
            doc.enforceKernelSelectionInvariant()
            if (doc.constructionTool == tool) doc.constructionTool = tool.copy(fromSelection = true)
            doc.requestRender()
        }
    }

    /** The mesh a click picks from: the one [under] the pointer, whose features then can be picked, or the selected one. */
    private fun targetMesh(doc: Ditto3dDocument, tool: ConstructionToolState, under: Long?): Long? {
        if (under == null) return doc.state.selectedMeshIds.firstOrNull()
        if (under !in doc.state.selectedIds) doc.selectObject(under)
        if (doc.state.activeFeatureDomain == null) doc.view.setEditContext(tool.kind.picks)
        return under
    }
}

@Composable
internal fun ConstructionToolPanel(doc: Ditto3dDocument, tool: ConstructionToolState) {
    OneOffPanel(
        title = tool.kind.label,
        onMain = { ConstructionTool.apply(doc) },
        onCancel = { ConstructionTool.cancel(doc) },
        modifier = Modifier.keepsPointer(),
    ) {
        PropertyRow(Labels.constructionFrom()) {
            val fixed = if (tool.kind == ConstructionKind.Point) Labels.constructionOrigin() else Labels.constructionFixed()
            SegmentedChoice(
                listOf(Choice(false, fixed), Choice(true, Labels.constructionSelection())),
                tool.fromSelection,
                { doc.constructionTool = tool.copy(fromSelection = it) },
                Modifier.weight(1f),
                fill = true,
            )
        }
        when {
            tool.fromSelection -> PickedRow(doc, tool)
            tool.kind == ConstructionKind.Point -> Unit
            else -> AxisRow(doc, tool)
        }
    }
}

@Composable
private fun AxisRow(doc: Ditto3dDocument, tool: ConstructionToolState) {
    val planes = tool.kind == ConstructionKind.Plane
    PropertyRow(if (planes) Labels.constructionPlane() else Labels.constructionAxis()) {
        AxisChoice(tool.axis, { doc.constructionTool = tool.copy(axis = it) }, Modifier.weight(1f), planes = planes, fill = true)
    }
}

@Composable
private fun PickedRow(doc: Ditto3dDocument, tool: ConstructionToolState) {
    PropertyRow(Labels.constructionPicked()) {
        val features = pickedFeatures(doc.subSelectionCounts).takeIf { doc.state.activeFeatureDomain != null }
        val objects = if (doc.state.activeFeatureDomain == null) pickedFor(doc, tool.kind) else emptyList()
        ReferenceField(
            things = features?.let { listOf(Reference(it)) } ?: objects.map { Reference(it.second) },
            picking = true,
            onPicking = { if (!it) doc.constructionTool = tool.copy(fromSelection = false) },
            onRemove = { at ->
                if (features != null) {
                    unpickFeatures(doc)
                } else {
                    doc.selectObjectWithModifiers(objects[at].first, shift = false, ctrl = true)
                }
            },
            name = Labels.constructionPicked(),
            prompt = tool.kind.wants,
            modifier = Modifier.weight(1f),
            counted = { objects.joinToString { it.second } },
        )
    }
}

private fun pickedFeatures(counts: SubSelectionCounts): String? = when {
    counts.faces == 1 -> Labels.constructionOneFace()
    counts.faces > 1 -> Labels.constructionFaces(counts.faces)
    counts.edges == 1 -> Labels.constructionOneEdge()
    counts.edges > 1 -> Labels.constructionEdges(counts.edges)
    counts.vertices == 1 -> Labels.constructionOneVertex()
    counts.vertices > 1 -> Labels.constructionVertices(counts.vertices)
    else -> null
}

/** The picked objects, by id and name, that [kind] can be made of. */
private fun pickedFor(doc: Ditto3dDocument, kind: ConstructionKind): List<Pair<Long, String>> = doc.pickedObjects().filter {
    when (kind) {
        ConstructionKind.Plane -> false
        ConstructionKind.Line -> it.construction is ConstructionData.Plane
        ConstructionKind.Point -> true
    }
}.map { it.id to it.name }

private fun unpickFeatures(doc: Ditto3dDocument) {
    doc.context.scope.launch {
        for (id in doc.state.selectedMeshIds) SelectionDomain.entries.forEach { doc.primitives.clearSelection(id, it) }
        doc.enforceKernelSelectionInvariant()
        doc.requestRender()
    }
}
