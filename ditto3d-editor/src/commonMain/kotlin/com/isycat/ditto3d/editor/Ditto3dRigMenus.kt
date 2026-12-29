package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.Ditto3dKeys
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/** Rig mode's skeleton and weights menus. */
internal object Ditto3dRigMenus {
    fun rigMenus(doc: Ditto3dDocument): List<MenuItem> {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        val hasBones = doc.skeletonBones.isNotEmpty()
        val hasBoundMesh = doc.rigMeshIds(skelId).isNotEmpty()
        val canBind = hasBoundMesh && hasBones
        val isWeight = doc.rigSubMode == RigSubMode.WeightPaint
        val attached = doc.attachedSkeletons(listOfNotNull(skelId))
        val canTransfer = Ditto3dWeightTransfer.sources(doc).isNotEmpty()
        return listOf(
            MenuItem(
                label = Labels.meshSkeleton(),
                children = listOf(
                    MenuItem(Labels.skelAddBone()) { doc.studio.addSkeletonBone() },
                    MenuItem(Labels.rigBarAddChildBone(), enabled = hasBones) { Ditto3dRigWeightOps.addChildBone(doc) },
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
                    MenuItem(Labels.objectDetachSkeleton(), enabled = attached.isNotEmpty()) {
                        doc.detachSkeletons(attached)
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Labels.rigPoseReset(), enabled = hasBones) { Ditto3dRigBoneOps.resetPose(doc) },
                    MenuItem(Labels.rigApplyPose(), enabled = hasBones) { Ditto3dRigBoneOps.applyPose(doc) },
                ),
            ),
            MenuItem(
                label = Labels.meshWeights(),
                enabled = hasBones || canTransfer,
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
                    MenuItem(Labels.rigGameTransferMenu(), enabled = canTransfer) { Ditto3dWeightTransfer.open(doc) },
                    MenuItem.SEPARATOR,
                    MenuItem(Labels.rigClearWeights(), enabled = canBind) { Ditto3dRigWeightOps.runWeightTool(doc, "clear") },
                ),
            ),
        )
    }
}

internal fun rigContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
    val hasBones = doc.skeletonBones.isNotEmpty()
    val canBind = hasBones && doc.rigMeshIds(skelId).isNotEmpty()
    val isWeight = doc.rigSubMode == RigSubMode.WeightPaint
    val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
    return buildList {
        add(
            MenuItem(
                label = Labels.rigBarWeightPaint(),
                checked = isWeight,
                enabled = hasBones,
            ) {
                Ditto3dRigWeightOps.setSubMode(doc, if (isWeight) RigSubMode.Skeleton else RigSubMode.WeightPaint)
            },
        )
        add(MenuItem.SEPARATOR)
        add(MenuItem(Labels.rigBarAddChildBone(), enabled = hasBones) { Ditto3dRigWeightOps.addChildBone(doc) })
        add(
            MenuItem(Labels.rigSubdivideBone(), enabled = hasBones) {
                Ditto3dMeshDispatcher.runRigMenuAction(doc, "subdiv-bone")
            },
        )
        add(
            MenuItem(Labels.rigSymmetrize(), enabled = hasBones) {
                Ditto3dMeshDispatcher.runRigMenuAction(doc, "sym-x")
            },
        )
        add(
            MenuItem(Labels.rigRecalcRoll(), enabled = hasBones) {
                Ditto3dMeshDispatcher.runRigMenuAction(doc, "recalc-roll")
            },
        )
        add(MenuItem.SEPARATOR)
        add(MenuItem(Labels.meshBindHeatWeights(), enabled = canBind) { doc.studio.bindSkinWeights() })
        add(
            MenuItem(Labels.meshBindEnvelopeWeights(), enabled = canBind) {
                Ditto3dMeshDispatcher.runRigMenuAction(doc, "env-weights")
            },
        )
        detachSkeletonItem(doc, listOfNotNull(skelId))?.let(::add)
        add(MenuItem(Labels.rigPoseReset(), enabled = hasBones) { Ditto3dRigBoneOps.resetPose(doc) })
        if (isWeight && canBind) {
            add(MenuItem.SEPARATOR)
            add(MenuItem(Labels.rigSmoothWeights()) { Ditto3dRigWeightOps.runWeightTool(doc, "smooth") })
            add(MenuItem(Labels.meshNormalizeAll()) { Ditto3dRigWeightOps.runWeightTool(doc, "normalize") })
            add(MenuItem(Labels.meshLimitTotal()) { Ditto3dRigWeightOps.runWeightTool(doc, "limit4") })
            add(MenuItem(Labels.rigClearWeights()) { Ditto3dRigWeightOps.runWeightTool(doc, "clear") })
        }
        if (basic.isEnabled(BasicQuickAction.ResetView)) {
            add(MenuItem.SEPARATOR)
            add(
                MenuItem(Labels.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) {
                    doc.view.frameSelection()
                },
            )
        }
    }
}
