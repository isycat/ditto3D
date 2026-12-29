package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.kernel.MeshMode
import kotlinx.coroutines.launch
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/** Shape-preserving linear midpoint subdivision (`dm_edit_subdivide_simple`). */
fun Ditto3dDocumentActions.subdivideActive() {
    runMeshModifier(Labels.meshSubdivide()) { scene, id -> scene.subdivideSimple(id, 1) }
}

/** Smoothing Catmull-Clark subdivision (`dm_edit_subdivide_catmull_clark`). */
fun Ditto3dDocumentActions.smoothSubdivideActive() {
    runMeshModifier(Labels.actionSmoothSubdivide()) { scene, id -> scene.primitives.subdivide(id, 1) }
}

internal fun Ditto3dDocumentActions.runMeshModifier(label: String, op: suspend (Ditto3dDocument, Long) -> Unit) {
    val id = doc.state.activeObjectId ?: return
    doc.editGeometry(id, label) { op(doc, id) }
}

private fun Ditto3dDocumentActions.runTopologyOp(label: String, emptyHint: String, op: suspend (Ditto3dDocument, Long) -> Unit) {
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        val changed = doc.history.run(label, EditScope.mesh(id)) {
            op(doc, id)
            doc.refreshGeometryAfterEdit(id)
        }
        if (changed) doc.announce(label) else doc.notice(emptyHint)
    }
}

fun Ditto3dDocumentActions.extrudeActive(distance: Float = 0.25f) {
    if (doc.state.editContext !in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) {
        doc.view.setEditContext(EditContext.Face)
        doc.notice(Labels.actionSelectFacesFirst())
        return
    }
    runTopologyOp(Labels.actionExtrude(), Labels.actionSelectFacesFirst()) { scene, id ->
        scene.withTemporaryMeshMode(id, MeshMode.Edit) { scene.extrudeSelectedFaces(id, 0f, 0f, 0f, distance) }
    }
}

fun Ditto3dDocumentActions.insetActive(thickness: Float = 0.12f) {
    runTopologyOp(Labels.actionInset(), Labels.actionSelectFacesFirst()) { scene, id ->
        scene.withTemporaryMeshMode(id, MeshMode.Edit) { scene.insetSelectedFaces(id, thickness, 0f) }
    }
}

fun Ditto3dDocumentActions.bevelActive(width: Float = 0.08f) {
    runTopologyOp(Labels.actionBevel(), Labels.actionSelectEdgesFirst()) { scene, id ->
        scene.withTemporaryMeshMode(id, MeshMode.Edit) { scene.bevelSelectedEdges(id, width) }
    }
}

fun Ditto3dDocumentActions.dyntopoFloodFill() {
    // What suits a tiny brush would cut the whole mesh into far too many triangles.
    val detail = doc.state.brushPrefs.detailEdge.coerceAtLeast(LEAST_FLOOD_FILL_EDGE_M)
    runMeshModifier(Labels.brushFloodFill()) { scene, id ->
        scene.withTemporaryMeshMode(id, MeshMode.Sculpt) { scene.dyntopoFloodFill(id, detail) }
    }
}

fun Ditto3dDocumentActions.sculptFairSurface() {
    runMeshModifier(Labels.brushFairSurface()) { scene, id ->
        scene.withTemporaryMeshMode(id, MeshMode.Sculpt) { scene.meshFairing(id) }
    }
}

fun Ditto3dDocumentActions.sculptMaskOp(kind: String) {
    val label = when (kind) {
        "clear" -> Labels.brushMaskClear()
        "invert" -> Labels.brushMaskInvert()
        "smooth" -> Labels.brushMaskSmooth()
        "grow" -> Labels.sculptMaskGrow()
        "shrink" -> Labels.sculptMaskShrink()
        else -> Labels.brushMaskCavity()
    }
    if (kind != "clear" && !doc.state.brushPrefs.maskEnabled) {
        doc.updateBrushPrefs { it.copy(maskEnabled = true) }
    }
    runMeshModifier(label) { scene, id ->
        scene.withTemporaryMeshMode(id, MeshMode.Sculpt) {
            when (kind) {
                "clear" -> scene.maskClear(id)
                "invert" -> scene.maskInvert(id)
                "smooth" -> scene.maskSmooth(id)
                "grow" -> scene.maskGrowShrink(id, grow = true)
                "shrink" -> scene.maskGrowShrink(id, grow = false)
                else -> scene.maskByCavity(id)
            }
        }
    }
}

fun Ditto3dDocumentActions.applyModifier(kind: String) {
    if (kind == "voxel") {
        doc.state.activeObjectId?.let { id ->
            val size = doc.state.brushPrefs.voxelRemeshSize ?: doc.voxelSizeFor(id)
            doc.voxelRemesh(id, Labels.modVoxelRemesh(), size, 2)
        }
        return
    }
    val label = when (kind) {
        "decimate" -> Labels.modDecimate()
        "solidify" -> Labels.modSolidify()
        "mirror" -> Labels.modMirror()
        "smooth" -> Labels.modSmooth()
        else -> Labels.meshSubdivide()
    }
    runMeshModifier(label) { scene, id ->
        when (kind) {
            "decimate" -> scene.primitives.decimate(id, ratio = 0.5f)
            "solidify" -> scene.primitives.solidify(id, thickness = 0.08f, offset = 0f)
            "mirror" -> scene.primitives.mirror(id, axis = 0, bisect = true, weld = 0.001f)
            "smooth" -> scene.primitives.smooth(id, factor = 0.5f, iterations = 2)
            else -> scene.subdivideSimple(id, 1)
        }
    }
}
