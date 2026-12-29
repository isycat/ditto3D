package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind

/** What the foot of a view says: what was just done, what a click does next, or what is chosen, and then how much there is of it. */
internal fun sceneStatus(doc: SceneEditorDocument): String {
    if (doc.state.macroMode == MacroMode.Uv || doc.state.macroMode == MacroMode.Nodes) return ""
    val inRig = doc.state.macroMode == MacroMode.Rig
    val chosen = when {
        doc.measureSession.active -> Ditto3dStrings.inputMeasuring()
        inRig -> chosenBone(doc)
        doc.state.activeObject()?.isMesh != true -> chosenObjects(doc)
        doc.state.toolMode == ModelToolMode.Sculpt -> sculptBrush(doc)
        doc.state.toolMode == ModelToolMode.Paint -> paintBrush(doc)
        else -> chosenElements(doc) ?: chosenObjects(doc)
    }
    val painted = doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Paint
    val amount = when {
        inRig -> doc.skeletonBones.size.let {
            if (it ==
                1
            ) {
                Ditto3dStrings.statusOneBone()
            } else {
                Ditto3dStrings.statusBones(NumberFormatter.count(it))
            }
        }
        painted -> doc.state.paintBrush.textureResolution.let { "$it × $it" }
        else -> geometry(doc)
    }
    return "${doc.justDone ?: doc.nextStep ?: chosen} · $amount"
}

private fun geometry(doc: SceneEditorDocument): String {
    val chosen = doc.state.selectedIds.mapNotNull(doc.state::objectById)
    val (vertices, triangles) = if (chosen.isEmpty()) {
        with(doc.state.stats) { totalVertices to totalTriangles }
    } else {
        chosen.sumOf { it.vertexCount } to chosen.sumOf { it.triangleCount }
    }
    return "${NumberFormatter.count(vertices)} v, ${NumberFormatter.count(triangles)} t"
}

private fun chosenObjects(doc: SceneEditorDocument): String {
    val chosen = doc.state.selectedIds.mapNotNull(doc.state::objectById)
    return when (chosen.size) {
        0 -> Ditto3dStrings.statusNothingChosen()
        1 -> chosen.single().name
        else -> Ditto3dStrings.statusObjects(NumberFormatter.count(chosen.size))
    }
}

/** The corners, edges or faces chosen on a mesh, or null while whole objects are chosen. */
private fun chosenElements(doc: SceneEditorDocument): String? {
    val counts = doc.subSelectionCounts
    fun said(count: Int, one: String, many: (String) -> String) = when (count) {
        0 -> Ditto3dStrings.statusNothingChosen()
        1 -> one
        else -> many(NumberFormatter.count(count))
    }
    return when (doc.state.editContext) {
        EditContext.Vertex -> said(counts.vertices, Ditto3dStrings.statusOneVertex(), Ditto3dStrings::statusVertices)
        EditContext.Edge -> said(counts.edges, Ditto3dStrings.statusOneEdge(), Ditto3dStrings::statusEdges)
        EditContext.Face -> said(counts.faces, Ditto3dStrings.statusOneFace(), Ditto3dStrings::statusFaces)
        else -> null
    }
}

private fun sculptBrush(doc: SceneEditorDocument): String {
    val name = sculptBrushLabel(doc.activeBrush)
    if (doc.activeBrush != BrushKind.Mask) return Ditto3dStrings.statusBrush(name, doc.sceneLength().text(doc.state.brushPrefs.radius))
    return "$name: ${if (doc.state.brushPrefs.maskErase) Ditto3dStrings.sculptMaskErase() else Ditto3dStrings.sculptMaskPaint()}"
}

private fun paintBrush(doc: SceneEditorDocument): String {
    val brush = doc.state.paintBrush
    val name = doc.activeBrushPresetName.takeIf { brush.tool == PaintToolKind.Brush } ?: paintToolLabel(brush.tool)
    val layer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }?.name
    return listOfNotNull(Ditto3dStrings.statusBrush(name, doc.sceneLength().text(brush.radius)), layer).joinToString(" · ")
}

private fun chosenBone(doc: SceneEditorDocument): String {
    val bone = doc.skeletonBones.getOrNull(doc.selectedBoneIndex) ?: return chosenObjects(doc)
    if (doc.rigSubMode != RigSubMode.WeightPaint) return bone.name
    return "${bone.name}: ${weightOpLabel(doc.weightBrush.op)} ${Reading.Percent.shown(doc.weightBrush.targetWeight).toInt()}%"
}
