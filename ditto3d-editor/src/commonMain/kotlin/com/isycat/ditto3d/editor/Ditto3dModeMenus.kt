package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.UvUnwrapMethod
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/**
 * Mode-specific submenus for Sculpt, UV, and Rig/Weights modes.
 */
internal object Ditto3dModeMenus {
    private fun canEditMesh(doc: Ditto3dDocument): Boolean = doc.state.activeObject()?.let { !it.locked } == true

    /** Sculpt-mode-only vertex mask menu (shown in top bar and Sculpt right-click menu, never leaked into Edit mode). */
    fun sculptMaskMenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        val maskOn = doc.state.brushPrefs.maskEnabled
        return MenuItem(
            label = Labels.brushMask(),
            enabled = en,
            children = listOf(
                MenuItem(
                    label = Labels.sculptMaskEnabled(),
                    shortcut = "Ctrl+Alt+M",
                    checked = maskOn,
                    enabled = en,
                ) { doc.actions.setSculptMaskEnabled(!maskOn) },
                MenuItem.SEPARATOR,
                MenuItem(Labels.paintMaskClear(), shortcut = "Alt+M", enabled = en) { doc.actions.sculptMaskOp("clear") },
                MenuItem(Labels.paintMaskInvert(), shortcut = "Ctrl+I", enabled = en) { doc.actions.sculptMaskOp("invert") },
                MenuItem(Labels.brushMaskSmooth(), enabled = en) { doc.actions.sculptMaskOp("smooth") },
                MenuItem(Labels.meshSharpenMask(), enabled = en) { Ditto3dMeshDispatcher.runSculptMenuAction(doc, "mask-sharpen") },
                MenuItem(Labels.sculptMaskGrow(), enabled = en) { doc.actions.sculptMaskOp("grow") },
                MenuItem(Labels.sculptMaskShrink(), enabled = en) { doc.actions.sculptMaskOp("shrink") },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshMaskByCavity(), enabled = en) { doc.actions.sculptMaskOp("cavity") },
                MenuItem(Labels.meshMaskByTopNormal(), enabled = en) { Ditto3dMeshDispatcher.runSculptMenuAction(doc, "mask-normal") },
                MenuItem(Labels.meshSliceMask(), enabled = en) { Ditto3dMeshDispatcher.runSculptMenuAction(doc, "mask-slice") },
                MenuItem(Labels.sculptMaskExtract(), enabled = en) { Ditto3dRound2Actions.extractMaskToMesh(doc) },
            ),
        )
    }

    fun sculptMenus(doc: Ditto3dDocument): List<MenuItem> = listOf(sculptMaskMenu(doc))

    fun uvMenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = Labels.macroUv(),
            enabled = en,
            children = listOf(
                MenuItem(
                    label = Labels.uvUnwrap(),
                    enabled = en,
                    children = listOf(
                        MenuItem(Labels.uvUnwrapPelt(), enabled = en) { doc.runUvUnwrap(UvUnwrapMethod.Pelt) },
                        MenuItem(Labels.uvUnwrapSlim(), enabled = en) { doc.runUvUnwrap(UvUnwrapMethod.MinimumStretch) },
                        MenuItem(Labels.uvUnwrapLscm(), enabled = en) { doc.runUvUnwrap(UvUnwrapMethod.AngleBased) },
                        MenuItem(Labels.uvSmartProject(), enabled = en) { doc.runUvUnwrap(UvUnwrapMethod.SmartProject) },
                        MenuItem(Labels.uvFollowQuads(), enabled = en) { doc.runUvUnwrap(UvUnwrapMethod.FollowActiveQuads) },
                        MenuItem.SEPARATOR,
                        MenuItem(Labels.uvProjectBox(), enabled = en) { doc.runUvUnwrap(UvUnwrapMethod.Cube) },
                        MenuItem(Labels.uvProjectCyl(), enabled = en) { doc.runUvUnwrap(UvUnwrapMethod.Cylinder) },
                        MenuItem(Labels.uvProjectSph(), enabled = en) { doc.runUvUnwrap(UvUnwrapMethod.Sphere) },
                        MenuItem.SEPARATOR,
                        MenuItem(Labels.meshLightmapPack(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "lightmap") },
                        MenuItem(Labels.uvReset(), enabled = en) { doc.studio.runUvAction("reset") },
                    ),
                ),
                MenuItem.SEPARATOR,
                MenuItem(Labels.uvAutoSeams(), enabled = en) { doc.studio.runUvAction("seams") },
                MenuItem(Labels.meshSeamsFromIslands(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "seams-islands") },
                MenuItem.SEPARATOR,
                MenuItem(Labels.meshPackUdimTiles(), enabled = en) { doc.studio.runUvAction("pack") },
                MenuItem(Labels.meshAverageIslandsScale(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "avg-scale") },
                MenuItem(Labels.uvRelax(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "relax") },
                MenuItem(Labels.uvMirrorU(), enabled = en) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0) },
                MenuItem(Labels.uvMirrorV(), enabled = en) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1) },
                MenuItem(Labels.meshRandomizeIslands(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "randomize") },
            ),
        )
    }

    fun rigMenus(doc: Ditto3dDocument): List<MenuItem> {
        val hasBones = doc.skeletonBones.isNotEmpty()
        val canBind = canEditMesh(doc) && hasBones
        return listOf(
            MenuItem(
                label = Labels.meshSkeleton(),
                children = listOf(
                    MenuItem(Labels.skelAddBone()) { doc.studio.addSkeletonBone() },
                    MenuItem(Labels.rigSubdivideBone(), enabled = hasBones) {
                        Ditto3dMeshDispatcher.runRigMenuAction(doc, "subdiv-bone")
                    },
                    MenuItem(Labels.rigSymmetrize(), enabled = hasBones) { Ditto3dMeshDispatcher.runRigMenuAction(doc, "sym-x") },
                    MenuItem(Labels.rigRecalcRoll(), enabled = hasBones) { Ditto3dMeshDispatcher.runRigMenuAction(doc, "recalc-roll") },
                    MenuItem(Labels.meshBindHeatWeights(), enabled = canBind) { doc.studio.bindSkinWeights() },
                    MenuItem(Labels.meshBindEnvelopeWeights(), enabled = canBind) {
                        Ditto3dMeshDispatcher.runRigMenuAction(doc, "env-weights")
                    },
                ),
            ),
            MenuItem(
                label = Labels.meshWeights(),
                enabled = canBind,
                children = listOf(
                    MenuItem(Labels.meshNormalizeAll(), enabled = canBind) { Ditto3dMeshDispatcher.runRigMenuAction(doc, "w-norm") },
                    MenuItem(Labels.rigSmoothWeights(), enabled = canBind) { Ditto3dMeshDispatcher.runRigMenuAction(doc, "w-smooth") },
                    MenuItem(Labels.meshLimitTotal(), enabled = canBind) { Ditto3dMeshDispatcher.runRigMenuAction(doc, "w-limit") },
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
                Ditto3dMeshMenus.normalsSubmenu(doc),
                Ditto3dMeshMenus.shadingSubmenu(doc),
                Ditto3dMeshMenus.vertexSubmenu(doc),
                Ditto3dMeshMenus.edgeSubmenu(doc),
                Ditto3dMeshMenus.faceSubmenu(doc),
                Ditto3dMeshMenus.cleanUpSubmenu(doc),
                Ditto3dMeshMenus.meshExtraSubmenu(doc),
                Ditto3dMeshMenus.selectSubmenu(doc),
            )
            ModelToolMode.Sculpt -> sculptMenus(doc)
            ModelToolMode.Paint -> emptyList()
        }
    }
}
