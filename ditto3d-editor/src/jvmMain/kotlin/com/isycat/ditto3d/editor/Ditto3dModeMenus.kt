package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import toolkit.ui.MenuItem

/**
 * Mode-specific Blender-parity submenus for Sculpt, UV, and Rig/Weights modes.
 */
internal object Ditto3dModeMenus {
    fun sculptMenus(doc: Ditto3dDocument): List<MenuItem> = listOf(
        MenuItem(
            label = "Mask",
            children = listOf(
                MenuItem("Clear Mask") { doc.actions.sculptMaskOp("clear") },
                MenuItem("Invert Mask") { doc.actions.sculptMaskOp("invert") },
                MenuItem("Smooth Mask") { doc.actions.sculptMaskOp("smooth") },
                MenuItem("Sharpen Mask") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "mask-sharpen") },
                MenuItem("Mask by Cavity") { doc.actions.sculptMaskOp("cavity") },
                MenuItem("Mask by Top Normal") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "mask-normal") },
                MenuItem("Slice Mask") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "mask-slice") },
                MenuItem("Extract Mesh from Mask") { Ditto3dRound2Actions.extractMaskToMesh(doc) },
            ),
        ),
        MenuItem(
            label = "Face Sets",
            children = listOf(
                MenuItem("Init from Loose Parts") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "fset-loose") },
                MenuItem("Face Set from Mask") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "fset-masked") },
                MenuItem("Reveal All") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "reveal-all") },
            ),
        ),
        MenuItem(
            label = "Deformation & Filter",
            children = listOf(
                MenuItem("Polish Surface") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-smooth") },
                MenuItem("Inflate Filter") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-inflate") },
                MenuItem("Sharpen Filter") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-sharpen") },
                MenuItem("Spherize") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-sphere") },
                MenuItem("Relax PolyGroups") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-relax") },
                MenuItem("Fair Surface") { doc.actions.sculptFairSurface() },
                MenuItem.SEPARATOR,
                MenuItem("Cloth Drop") { Ditto3dRound3Actions.clothFilter(doc, forceKind = 0) },
                MenuItem("Cloth Inflate") { Ditto3dRound3Actions.clothFilter(doc, forceKind = 1) },
            ),
        ),
        MenuItem(
            label = "Remesh",
            children = listOf(
                MenuItem("Voxel Remesh", shortcut = "Ctrl+R") { doc.actions.applyModifier("voxel") },
                MenuItem("Detail Flood Fill") { doc.actions.dyntopoFloodFill() },
                MenuItem("Decimate") { doc.actions.applyModifier("decimate") },
            ),
        ),
        MenuItem(
            label = "Multiresolution",
            children = listOf(
                MenuItem("Add Subdivision Level") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "multires-add") },
                MenuItem("Switch to Base Level") { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "multires-base") },
            ),
        ),
    )

    fun uvMenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "UV",
        children = listOf(
            MenuItem("Unwrap (SLIM)") { doc.studio.runUvAction("unwrap") },
            MenuItem("Unwrap (LSCM)") { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "lscm") },
            MenuItem("Follow Active Quads") { Ditto3dRound2Actions.runEditOp(doc, "uv-follow-quads") },
            MenuItem("Smart UV Project") { doc.studio.runUvAction("smart") },
            MenuItem("Lightmap Pack") { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "lightmap") },
            MenuItem.SEPARATOR,
            MenuItem("Auto Seams") { doc.studio.runUvAction("seams") },
            MenuItem("Seams from Islands") { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "seams-islands") },
            MenuItem.SEPARATOR,
            MenuItem("Pack UDIM Tiles") { doc.studio.runUvAction("pack") },
            MenuItem("Average Islands Scale") { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "avg-scale") },
            MenuItem("Relax UVs") { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "relax") },
            MenuItem("Mirror Horizontal (U)") { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0) },
            MenuItem("Mirror Vertical (V)") { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1) },
            MenuItem("Randomize Islands") { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "randomize") },
        ),
    )

    fun rigMenus(doc: Ditto3dDocument): List<MenuItem> = listOf(
        MenuItem(
            label = "Skeleton",
            children = listOf(
                MenuItem("Add Bone") { doc.studio.addSkeletonBone() },
                MenuItem("Subdivide Bone") { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "subdiv-bone") },
                MenuItem("Symmetrize X") { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "sym-x") },
                MenuItem("Recalculate Roll") { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "recalc-roll") },
                MenuItem("Bind Heat Weights") { doc.studio.bindSkinWeights() },
                MenuItem("Bind Envelope Weights") { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "env-weights") },
            ),
        ),
        MenuItem(
            label = "Weights",
            children = listOf(
                MenuItem("Normalize All") { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-norm") },
                MenuItem("Smooth Weights") { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-smooth") },
                MenuItem("Limit Total (4)") { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-limit") },
            ),
        ),
    )

    fun contextMenuExtras(doc: Ditto3dDocument): List<MenuItem> = when (doc.state.macroMode) {
        MacroMode.Uv -> listOf(uvMenu(doc))
        MacroMode.Rig -> rigMenus(doc)
        MacroMode.Nodes -> emptyList()
        MacroMode.Model -> when (doc.state.toolMode) {
            ModelToolMode.MeshEdit -> listOf(
                Ditto3dBlenderMenus.normalsSubmenu(doc),
                Ditto3dBlenderMenus.shadingSubmenu(doc),
                Ditto3dBlenderMenus.vertexSubmenu(doc),
                Ditto3dBlenderMenus.edgeSubmenu(doc),
                Ditto3dBlenderMenus.faceSubmenu(doc),
                Ditto3dBlenderMenus.cleanUpSubmenu(doc),
                Ditto3dBlenderMenus.meshExtraSubmenu(doc),
                Ditto3dBlenderMenus.selectSubmenu(doc),
            )
            ModelToolMode.Sculpt -> sculptMenus(doc)
            ModelToolMode.Paint -> emptyList()
        }
    }
}
