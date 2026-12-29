package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.isycat.compose.ditto.Tool
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.Icons

/** Bones and their weights: the way of working, bones to add and change, how they hold the mesh, and their weights put right. */
internal fun rigTools(doc: Ditto3dDocument): List<List<Tool>> {
    val hasBone = doc.skeletonBones.isNotEmpty()
    val hasMesh = doc.rigMeshIds().isNotEmpty()
    val why = if (hasBone) Ditto3dStrings.offNoMesh() else Ditto3dStrings.offNoBones()
    val painting = doc.rigSubMode == RigSubMode.WeightPaint
    fun weights(name: String, icon: ImageVector, enabled: Boolean, op: String) =
        Tool(name, icon, enabled = enabled, why = why) { Ditto3dRigWeightOps.runWeightTool(doc, op) }
    fun onBones(name: String, icon: ImageVector, enabled: Boolean, action: String) =
        Tool(name, icon, enabled = enabled, why = why) { Ditto3dMeshDispatcher.runRigMenuAction(doc, action) }
    return listOf(
        listOf(
            Tool(Ditto3dStrings.rigBarSkeletonPose(), Icons.Animation, on = !painting) {
                Ditto3dRigWeightOps.setSubMode(doc, RigSubMode.Skeleton)
            },
            Tool(Ditto3dStrings.rigBarWeightPaint(), Icons.Paint, on = painting, enabled = hasBone, why = why) {
                Ditto3dRigWeightOps.setSubMode(doc, RigSubMode.WeightPaint)
            },
        ),
        listOf(
            Tool(Ditto3dStrings.skelAddBone(), Icons.Plus) { doc.studio.addSkeletonBone() },
            Tool(Ditto3dStrings.rigBarAddChildBone(), Icons.Raise, enabled = hasBone, why = why) { Ditto3dRigWeightOps.addChildBone(doc) },
            onBones(Ditto3dStrings.rigSubdivideBone(), Ditto3dActionIcons.subdivide, hasBone, "subdiv-bone"),
            onBones(Ditto3dStrings.rigSymmetrize(), Ditto3dActionIcons.symmetry, hasBone, "sym-x"),
            onBones(Ditto3dStrings.rigRecalcRoll(), Icons.Rotate, hasBone, "recalc-roll"),
        ),
        listOf(
            Tool(Ditto3dStrings.skelBindWeights(), Icons.Link, enabled = hasMesh && hasBone, why = why) { doc.studio.bindSkinWeights() },
            onBones(Ditto3dStrings.rigEnvWeights(), Icons.Layers, hasMesh && hasBone, "env-weights"),
            Tool(Ditto3dStrings.rigPoseReset(), Icons.Orbit, enabled = hasBone, why = why) { Ditto3dRigBoneOps.resetPose(doc) },
        ),
        listOf(
            weights(Ditto3dStrings.rigSmoothWeights(), Icons.Smooth, hasMesh && hasBone, "smooth"),
            weights(Ditto3dStrings.rigNormWeights(), Icons.Filter, hasMesh, "normalize"),
            weights(Ditto3dStrings.rigLimitWeights(), Icons.Tools, hasMesh, "limit4"),
        ),
    )
}
