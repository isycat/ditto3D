package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import toolkit.ui.MenuItem

/**
 * Mode-specific Blender-parity submenus for Sculpt, UV, and Rig/Weights modes.
 */
internal object Ditto3dModeMenus {
    private fun canEditMesh(doc: Ditto3dDocument): Boolean = doc.state.activeObject()?.let { !it.locked } == true

    /** Sculpt-mode-only vertex mask menu (shown in Sculpt right-click menu, never leaked into Edit mode). */
    fun sculptMaskMenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = "Mask",
            enabled = en,
            children = listOf(
                MenuItem("Clear Mask", enabled = en) { doc.actions.sculptMaskOp("clear") },
                MenuItem("Invert Mask", enabled = en) { doc.actions.sculptMaskOp("invert") },
                MenuItem("Smooth Mask", enabled = en) { doc.actions.sculptMaskOp("smooth") },
                MenuItem("Sharpen Mask", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "mask-sharpen") },
                MenuItem("Mask by Cavity", enabled = en) { doc.actions.sculptMaskOp("cavity") },
                MenuItem("Mask by Top Normal", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "mask-normal") },
                MenuItem("Slice Mask", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "mask-slice") },
                MenuItem("Extract Mesh from Mask", enabled = en) { Ditto3dRound2Actions.extractMaskToMesh(doc) },
            ),
        )
    }

    fun sculptMenus(doc: Ditto3dDocument): List<MenuItem> = listOf(sculptMaskMenu(doc))

    fun uvMenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = "UV",
            enabled = en,
            children = listOf(
                MenuItem("Unwrap (SLIM)", enabled = en) { doc.studio.runUvAction("unwrap") },
                MenuItem("Unwrap (LSCM)", enabled = en) { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "lscm") },
                MenuItem("Follow Active Quads", enabled = en) { Ditto3dRound2Actions.runEditOp(doc, "uv-follow-quads") },
                MenuItem("Smart UV Project", enabled = en) { doc.studio.runUvAction("smart") },
                MenuItem("Lightmap Pack", enabled = en) { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "lightmap") },
                MenuItem.SEPARATOR,
                MenuItem("Auto Seams", enabled = en) { doc.studio.runUvAction("seams") },
                MenuItem("Seams from Islands", enabled = en) { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "seams-islands") },
                MenuItem.SEPARATOR,
                MenuItem("Pack UDIM Tiles", enabled = en) { doc.studio.runUvAction("pack") },
                MenuItem("Average Islands Scale", enabled = en) { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "avg-scale") },
                MenuItem("Relax UVs", enabled = en) { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "relax") },
                MenuItem("Mirror Horizontal (U)", enabled = en) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0) },
                MenuItem("Mirror Vertical (V)", enabled = en) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1) },
                MenuItem("Randomize Islands", enabled = en) { Ditto3dBlenderDispatcher.runUvMenuAction(doc, "randomize") },
            ),
        )
    }

    fun rigMenus(doc: Ditto3dDocument): List<MenuItem> {
        val hasBones = doc.skeletonBones.isNotEmpty()
        val canBind = canEditMesh(doc) && hasBones
        return listOf(
            MenuItem(
                label = "Skeleton",
                children = listOf(
                    MenuItem("Add Bone") { doc.studio.addSkeletonBone() },
                    MenuItem("Subdivide Bone", enabled = hasBones) { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "subdiv-bone") },
                    MenuItem("Symmetrize X", enabled = hasBones) { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "sym-x") },
                    MenuItem("Recalculate Roll", enabled = hasBones) { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "recalc-roll") },
                    MenuItem("Bind Heat Weights", enabled = canBind) { doc.studio.bindSkinWeights() },
                    MenuItem("Bind Envelope Weights", enabled = canBind) { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "env-weights") },
                ),
            ),
            MenuItem(
                label = "Weights",
                enabled = canBind,
                children = listOf(
                    MenuItem("Normalize All", enabled = canBind) { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-norm") },
                    MenuItem("Smooth Weights", enabled = canBind) { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-smooth") },
                    MenuItem("Limit Total (4)", enabled = canBind) { Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-limit") },
                ),
            ),
        )
    }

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
