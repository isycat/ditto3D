package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.applyTransform
import com.isycat.ditto3d.kernel.averageIslandsScale
import com.isycat.ditto3d.kernel.beautifyFill
import com.isycat.ditto3d.kernel.bevelSelectedVertices
import com.isycat.ditto3d.kernel.computeEnvelopeWeights
import com.isycat.ditto3d.kernel.convexHull
import com.isycat.ditto3d.kernel.deleteLoose
import com.isycat.ditto3d.kernel.edgeSplitSelected
import com.isycat.ditto3d.kernel.extrudeIndividual
import com.isycat.ditto3d.kernel.extrudeManifold
import com.isycat.ditto3d.kernel.faceSetFromMasked
import com.isycat.ditto3d.kernel.faceSetInitLoose
import com.isycat.ditto3d.kernel.fillHoles
import com.isycat.ditto3d.kernel.flipNormals
import com.isycat.ditto3d.kernel.gridFill
import com.isycat.ditto3d.kernel.laplacianSmooth
import com.isycat.ditto3d.kernel.lightmapPack
import com.isycat.ditto3d.kernel.limitedDissolve
import com.isycat.ditto3d.kernel.makeFace
import com.isycat.ditto3d.kernel.makePlanarFaces
import com.isycat.ditto3d.kernel.markSharpByAngle
import com.isycat.ditto3d.kernel.maskByNormal
import com.isycat.ditto3d.kernel.maskSharpen
import com.isycat.ditto3d.kernel.maskSlice
import com.isycat.ditto3d.kernel.mergeAtCenter
import com.isycat.ditto3d.kernel.mergeByDistance
import com.isycat.ditto3d.kernel.meshFilter
import com.isycat.ditto3d.kernel.multiresAddLevel
import com.isycat.ditto3d.kernel.multiresSwitchLevel
import com.isycat.ditto3d.kernel.pokeSelectedFaces
import com.isycat.ditto3d.kernel.randomizeIslands
import com.isycat.ditto3d.kernel.recalculateNormalsInside
import com.isycat.ditto3d.kernel.recalculateNormalsOutside
import com.isycat.ditto3d.kernel.recalculateRoll
import com.isycat.ditto3d.kernel.recomputeNormalsFull
import com.isycat.ditto3d.kernel.relaxUvs
import com.isycat.ditto3d.kernel.revealAll
import com.isycat.ditto3d.kernel.seamsFromIslands
import com.isycat.ditto3d.kernel.selectBoundaryEdges
import com.isycat.ditto3d.kernel.selectByTrait
import com.isycat.ditto3d.kernel.selectCheckerDeselect
import com.isycat.ditto3d.kernel.selectMirror
import com.isycat.ditto3d.kernel.setOrigin
import com.isycat.ditto3d.kernel.shadeAutoSmooth
import com.isycat.ditto3d.kernel.shadeFaces
import com.isycat.ditto3d.kernel.shrinkFatten
import com.isycat.ditto3d.kernel.smoothNormals
import com.isycat.ditto3d.kernel.snapToSymmetry
import com.isycat.ditto3d.kernel.spherizeNormals
import com.isycat.ditto3d.kernel.splitSelection
import com.isycat.ditto3d.kernel.subdivideBone
import com.isycat.ditto3d.kernel.symmetrize
import com.isycat.ditto3d.kernel.symmetrizeX
import com.isycat.ditto3d.kernel.triangulateFaces
import com.isycat.ditto3d.kernel.trisToQuads
import com.isycat.ditto3d.kernel.unsubdivide
import com.isycat.ditto3d.kernel.unwrapLscm
import com.isycat.ditto3d.kernel.weightLimitTotal
import com.isycat.ditto3d.kernel.weightNormalizeAll
import com.isycat.ditto3d.kernel.weightSmooth
import com.isycat.ditto3d.kernel.weightedNormals
import com.isycat.ditto3d.kernel.wireframeFaces
import kotlinx.coroutines.launch
import kotlin.math.PI

private const val DEG_TO_RAD = (PI / 180.0).toFloat()

private fun Ditto3dDocumentActions.activeDomain(): SelectionDomain = when (doc.state.editContext) {
    EditContext.Vertex -> SelectionDomain.Vertex
    EditContext.Edge -> SelectionDomain.Edge
    else -> SelectionDomain.Face
}

fun Ditto3dDocumentActions.runNormalOp(label: String, op: (DittoScene, Long) -> Unit) {
    runMeshModifier(label) { scene, id -> op(scene, id) }
}

fun Ditto3dDocumentActions.shadeAutoSmoothDeg(degrees: Float) {
    runNormalOp("Auto-Smooth ${degrees.toInt()}°") { scene, id -> scene.edit.shadeAutoSmooth(id, degrees * DEG_TO_RAD) }
}

fun Ditto3dDocumentActions.spherizeNormalsActive() {
    val center = doc.state.activeObject()?.bounds?.center
    runNormalOp("Spherize Normals") { scene, id ->
        val cx = center?.x ?: 0f
        val cy = center?.y ?: 0f
        val cz = center?.z ?: 0f
        scene.edit.spherizeNormals(id, cx, cy, cz, 1.0f)
    }
}

fun Ditto3dDocumentActions.runMeshCleanOp(label: String, op: (DittoScene, Long) -> Unit) {
    runMeshModifier(label) { scene, id ->
        scene.setMode(id, MeshMode.Edit)
        op(scene, id)
    }
}

fun Ditto3dDocumentActions.runExtendedSelectOp(label: String, op: (DittoScene, Long, SelectionDomain) -> Unit) {
    val id = doc.state.activeObjectId ?: return
    val domain = activeDomain()
    doc.context.scope.launch {
        doc.actor.runOnKernel { scene ->
            scene.setMode(id, MeshMode.Edit)
            op(scene, id, domain)
        }
        doc.announce(label)
        doc.requestRender()
    }
}

fun Ditto3dDocumentActions.runExtendedSculptOp(label: String, op: (DittoScene, Long) -> Unit) {
    runMeshModifier(label) { scene, id ->
        scene.setMode(id, MeshMode.Sculpt)
        op(scene, id)
    }
}

fun Ditto3dStudioActions.runExtendedUvOp(label: String, op: (DittoScene, Long) -> Unit) {
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        doc.actor.runOnKernel { scene -> op(scene, id) }
        doc.actions.recordKernelUndo(label, id)
        doc.announce(label)
        refreshUvPreview()
        doc.requestRender()
    }
}

fun Ditto3dStudioActions.runRigOp(label: String, op: (DittoScene, Long) -> Unit) {
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
    val meshIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
    val targets = meshIds.ifEmpty { listOfNotNull(doc.state.activeObjectId) }
    if (targets.isEmpty()) return
    doc.context.scope.launch {
        doc.actor.runOnKernel { scene ->
            for (mid in targets) op(scene, mid)
        }
        doc.announce(label)
        doc.requestRender()
    }
}

/**
 * Dispatcher for all Blender-parity Edit, Normals, Shading, Clean Up, Topology, Selection,
 * Sculpt, UV, and Rig menu operations backed directly by `dittomesh`.
 */
object Ditto3dBlenderDispatcher {
    fun runNormalAction(doc: Ditto3dDocument, op: String) = when (op) {
        "outside" -> doc.actions.runNormalOp("Recalculate Normals Outside") { s, id -> s.edit.recalculateNormalsOutside(id) }
        "inside" -> doc.actions.runNormalOp("Recalculate Normals Inside") { s, id -> s.edit.recalculateNormalsInside(id) }
        "flip" -> doc.actions.runNormalOp("Flip Normals") { s, id -> s.edit.flipNormals(id) }
        "reset" -> doc.actions.runNormalOp("Reset Normals") { s, id -> s.edit.recomputeNormalsFull(id) }
        "weighted-area" -> doc.actions.runNormalOp("Weighted Normals (Area)") { s, id -> s.edit.weightedNormals(id, mode = 0) }
        "weighted-angle" -> doc.actions.runNormalOp("Weighted Normals (Angle)") { s, id -> s.edit.weightedNormals(id, mode = 1) }
        "weighted-both" -> doc.actions.runNormalOp("Weighted Normals") { s, id -> s.edit.weightedNormals(id, mode = 2) }
        "smooth-n" -> doc.actions.runNormalOp("Smooth Normals") { s, id -> s.edit.smoothNormals(id) }
        "spherize" -> doc.actions.spherizeNormalsActive()
        "shade-smooth" -> doc.actions.runNormalOp("Shade Smooth") { s, id -> s.edit.shadeFaces(id, smooth = true) }
        "shade-flat" -> doc.actions.runNormalOp("Shade Flat") { s, id -> s.edit.shadeFaces(id, smooth = false) }
        "auto-30" -> doc.actions.shadeAutoSmoothDeg(ANGLE_30)
        "auto-45" -> doc.actions.shadeAutoSmoothDeg(ANGLE_45)
        "auto-60" -> doc.actions.shadeAutoSmoothDeg(ANGLE_60)
        "sharp-45" -> doc.actions.runNormalOp("Mark Sharp (45°)") { s, id -> s.edit.markSharpByAngle(id, ANGLE_45 * DEG_TO_RAD) }
        else -> Unit
    }

    fun runTopologyAction(doc: Ditto3dDocument, op: String) = when (op) {
        "delete-loose" -> doc.actions.runMeshCleanOp("Delete Loose") { s, id -> s.edit.deleteLoose(id) }
        "make-planar" -> doc.actions.runMeshCleanOp("Make Planar Faces") { s, id -> s.edit.makePlanarFaces(id) }
        "merge-dist" -> doc.actions.runMeshCleanOp("Merge by Distance") { s, id -> s.edit.mergeByDistance(id) }
        "merge-center" -> doc.actions.runMeshCleanOp("Merge at Center") { s, id -> s.edit.mergeAtCenter(id) }
        "limited-dissolve" -> doc.actions.runMeshCleanOp("Limited Dissolve") { s, id -> s.edit.limitedDissolve(id) }
        "fill-holes" -> doc.actions.runMeshCleanOp("Fill Holes") { s, id -> s.edit.fillHoles(id) }
        "split" -> doc.actions.runMeshCleanOp("Split Selection") { s, id -> s.edit.splitSelection(id) }
        "symmetrize" -> doc.actions.runMeshCleanOp("Symmetrize X") { s, id -> s.edit.symmetrize(id, axis = 0) }
        "snap-sym" -> doc.actions.runMeshCleanOp("Snap to Symmetry") { s, id -> s.edit.snapToSymmetry(id, axis = 0) }
        "convex-hull" -> doc.actions.runMeshCleanOp("Convex Hull") { s, id -> s.edit.convexHull(id) }
        "origin-geom" -> doc.actions.runMeshCleanOp("Origin to Geometry") { s, id -> s.edit.setOrigin(id, mode = 1) }
        "origin-world" -> doc.actions.runMeshCleanOp("Origin to World") { s, id -> s.edit.setOrigin(id, mode = 0) }
        "apply-trs" -> doc.actions.runMeshCleanOp("Apply Transform") { s, id -> s.edit.applyTransform(id) }
        "triangulate" -> doc.actions.runMeshCleanOp("Triangulate") { s, id -> s.edit.triangulateFaces(id) }
        "tris-to-quads" -> doc.actions.runMeshCleanOp("Tris to Quads") { s, id -> s.edit.trisToQuads(id) }
        "beautify" -> doc.actions.runMeshCleanOp("Beautify Faces") { s, id -> s.edit.beautifyFill(id) }
        "poke" -> doc.actions.runMeshCleanOp("Poke Faces") { s, id -> s.edit.pokeSelectedFaces(id) }
        "wireframe-faces" -> doc.actions.runMeshCleanOp("Wireframe Faces") { s, id -> s.edit.wireframeFaces(id) }
        "make-face" -> doc.actions.runMeshCleanOp("Make Face") { s, id -> s.edit.makeFace(id) }
        "grid-fill" -> doc.actions.runMeshCleanOp("Grid Fill") { s, id -> s.edit.gridFill(id) }
        "extrude-indiv" -> doc.actions.runMeshCleanOp("Extrude Individual") { s, id -> s.edit.extrudeIndividual(id) }
        "extrude-manifold" -> doc.actions.runMeshCleanOp("Extrude Manifold") { s, id -> s.edit.extrudeManifold(id) }
        "bevel-verts" -> doc.actions.runMeshCleanOp("Bevel Vertices") { s, id -> s.edit.bevelSelectedVertices(id) }
        "edge-split" -> doc.actions.runMeshCleanOp("Edge Split") { s, id -> s.edit.edgeSplitSelected(id) }
        "unsubdivide" -> doc.actions.runMeshCleanOp("Un-Subdivide") { s, id -> s.edit.unsubdivide(id) }
        "shrink-fatten" -> doc.actions.runMeshCleanOp("Shrink / Fatten") { s, id -> s.edit.shrinkFatten(id) }
        "laplacian-smooth" -> doc.actions.runMeshCleanOp("Laplacian Smooth") { s, id -> s.edit.laplacianSmooth(id) }
        else -> Unit
    }

    fun runSelectAction(doc: Ditto3dDocument, op: String) = when (op) {
        "boundary" -> doc.actions.runExtendedSelectOp("Select Boundary") { s, id, _ -> s.edit.selectBoundaryEdges(id) }
        "non-manifold" -> doc.actions.runExtendedSelectOp("Select Non-Manifold") { s, id, _ -> s.edit.selectByTrait(id, kind = 0) }
        "loose" -> doc.actions.runExtendedSelectOp("Select Loose") { s, id, _ -> s.edit.selectByTrait(id, kind = 1) }
        "interior" -> doc.actions.runExtendedSelectOp("Select Interior Faces") { s, id, _ -> s.edit.selectByTrait(id, kind = 2) }
        "checker" -> doc.actions.runExtendedSelectOp("Checker Deselect") { s, id, dom -> s.edit.selectCheckerDeselect(id, dom) }
        "mirror" -> doc.actions.runExtendedSelectOp("Select Mirror X") { s, id, dom -> s.edit.selectMirror(id, dom, axis = 0) }
        else -> Unit
    }

    fun runSculptMenuAction(doc: Ditto3dDocument, op: String) = when (op) {
        "mask-sharpen" -> doc.actions.runExtendedSculptOp("Sharpen Mask") { s, id -> s.sculpt.maskSharpen(id) }
        "mask-normal" -> doc.actions.runExtendedSculptOp("Mask by Top Normal") { s, id -> s.sculpt.maskByNormal(id) }
        "mask-slice" -> doc.actions.runExtendedSculptOp("Slice Mask") { s, id -> s.sculpt.maskSlice(id) }
        "filter-smooth" -> doc.actions.runExtendedSculptOp("Filter: Smooth") { s, id -> s.sculpt.meshFilter(id, filterKind = 2) }
        "filter-inflate" -> doc.actions.runExtendedSculptOp("Filter: Inflate") { s, id -> s.sculpt.meshFilter(id, filterKind = 0) }
        "filter-relax" -> doc.actions.runExtendedSculptOp("Filter: Relax PolyGroups") { s, id -> s.sculpt.meshFilter(id, filterKind = 6) }
        "filter-sharpen" -> doc.actions.runExtendedSculptOp("Filter: Sharpen") { s, id -> s.sculpt.meshFilter(id, filterKind = 3) }
        "filter-sphere" -> doc.actions.runExtendedSculptOp("Filter: Spherize") { s, id -> s.sculpt.meshFilter(id, filterKind = 4) }
        "fset-loose" -> doc.actions.runExtendedSculptOp("Face Sets from Loose") { s, id -> s.sculpt.faceSetInitLoose(id) }
        "fset-masked" -> doc.actions.runExtendedSculptOp("Face Set from Mask") { s, id -> s.sculpt.faceSetFromMasked(id) }
        "reveal-all" -> doc.actions.runExtendedSculptOp("Reveal All") { s, id -> s.sculpt.revealAll(id) }
        "multires-add" -> doc.actions.runExtendedSculptOp("Multires Subdivide") { s, id -> s.sculpt.multiresAddLevel(id) }
        "multires-base" -> doc.actions.runExtendedSculptOp("Multires Base Level") { s, id -> s.sculpt.multiresSwitchLevel(id, 0) }
        else -> Unit
    }

    fun runUvMenuAction(doc: Ditto3dDocument, op: String) = when (op) {
        "lscm" -> doc.studio.runExtendedUvOp("Unwrap LSCM") { s, id -> s.uv.unwrapLscm(id) }
        "lightmap" -> doc.studio.runExtendedUvOp("Lightmap Pack") { s, id -> s.uv.lightmapPack(id) }
        "seams-islands" -> doc.studio.runExtendedUvOp("Seams from Islands") { s, id -> s.uv.seamsFromIslands(id) }
        "avg-scale" -> doc.studio.runExtendedUvOp("Average Islands Scale") { s, id -> s.uv.averageIslandsScale(id) }
        "relax" -> doc.studio.runExtendedUvOp("Relax UVs") { s, id -> s.uv.relaxUvs(id) }
        "randomize" -> doc.studio.runExtendedUvOp("Randomize Islands") { s, id -> s.uv.randomizeIslands(id) }
        else -> Unit
    }

    fun runRigMenuAction(doc: Ditto3dDocument, op: String) = when (op) {
        "subdiv-bone" -> doc.studio.runRigOp("Subdivide Bone") { _, _ -> doc.rig?.subdivideBone(0, 1) }
        "sym-x" -> doc.studio.runRigOp("Symmetrize Skeleton X") { _, _ -> doc.rig?.symmetrizeX() }
        "recalc-roll" -> doc.studio.runRigOp("Recalculate Roll") { _, _ -> doc.rig?.recalculateRoll(0) }
        "env-weights" -> doc.studio.runRigOp("Envelope Weights") { _, id -> doc.rig?.computeEnvelopeWeights(id) }
        "w-norm" -> doc.studio.runRigOp("Normalize Weights") { s, id -> s.edit.weightNormalizeAll(id) }
        "w-smooth" -> doc.studio.runRigOp("Smooth Weights") { s, id -> s.edit.weightSmooth(id) }
        "w-limit" -> doc.studio.runRigOp("Limit Total Weights (4)") { s, id -> s.edit.weightLimitTotal(id) }
        else -> Unit
    }

    private const val ANGLE_30 = 30f
    private const val ANGLE_45 = 45f
    private const val ANGLE_60 = 60f
}
