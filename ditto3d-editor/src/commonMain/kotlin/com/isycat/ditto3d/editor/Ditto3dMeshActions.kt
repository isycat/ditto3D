package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SymmetryKind
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch
import kotlin.math.PI
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val AXIS_X = 0
private const val AXIS_Z = 2

fun Ditto3dDocumentActions.runNormalOp(label: String, op: suspend (Ditto3dDocument, Long) -> Unit) {
    runMeshModifier(label) { scene, id -> op(scene, id) }
}

fun Ditto3dDocumentActions.shadeAutoSmoothDeg(degrees: Float) {
    runNormalOp(Labels.meshAutoSmoothDegrees(degrees.toInt())) { scene, id -> scene.shadeAutoSmooth(id, degrees * DEG_TO_RAD) }
}

fun Ditto3dDocumentActions.spherizeNormalsActive() {
    val center = doc.state.activeObject()?.bounds?.center
    runNormalOp(Labels.meshSpherizeNormals()) { scene, id ->
        val cx = center?.x ?: 0f
        val cy = center?.y ?: 0f
        val cz = center?.z ?: 0f
        scene.spherizeNormals(id, cx, cy, cz, 1.0f)
    }
}

fun Ditto3dDocumentActions.runMeshCleanOp(label: String, op: suspend (Ditto3dDocument, Long) -> Unit) {
    runMeshModifier(label) { scene, id ->
        scene.withTemporaryMeshMode(id, MeshMode.Edit) { op(scene, id) }
    }
}

fun Ditto3dDocumentActions.runExtendedSelectOp(
    label: String,
    requiredDomain: SelectionDomain? = null,
    op: suspend (Ditto3dDocument, Long, SelectionDomain) -> Unit,
) {
    val domain = doc.state.activeFeatureDomain ?: return
    if (requiredDomain != null && domain != requiredDomain) return
    val ids = doc.state.selectedMeshIds
    if (ids.isEmpty()) return
    doc.context.scope.launch {
        if (doc.state.activeFeatureDomain != domain) return@launch
        for (id in doc.state.selectedMeshIds) {
            doc.primitives.setMode(id, MeshMode.Edit)
            op(doc, id, domain)
        }
        doc.enforceKernelSelectionInvariant()
        doc.announce(label)
        doc.requestRender()
    }
}

fun Ditto3dDocumentActions.runExtendedSculptOp(label: String, op: suspend (Ditto3dDocument, Long) -> Unit) {
    runMeshModifier(label) { scene, id ->
        scene.withTemporaryMeshMode(id, MeshMode.Sculpt) { op(scene, id) }
    }
}

fun Ditto3dStudioActions.runExtendedUvOp(label: String, op: suspend (Ditto3dDocument, Long) -> Unit) {
    val id = doc.state.activeObjectId ?: return
    doc.history.edit(label, EditScope.meshAndPaint(id)) {
        op(doc, id)
        doc.syncPaintAfterUvChange(id)
        doc.announce(label)
        refreshUvPreview()
        doc.requestRender()
    }
}

fun Ditto3dStudioActions.runRigOp(label: String, op: suspend (Ditto3dDocument, Long) -> Unit) {
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
    val meshIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
    val targets = meshIds.ifEmpty { listOfNotNull(doc.state.activeObjectId) }
    if (targets.isEmpty()) return
    doc.history.edit(label, EditScope(targets)) {
        for (mid in targets) op(doc, mid)
        doc.announce(label)
        doc.requestRender()
    }
}

/**
 * Dispatcher for all Edit, Normals, Shading, Clean Up, Topology, Selection,
 * Sculpt, UV, and Rig menu operations backed directly by `dittomesh`.
 */
object Ditto3dMeshDispatcher {
    fun runNormalAction(doc: Ditto3dDocument, op: String) = when (op) {
        "outside" -> doc.actions.runNormalOp(Labels.meshRecalculateNormalsOutside()) { s, id -> s.recalculateNormalsOutside(id) }
        "inside" -> doc.actions.runNormalOp(Labels.meshRecalculateNormalsInside()) { s, id -> s.recalculateNormalsInside(id) }
        "flip" -> doc.actions.runNormalOp(Labels.meshFlipNormals()) { s, id -> s.flipNormals(id) }
        "reset" -> doc.actions.runNormalOp(Labels.meshResetNormals()) { s, id -> s.recomputeNormalsFull(id) }
        "weighted-area" -> doc.actions.runNormalOp(Labels.meshWeightedNormalsArea()) { s, id -> s.weightedNormals(id, mode = 0) }
        "weighted-angle" -> doc.actions.runNormalOp(Labels.meshWeightedNormalsAngle()) { s, id -> s.weightedNormals(id, mode = 1) }
        "weighted-both" -> doc.actions.runNormalOp(Labels.meshWeightedNormals()) { s, id -> s.weightedNormals(id, mode = 2) }
        "smooth-n" -> doc.actions.runNormalOp(Labels.meshSmoothNormals()) { s, id -> s.smoothNormals(id) }
        "spherize" -> doc.actions.spherizeNormalsActive()
        "shade-smooth" -> doc.actions.runNormalOp(Labels.meshShadeSmooth()) { s, id -> s.shadeFaces(id, smooth = true) }
        "shade-flat" -> doc.actions.runNormalOp(Labels.meshShadeFlat()) { s, id -> s.shadeFaces(id, smooth = false) }
        "auto-30" -> doc.actions.shadeAutoSmoothDeg(ANGLE_30)
        "auto-45" -> doc.actions.shadeAutoSmoothDeg(ANGLE_45)
        "auto-60" -> doc.actions.shadeAutoSmoothDeg(ANGLE_60)
        "sharp-45" -> doc.actions.runNormalOp(Labels.meshMarkSharp()) { s, id -> s.markSharpByAngle(id, ANGLE_45 * DEG_TO_RAD) }
        else -> Unit
    }

    fun runTopologyAction(doc: Ditto3dDocument, op: String) = when (op) {
        "delete-loose" -> doc.actions.runMeshCleanOp(Labels.meshDeleteLoose()) { s, id -> s.deleteLoose(id) }
        "make-planar" -> doc.actions.runMeshCleanOp(Labels.meshMakePlanarFaces()) { s, id -> s.makePlanarFaces(id) }
        "merge-dist" -> doc.actions.runMeshCleanOp(Labels.meshMergeByDistance()) { s, id -> s.mergeByDistance(id) }
        "merge-center" -> doc.actions.runMeshCleanOp(Labels.meshMergeAtCenter()) { s, id -> s.mergeAtCenter(id) }
        "limited-dissolve" -> doc.actions.runMeshCleanOp(Labels.meshLimitedDissolve()) { s, id -> s.limitedDissolve(id) }
        "fill-holes" -> doc.actions.runMeshCleanOp(Labels.meshFillHoles()) { s, id -> s.fillHoles(id) }
        "split" -> doc.actions.runMeshCleanOp(Labels.meshSplitSelection()) { s, id -> s.splitSelection(id) }
        "symmetrize" -> runSymmetrizeActive(doc)
        "snap-sym" -> runSnapToSymmetryActive(doc)
        "convex-hull" -> doc.actions.runMeshCleanOp(Labels.meshConvexHull()) { s, id -> s.convexHull(id) }
        "origin-geom" -> doc.actions.runMeshCleanOp(Labels.meshOriginToGeometry()) { s, id -> s.setOrigin(id, mode = 1) }
        "origin-world" -> doc.actions.runMeshCleanOp(Labels.meshOriginToWorld()) { s, id -> s.setOrigin(id, mode = 0) }
        "apply-trs" -> doc.actions.runMeshCleanOp(Labels.meshApplyTransform()) { s, id -> s.applyTransform(id) }
        "triangulate" -> doc.actions.runMeshCleanOp(Labels.meshTriangulate()) { s, id -> s.triangulateFaces(id) }
        "tris-to-quads" -> doc.actions.runMeshCleanOp(Labels.actionTrisToQuads()) { s, id -> s.trisToQuads(id) }
        "beautify" -> doc.actions.runMeshCleanOp(Labels.meshBeautifyFaces()) { s, id -> s.beautifyFill(id) }
        "poke" -> doc.actions.runMeshCleanOp(Labels.meshPokeFaces()) { s, id -> s.pokeSelectedFaces(id) }
        "wireframe-faces" -> doc.actions.runMeshCleanOp(Labels.meshWireframeFaces()) { s, id -> s.wireframeFaces(id) }
        "make-face" -> doc.actions.runMeshCleanOp(Labels.meshMakeFace()) { s, id -> s.makeFace(id) }
        "grid-fill" -> doc.actions.runMeshCleanOp(Labels.meshGridFill()) { s, id -> s.gridFill(id) }
        "extrude-indiv" -> doc.actions.runMeshCleanOp(Labels.meshExtrudeIndividual()) { s, id -> s.extrudeIndividual(id) }
        "extrude-manifold" -> doc.actions.runMeshCleanOp(Labels.meshExtrudeManifold()) { s, id -> s.extrudeManifold(id) }
        "bevel-verts" -> doc.actions.runMeshCleanOp(Labels.meshBevelVertices()) { s, id -> s.bevelSelectedVertices(id) }
        "edge-split" -> doc.actions.runMeshCleanOp(Labels.meshEdgeSplit()) { s, id -> s.edgeSplitSelected(id) }
        "unsubdivide" -> doc.actions.runMeshCleanOp(Labels.meshUnSubdivide()) { s, id -> s.unsubdivide(id) }
        "shrink-fatten" -> doc.actions.runMeshCleanOp(Labels.meshShrinkFatten()) { s, id -> s.shrinkFatten(id) }
        "laplacian-smooth" -> doc.actions.runMeshCleanOp(Labels.meshLaplacianSmooth()) { s, id -> s.laplacianSmooth(id) }
        else -> Unit
    }

    fun runSelectAction(doc: Ditto3dDocument, op: String) = when (op) {
        "boundary" -> doc.actions.runExtendedSelectOp(Labels.meshSelectBoundary(), SelectionDomain.Edge) { s, id, _ ->
            s.selectBoundaryEdges(id)
        }
        "non-manifold" -> doc.actions.runExtendedSelectOp(Labels.meshSelectNonManifold(), SelectionDomain.Edge) { s, id, _ ->
            s.selectByTrait(id, kind = 0)
        }
        "loose" -> doc.actions.runExtendedSelectOp(Labels.meshSelectLoose(), SelectionDomain.Vertex) { s, id, _ ->
            s.selectByTrait(id, kind = 2)
        }
        "interior" -> doc.actions.runExtendedSelectOp(Labels.meshSelectInteriorFaces(), SelectionDomain.Face) { s, id, _ ->
            s.selectByTrait(id, kind = 3)
        }
        "checker" -> doc.actions.runExtendedSelectOp(Labels.meshCheckerDeselect()) { s, id, dom -> s.selectCheckerDeselect(id, dom) }
        "mirror" -> doc.actions.runExtendedSelectOp(Labels.meshSelectMirrorX()) { s, id, dom -> s.selectMirror(id, dom, axis = 0) }
        else -> Unit
    }

    fun runSculptMenuAction(doc: Ditto3dDocument, op: String) = when (op) {
        "mask-sharpen" -> doc.actions.runExtendedSculptOp(Labels.meshSharpenMask()) { s, id -> s.maskSharpen(id) }
        "mask-normal" -> doc.actions.runExtendedSculptOp(Labels.meshMaskByTopNormal()) { s, id -> s.maskByNormal(id) }
        "mask-slice" -> doc.actions.runExtendedSculptOp(Labels.meshSliceMask()) { s, id -> s.maskSlice(id) }
        "filter-smooth" -> doc.actions.runExtendedSculptOp(Labels.meshFilterSmooth()) { s, id -> s.meshFilter(id, filterKind = 2) }
        "filter-inflate" -> doc.actions.runExtendedSculptOp(Labels.meshFilterInflate()) { s, id -> s.meshFilter(id, filterKind = 0) }
        "filter-relax" -> doc.actions.runExtendedSculptOp(Labels.meshFilterRelaxPolygroups()) { s, id -> s.meshFilter(id, filterKind = 6) }
        "filter-sharpen" -> doc.actions.runExtendedSculptOp(Labels.meshFilterSharpen()) { s, id -> s.meshFilter(id, filterKind = 3) }
        "filter-sphere" -> doc.actions.runExtendedSculptOp(Labels.meshFilterSpherize()) { s, id -> s.meshFilter(id, filterKind = 4) }
        "fset-loose" -> doc.actions.runExtendedSculptOp(Labels.meshFaceSetsFromLoose()) { s, id -> s.faceSetInitLoose(id) }
        "fset-masked" -> doc.actions.runExtendedSculptOp(Labels.meshFaceSetFromMask()) { s, id -> s.faceSetFromMasked(id) }
        "reveal-all" -> doc.actions.runExtendedSculptOp(Labels.meshRevealAll()) { s, id -> s.revealAll(id) }
        "multires-add" -> doc.actions.runExtendedSculptOp(Labels.meshMultiresSubdivide()) { s, id ->
            s.multiresAddLevel(id)
            s.activeMultiresInfo = s.primitives.multires.info(id)
        }
        "multires-rebuild" -> doc.actions.runExtendedSculptOp(Labels.multiresBtnRebuild()) { s, id ->
            s.primitives.multires.rebuildSubdivisions(id, REBUILD_MAX_LEVELS)
            s.activeMultiresInfo = s.primitives.multires.info(id)
        }
        "multires-base" -> doc.actions.runExtendedSculptOp(Labels.meshMultiresBaseLevel()) { s, id ->
            s.multiresSwitchLevel(id, 0)
            s.activeMultiresInfo = s.primitives.multires.info(id)
        }
        "multires-conform-base" -> doc.actions.runExtendedSculptOp(Labels.multiresBtnConformBase()) { s, id ->
            s.primitives.multires.conformBase(id)
            s.activeMultiresInfo = s.primitives.multires.info(id)
        }
        "multires-apply-base" -> doc.actions.runExtendedSculptOp(Labels.multiresBtnApplyBase()) { s, id ->
            s.primitives.multires.applyBase(id)
            s.activeMultiresInfo = s.primitives.multires.info(id)
        }
        else -> Unit
    }

    fun runUvMenuAction(doc: Ditto3dDocument, op: String) = when (op) {
        "lscm" -> doc.studio.runExtendedUvOp(Labels.meshUnwrapLscm()) { s, id ->
            s.primitives.uv.unwrapLscm(id, margin = 0.02f, relaxIters = 6)
        }
        "lightmap" -> doc.studio.runExtendedUvOp(Labels.meshLightmapPack()) { s, id -> s.lightmapPack(id) }
        "seams-islands" -> doc.studio.runExtendedUvOp(Labels.meshSeamsFromIslands()) { s, id -> s.seamsFromIslands(id) }
        "avg-scale" -> doc.studio.runExtendedUvOp(Labels.meshAverageIslandsScale()) { s, id -> s.primitives.uv.averageIslandsScale(id) }
        "relax" -> doc.studio.runExtendedUvOp(Labels.uvRelax()) { s, id -> s.primitives.uv.relaxUvs(id, iterations = 6) }
        "randomize" -> doc.studio.runExtendedUvOp(Labels.meshRandomizeIslands()) { s, id -> s.randomizeIslands(id) }
        else -> Unit
    }

    fun runRigMenuAction(doc: Ditto3dDocument, op: String) = when (op) {
        "subdiv-bone", "sym-x", "recalc-roll", "env-weights" -> {
            val label = when (op) {
                "subdiv-bone" -> Labels.rigSubdivideBone()
                "sym-x" -> Labels.rigSymmetrize()
                "recalc-roll" -> Labels.rigRecalcRoll()
                else -> Labels.rigEnvWeights()
            }
            val skeleton = Ditto3dHierarchyOps.activeSkeletonId(doc)
            val meshes = if (op == "env-weights") {
                doc.rigMeshIds(skeleton)
            } else {
                Ditto3dHierarchyOps.boundMeshIds(doc, skeleton)
            }
            doc.history.edit(label, EditScope(meshes)) { doc.runRigMenuAction(op, meshes) }
            Unit
        }
        "w-norm" -> doc.studio.runRigOp(Labels.rigNormWeights()) { s, id -> s.weightNormalizeAll(id) }
        "w-smooth" -> doc.studio.runRigOp(Labels.rigSmoothWeights()) { s, id -> s.weightSmooth(id) }
        "w-limit" -> doc.studio.runRigOp(Labels.meshLimitTotalWeights()) { s, id -> s.weightLimitTotal(id) }
        else -> Unit
    }

    internal fun symmetrizeMenuLabel(doc: Ditto3dDocument): String {
        val badge = symmetryBadge(symmetryToApply(doc))
        return if (badge != null) "Symmetrize ($badge)" else "Symmetrize"
    }

    internal fun snapToSymmetryMenuLabel(doc: Ditto3dDocument): String {
        val badge = symmetryBadge(symmetryToApply(doc))
        val base = Labels.meshSnapToSymmetry()
        return if (badge != null) "$base ($badge)" else base
    }

    /** The symmetry that is on, or else X: these commands need none switched on first. */
    private fun symmetryToApply(doc: Ditto3dDocument): SymmetrySettings =
        activeSymmetrySettings(doc).let { if (it.anyActive) it else it.copy(kind = SymmetryKind.Planar, mirrorX = true) }

    private fun activeSymmetrySettings(doc: Ditto3dDocument): SymmetrySettings = when (doc.state.toolMode) {
        ModelToolMode.Sculpt -> doc.state.brushPrefs.effectiveSymmetry(doc.state.sceneSymmetry)
        ModelToolMode.Paint -> doc.state.paintBrush.effectiveSymmetry(doc.state.sceneSymmetry)
        ModelToolMode.MeshEdit -> doc.state.sceneSymmetry
    }

    private fun symmetryBadge(sym: SymmetrySettings): String? {
        if (!sym.anyActive) return null
        val parts = buildList {
            if (sym.axisMask != 0) {
                val axes = buildString {
                    if (sym.mirrorX) append('X')
                    if (sym.mirrorY) append('Y')
                    if (sym.mirrorZ) append('Z')
                }
                if (axes.isNotEmpty()) add(axes)
            }
            if (sym.effectiveRadialCount > 1) {
                val axisChar = when (sym.radialAxis) {
                    AXIS_X -> 'X'
                    AXIS_Z -> 'Z'
                    else -> 'Y'
                }
                add("${sym.effectiveRadialCount}× $axisChar")
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" + ")
    }

    private fun runSymmetrizeActive(doc: Ditto3dDocument) {
        val sym = symmetryToApply(doc)
        val label = symmetrizeMenuLabel(doc)
        doc.actions.runMeshCleanOp(label) { s, id -> s.symmetrizeWithSymmetry(id, sym) }
    }

    private fun runSnapToSymmetryActive(doc: Ditto3dDocument) {
        val sym = symmetryToApply(doc)
        val label = snapToSymmetryMenuLabel(doc)
        doc.actions.runMeshCleanOp(label) { s, id -> s.snapToSymmetryWithSymmetry(id, sym) }
    }

    private const val ANGLE_30 = 30f
    private const val ANGLE_45 = 45f
    private const val ANGLE_60 = 60f
}
