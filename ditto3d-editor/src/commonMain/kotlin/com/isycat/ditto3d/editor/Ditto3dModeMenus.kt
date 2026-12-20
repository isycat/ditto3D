package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.UvUnwrapMethod
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/**
 * Mode-specific submenus for Sculpt, UV, and Rig/Weights modes.
 */
internal object Ditto3dModeMenus {
    private fun canEditMesh(doc: Ditto3dDocument): Boolean = doc.state.activeObject()?.let { it.isMesh && !it.locked } == true

    /** Sculpt-mode vertex mask items shared by the Mask tool Hold Menu and Sculpt right-click menu. */
    fun sculptMaskMenuItems(doc: Ditto3dDocument): List<MenuItem> {
        val en = canEditMesh(doc)
        val maskOn = doc.state.brushPrefs.maskEnabled
        return listOf(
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
        )
    }

    /** Sculpt-mode-only vertex mask submenu (used in Sculpt right-click menu). */
    fun sculptMaskMenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = Labels.brushMask(),
        enabled = canEditMesh(doc),
        children = sculptMaskMenuItems(doc),
    )

    /** Sculpt-mode Multiresolution items. */
    fun sculptMultiresMenuItems(doc: Ditto3dDocument): List<MenuItem> {
        val activeMesh = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked }
        val meshId = activeMesh?.id
        val en = meshId != null
        val info = doc.activeMultiresInfo
        return buildList {
            add(
                MenuItem(label = Labels.multiresBtnSubdivide(), icon = Ditto3dActionIcons.subdivide, enabled = en) {
                    if (meshId != null) doc.subdivideMultires(meshId)
                },
            )
            add(
                MenuItem(label = Labels.multiresBtnRebuild(), icon = Icons.Layers, enabled = en) {
                    if (meshId != null) doc.rebuildMultires(meshId)
                },
            )
            if (meshId != null && info.maxLevel > 0) {
                add(
                    MenuItem(
                        label = "${Labels.multiresSection()} (${info.activeLevel}/${info.maxLevel})",
                        enabled = true,
                        children = buildList {
                            for (lvl in 0..info.maxLevel) {
                                val lvlLabel = if (lvl == 0) Labels.multiresLevelBase() else Labels.multiresLevelItem(level = lvl)
                                add(
                                    MenuItem(label = lvlLabel, checked = info.activeLevel == lvl, enabled = true) {
                                        doc.switchMultiresLevel(meshId, lvl)
                                    },
                                )
                            }
                            add(MenuItem.SEPARATOR)
                            add(
                                MenuItem(label = Labels.multiresBtnApplyBase(), enabled = true) {
                                    doc.applyMultiresBase(meshId)
                                },
                            )
                        },
                    ),
                )
            }
        }
    }

    /** Sculpt-relevant mesh operations shared with Multiresolution (Subdivide / Rebuild) on the Sculpt Action Bar. */
    fun sculptMeshMenuItems(doc: Ditto3dDocument): List<MenuItem> {
        val en = canEditMesh(doc)
        return sculptMultiresMenuItems(doc) + listOf(
            MenuItem.SEPARATOR,
            MenuItem(Labels.meshVoxelRemeshTool(), enabled = en) { doc.openActionTool(ActionToolKind.VoxelRemesh) },
            MenuItem(Labels.meshDecimateTool(), enabled = en) { doc.openActionTool(ActionToolKind.Decimate) },
            MenuItem(Labels.meshDetailFloodFill(), enabled = en) { doc.actions.dyntopoFloodFill() },
            MenuItem.SEPARATOR,
            MenuItem(Ditto3dMeshDispatcher.symmetrizeMenuLabel(doc), enabled = en) {
                Ditto3dMeshDispatcher.runTopologyAction(doc, "symmetrize")
            },
            Ditto3dMeshMenus.shadingSubmenu(doc),
            MenuItem(Labels.meshRecalculateOutside(), shortcut = "Shift+N", enabled = en) {
                Ditto3dMeshDispatcher.runNormalAction(doc, "outside")
            },
            MenuItem(Labels.meshApplyTransform(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "apply-trs") },
        )
    }

    fun sculptMeshMenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = Labels.actionMenuMesh(),
        icon = Icons.Layers,
        enabled = canEditMesh(doc),
        children = sculptMeshMenuItems(doc),
    )

    /** Standard action-tool filter menu for the Sculpt Action Bar (Sculpt-only geometry/cloth filters). */
    fun sculptFilterMenuItems(doc: Ditto3dDocument): List<MenuItem> {
        val en = canEditMesh(doc)
        return listOf(
            MenuItem(Labels.sculptFilterTabMesh(), enabled = en) { doc.openActionTool(ActionToolKind.MeshFilter) },
            MenuItem(Labels.sculptFilterTabCloth(), enabled = en) { doc.openActionTool(ActionToolKind.ClothFilter) },
            MenuItem.SEPARATOR,
            MenuItem(Labels.brushFairSurface(), enabled = en) { doc.actions.sculptFairSurface() },
        )
    }

    fun uvMenuItems(doc: Ditto3dDocument): List<MenuItem> {
        val en = canEditMesh(doc)
        val activeMethod = doc.state.uvPrefs.unwrapMethod
        return listOf(
            MenuItem(Labels.uvMarkSeam(), shortcut = "C", enabled = en) { doc.studio.runUvAction("mark-seam") },
            MenuItem(Labels.uvClearSeam(), shortcut = "Del", enabled = en) { doc.studio.runUvAction("clear-seam") },
            MenuItem(Labels.uvAutoSeams(), enabled = en) { doc.studio.runUvAction("seams") },
            MenuItem(Labels.meshSeamsFromIslands(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "seams-islands") },
            MenuItem.SEPARATOR,
            MenuItem("${Labels.uvUnwrap()} (${uvUnwrapMethodLabel(activeMethod)})", shortcut = "U", enabled = en) {
                doc.runUvUnwrap()
            },
            MenuItem(
                label = Labels.uvUnwrapMethod(),
                enabled = en,
                children = listOf(
                    MenuItem(Labels.uvUnwrapPelt(), checked = activeMethod == UvUnwrapMethod.Pelt, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.Pelt)
                    },
                    MenuItem(Labels.uvUnwrapSlim(), checked = activeMethod == UvUnwrapMethod.MinimumStretch, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.MinimumStretch)
                    },
                    MenuItem(Labels.uvUnwrapLscm(), checked = activeMethod == UvUnwrapMethod.AngleBased, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.AngleBased)
                    },
                    MenuItem(Labels.uvSmartProject(), checked = activeMethod == UvUnwrapMethod.SmartProject, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.SmartProject)
                    },
                    MenuItem(Labels.uvFollowQuads(), checked = activeMethod == UvUnwrapMethod.FollowActiveQuads, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.FollowActiveQuads)
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Labels.uvProjectBox(), checked = activeMethod == UvUnwrapMethod.Cube, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.Cube)
                    },
                    MenuItem(Labels.uvProjectCyl(), checked = activeMethod == UvUnwrapMethod.Cylinder, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.Cylinder)
                    },
                    MenuItem(Labels.uvProjectSph(), checked = activeMethod == UvUnwrapMethod.Sphere, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.Sphere)
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Labels.meshLightmapPack(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "lightmap") },
                    MenuItem(Labels.uvReset(), enabled = en) { doc.studio.runUvAction("reset") },
                ),
            ),
            MenuItem.SEPARATOR,
            MenuItem(Labels.meshPackUdimTiles(), shortcut = "P", enabled = en) { doc.studio.runUvAction("pack") },
            MenuItem(Labels.uvOrient(), enabled = en) { doc.studio.runUvAction("orient") },
            MenuItem(Labels.meshAverageIslandsScale(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "avg-scale") },
            MenuItem(Labels.uvRelax(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "relax") },
            MenuItem.SEPARATOR,
            MenuItem(Labels.uvMirrorU(), enabled = en) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0) },
            MenuItem(Labels.uvMirrorV(), enabled = en) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1) },
            MenuItem(Labels.meshRandomizeIslands(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "randomize") },
        )
    }

    fun uvMenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = Labels.macroUv(),
        icon = Icons.Grid,
        enabled = canEditMesh(doc),
        children = uvMenuItems(doc),
    )

    fun rigMenus(doc: Ditto3dDocument): List<MenuItem> {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        val hasBones = doc.skeletonBones.isNotEmpty()
        val hasBoundMesh = Ditto3dHierarchyOps.boundMeshIds(doc, skelId).isNotEmpty()
        val canBind = hasBoundMesh && hasBones
        val isWeight = doc.rigSubMode == RigSubMode.WeightPaint
        return listOf(
            MenuItem(
                label = Labels.meshSkeleton(),
                children = listOf(
                    MenuItem(Labels.skelAddBone()) { doc.studio.addSkeletonBone() },
                    MenuItem(Labels.rigBarAddChildBone()) { Ditto3dRigWeightOps.addChildBone(doc) },
                    MenuItem(Labels.rigSubdivideBone(), enabled = hasBones) {
                        Ditto3dMeshDispatcher.runRigMenuAction(doc, "subdiv-bone")
                    },
                    MenuItem(Labels.rigSymmetrize(), enabled = hasBones) { Ditto3dMeshDispatcher.runRigMenuAction(doc, "sym-x") },
                    MenuItem(Labels.rigRecalcRoll(), enabled = hasBones) { Ditto3dMeshDispatcher.runRigMenuAction(doc, "recalc-roll") },
                    MenuItem(Ditto3dDocument.stripMnemonic(Labels.actionDelete()), enabled = hasBones) {
                        Ditto3dRigBoneOps.deleteBone(doc, doc.selectedBoneIndex)
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Labels.meshBindHeatWeights(), enabled = canBind) { doc.studio.bindSkinWeights() },
                    MenuItem(Labels.meshBindEnvelopeWeights(), enabled = canBind) {
                        Ditto3dMeshDispatcher.runRigMenuAction(doc, "env-weights")
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Labels.rigPoseReset(), enabled = hasBones) { Ditto3dRigBoneOps.resetPose(doc) },
                    MenuItem("Apply Pose", enabled = hasBones) { Ditto3dRigBoneOps.applyPose(doc) },
                ),
            ),
            MenuItem(
                label = Labels.meshWeights(),
                enabled = hasBones,
                children = listOf(
                    MenuItem(
                        label = Labels.rigBarWeightPaint(),
                        checked = isWeight,
                        enabled = hasBones,
                    ) {
                        Ditto3dRigWeightOps.setSubMode(doc, if (isWeight) RigSubMode.Skeleton else RigSubMode.WeightPaint)
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Labels.meshNormalizeAll(), enabled = canBind) { Ditto3dRigWeightOps.runWeightTool(doc, "normalize") },
                    MenuItem(Labels.rigSmoothWeights(), enabled = canBind) { Ditto3dRigWeightOps.runWeightTool(doc, "smooth") },
                    MenuItem(Labels.meshLimitTotal(), enabled = canBind) { Ditto3dRigWeightOps.runWeightTool(doc, "limit4") },
                    MenuItem(Labels.rigGameMirror(), enabled = canBind) { Ditto3dRigWeightOps.runWeightTool(doc, "mirror") },
                    MenuItem("Clear Bone Weights", enabled = canBind) { Ditto3dRigWeightOps.runWeightTool(doc, "clear") },
                ),
            ),
        )
    }

    fun contextMenuExtras(doc: Ditto3dDocument): List<MenuItem> = when (doc.state.macroMode) {
        MacroMode.Uv -> uvMenuItems(doc)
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
            ModelToolMode.Sculpt -> emptyList()
            ModelToolMode.Paint -> emptyList()
        }
    }
}
