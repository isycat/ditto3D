package com.isycat.ditto3d.editor

import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/**
 * Mesh Edit submenus (Normals, Shading, Clean Up, Vertex, Edge, Face, Topology, Select)
 * shared by the document menu bar, right-click viewport context menu, and ActionBar menus.
 */
internal object Ditto3dMeshMenus {
    private fun canEditMesh(doc: Ditto3dDocument): Boolean = doc.state.activeObject()?.let { it.isMesh && !it.locked } == true

    private fun inSubEdit(doc: Ditto3dDocument): Boolean = doc.state.editContext in setOf(
        com.isycat.ditto3d.core.EditContext.Vertex,
        com.isycat.ditto3d.core.EditContext.Edge,
        com.isycat.ditto3d.core.EditContext.Face,
    )

    private fun hasTwoMeshes(doc: Ditto3dDocument): Boolean =
        canEditMesh(doc) && doc.state.order.count { doc.state.objectById(it)?.let { o -> o.isMesh && o.visible } == true } >= 2

    fun normalsSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = Labels.meshNormals(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshRecalculateOutside(), shortcut = "Shift+N", enabled = en) {
                    Ditto3dMeshDispatcher.runNormalAction(doc, "outside")
                },
                MenuItem(Labels.meshRecalculateInside(), shortcut = "Ctrl+Shift+N", enabled = en) {
                    Ditto3dMeshDispatcher.runNormalAction(doc, "inside")
                },
                MenuItem(Labels.meshFlipNormals(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "flip") },
                MenuItem(Labels.meshResetVectors(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "reset") },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshWeightedNormalsCombined(), enabled = en) {
                    Ditto3dMeshDispatcher.runNormalAction(doc, "weighted-both")
                },
                MenuItem(Labels.meshWeightedNormalsFaceArea(), enabled = en) {
                    Ditto3dMeshDispatcher.runNormalAction(doc, "weighted-area")
                },
                MenuItem(Labels.meshWeightedNormalsCornerAngle(), enabled = en) {
                    Ditto3dMeshDispatcher.runNormalAction(doc, "weighted-angle")
                },
                MenuItem(Labels.meshSmoothNormals(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "smooth-n") },
                MenuItem(Labels.meshSpherizeNormals(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "spherize") },
            ),
        )
    }

    fun shadingSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = Labels.inspectorFieldShading(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshShadeSmooth(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "shade-smooth") },
                MenuItem(Labels.meshShadeFlat(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "shade-flat") },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshAutoSmoothThirty(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "auto-30") },
                MenuItem(Labels.meshAutoSmoothFortyFive(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "auto-45") },
                MenuItem(Labels.meshAutoSmoothSixty(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "auto-60") },
                MenuItem(Labels.meshMarkSharpByAngleDefault(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "sharp-45") },
            ),
        )
    }

    fun cleanUpSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = Labels.meshCleanUp(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshCleanUpToolTool(), enabled = en) { doc.openActionTool(ActionToolKind.CleanUp) },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshDeleteLoose(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "delete-loose") },
                MenuItem(Labels.meshMakePlanarFaces(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "make-planar") },
                MenuItem(Labels.meshFillHoles(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "fill-holes") },
                MenuItem(Labels.meshMergeByDistanceTool(), enabled = en) {
                    doc.openActionTool(ActionToolKind.CleanUp) { it.copy(cleanMergeByDist = true, cleanLimitedDissolve = false) }
                },
                MenuItem(Labels.meshLimitedDissolveTool(), enabled = en) {
                    doc.openActionTool(ActionToolKind.CleanUp) { it.copy(cleanLimitedDissolve = true, cleanMergeByDist = false) }
                },
            ),
        )
    }

    fun vertexSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        val sub = en && inSubEdit(doc)
        return MenuItem(
            label = Labels.editDomainVertex(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshBevelVertices(), shortcut = "Ctrl+Shift+B", enabled = sub) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "bevel-verts")
                },
                MenuItem(Labels.meshMergeAtCenter(), shortcut = "M", enabled = sub) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "merge-center")
                },
                MenuItem(Labels.meshMergeByDistance(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "merge-dist") },
                MenuItem(Labels.meshShrinkFatten(), shortcut = "Alt+S", enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "shrink-fatten")
                },
                MenuItem(Labels.meshSmoothVertices(), enabled = en) { doc.actions.applyModifier("smooth") },
                MenuItem(Labels.meshLaplacianSmooth(), enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "laplacian-smooth")
                },
                MenuItem(Labels.meshRipVertices(), shortcut = "V", enabled = sub) { Ditto3dRound2Actions.runEditOp(doc, "rip") },
                MenuItem(Labels.editConnectVerts(), shortcut = "J", enabled = sub) { Ditto3dRound3Actions.connectVertices(doc) },
                MenuItem(Labels.meshDissolveVertices(), shortcut = "Ctrl+X", enabled = sub) { doc.actions.dissolveActive() },
            ),
        )
    }

    fun edgeSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        val sub = en && inSubEdit(doc)
        return MenuItem(
            label = Labels.editDomainEdge(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshSubdivideExact(), shortcut = "Ctrl+Shift+S", enabled = en) { doc.actions.subdivideActive() },
                MenuItem(Labels.actionSmoothSubdivide(), enabled = en) { doc.actions.smoothSubdivideActive() },
                MenuItem(Labels.meshUnSubdivide(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "unsubdivide") },
                MenuItem(Labels.meshBevelEdges(), shortcut = "Ctrl+B", enabled = sub) { doc.actions.bevelActive() },
                MenuItem(Labels.meshSmoothBevelSegments(), enabled = sub) { Ditto3dRound2Actions.runEditOp(doc, "bevel-smooth") },
                MenuItem(Labels.meshLoopCut(), shortcut = "Ctrl+R", enabled = en) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.LoopCut)
                },
                MenuItem(Labels.meshEdgeSlide(), shortcut = "GG", enabled = sub) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Slide)
                },
                MenuItem(Labels.modelingToolKnife(), shortcut = "K", enabled = en) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Knife)
                },
                MenuItem(Labels.modelingToolBisect(), enabled = en) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Bisect)
                },
                MenuItem(Labels.modelingToolBridge(), enabled = en) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Bridge)
                },
                MenuItem(Labels.meshOffsetEdgeLoop(), enabled = sub) { Ditto3dRound2Actions.runEditOp(doc, "offset-loop") },
                MenuItem(Labels.meshEdgeSplit(), enabled = sub) { Ditto3dMeshDispatcher.runTopologyAction(doc, "edge-split") },
                MenuItem(Labels.meshDissolveEdges(), shortcut = "Ctrl+X", enabled = sub) { doc.actions.dissolveActive() },
                MenuItem(Labels.meshMarkSharpByAngle(), enabled = en) { Ditto3dMeshDispatcher.runNormalAction(doc, "sharp-45") },
            ),
        )
    }

    fun faceSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        val sub = en && inSubEdit(doc)
        return MenuItem(
            label = Labels.editDomainFace(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshExtrudeRegion(), shortcut = "E", enabled = sub) { doc.actions.extrudeActive() },
                MenuItem(Labels.meshExtrudeIndividual(), enabled = sub) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "extrude-indiv")
                },
                MenuItem(Labels.meshExtrudeManifold(), enabled = sub) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "extrude-manifold")
                },
                MenuItem(Labels.meshInsetFaces(), shortcut = "I", enabled = sub) { doc.actions.insetActive() },
                MenuItem(Labels.meshMakeFace(), shortcut = "F", enabled = sub) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "make-face")
                },
                MenuItem(Labels.meshGridFill(), enabled = en) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.GridFill)
                },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshTriangulateFaces(), shortcut = "Ctrl+T", enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "triangulate")
                },
                MenuItem(Labels.actionTrisToQuads(), shortcut = "Alt+J", enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "tris-to-quads")
                },
                MenuItem(Labels.meshBeautifyFaces(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "beautify") },
                MenuItem(Labels.meshPokeFaces(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "poke") },
                MenuItem(Labels.meshWireframeFaces(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "wireframe-faces") },
            ),
        )
    }

    fun selectSubmenu(doc: Ditto3dDocument): MenuItem = Ditto3dSelectMenuOps.buildSelectMenu(doc)

    fun meshExtraSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        val boolEn = hasTwoMeshes(doc)
        return MenuItem(
            label = Labels.meshTopology(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshSplitSelection(), shortcut = "Y", enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "split")
                },
                MenuItem(Labels.meshBisectPlane(), enabled = en) { Ditto3dRound2Actions.runEditOp(doc, "bisect") },
                MenuItem(Labels.editBooleanCut(), enabled = boolEn) { Ditto3dRound3Actions.booleanWithOther(doc, op = 1) },
                MenuItem(Labels.editBooleanUnion(), enabled = boolEn) { Ditto3dRound3Actions.booleanWithOther(doc, op = 0) },
                MenuItem(Labels.editBooleanIntersect(), enabled = boolEn) { Ditto3dRound3Actions.booleanWithOther(doc, op = 2) },
                MenuItem(Ditto3dMeshDispatcher.symmetrizeMenuLabel(doc), enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "symmetrize")
                },
                MenuItem(Ditto3dMeshDispatcher.snapToSymmetryMenuLabel(doc), enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "snap-sym")
                },
                MenuItem(Labels.meshConvexHull(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "convex-hull") },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshOriginToGeometry(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "origin-geom") },
                MenuItem(Labels.meshOriginToWorld(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "origin-world") },
                MenuItem(Labels.meshApplyTransform(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "apply-trs") },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshDataTransferTool(), enabled = en) {
                    doc.state.activeObjectId?.let { doc.openEditTool(DataTransfer(it)) }
                },
                MenuItem(Labels.meshAuditTool(), enabled = en) { doc.state.activeObjectId?.let(doc::openPrintAudit) },
            ),
        )
    }

    fun remeshSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = Labels.meshRemeshSubdivision(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshVoxelRemeshTool(), enabled = en) { doc.openActionTool(ActionToolKind.VoxelRemesh) },
                MenuItem(Labels.meshDecimateTool(), enabled = en) { doc.openActionTool(ActionToolKind.Decimate) },
                MenuItem(Labels.meshRetopologyTool(), enabled = en) { Ditto3dRetopoTool.open(doc) },
                MenuItem(Labels.retopoNewMesh(), enabled = en) { Ditto3dRetopoTool.openNew(doc) },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshSubdivideExact(), shortcut = "Ctrl+Shift+S", enabled = en) { doc.actions.subdivideActive() },
                MenuItem(Labels.actionSmoothSubdivide(), enabled = en) { doc.actions.smoothSubdivideActive() },
                MenuItem(Labels.meshUnSubdivide(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "unsubdivide") },
            ),
        )
    }

    fun deformSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = Labels.meshDeformFilter(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshSolidifyTool(), enabled = en) { doc.openActionTool(ActionToolKind.Solidify) },
                MenuItem(Labels.meshMirrorTool(), enabled = en) { doc.openActionTool(ActionToolKind.Mirror) },
                MenuItem(Labels.meshSmoothTool(), enabled = en) { doc.openActionTool(ActionToolKind.SmoothMesh) },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshShrinkFatten(), shortcut = "Alt+S", enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "shrink-fatten")
                },
                MenuItem(Labels.meshLaplacianSmooth(), enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "laplacian-smooth")
                },
                MenuItem(Ditto3dMeshDispatcher.symmetrizeMenuLabel(doc), enabled = en) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "symmetrize")
                },
            ),
        )
    }
}
