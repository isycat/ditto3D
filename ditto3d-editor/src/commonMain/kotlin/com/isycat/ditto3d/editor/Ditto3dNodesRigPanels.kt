package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.TippedFieldRow
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.FieldRow
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors

/** Interactive Visual Geometry Nodes Graph Editor workspace for `MacroMode.Nodes`. */
@Composable
internal fun NodesWorkspacePane(doc: Ditto3dDocument, leftClearance: Dp, modifier: Modifier = Modifier) {
    GeoNodesWorkspace(doc, leftClearance, modifier)
}

/**
 * Floating bottom action bar for `MacroMode.Rig` using the exact shared [FloatingActionBarRow]
 * (`46.dp` height, `34.dp` buttons, `18.dp` icons) for total visual consistency across modes.
 */
@Composable
internal fun RigFloatingActionBar(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val hasBone = doc.skeletonBones.isNotEmpty()
    val hasActive = doc.state.activeObject() != null
    val isWeight = doc.rigSubMode == RigSubMode.WeightPaint
    FloatingActionBarRow(modifier = modifier) {
        BarIcon(Icons.Animation, "Skeleton & Pose", selected = !isWeight) {
            Ditto3dRigWeightOps.setSubMode(doc, RigSubMode.Skeleton)
        }
        BarIcon(Icons.Paint, "Weight Paint", selected = isWeight, enabled = hasBone) {
            Ditto3dRigWeightOps.setSubMode(doc, RigSubMode.WeightPaint)
        }
        BarDivider()
        BarIcon(Icons.Plus, "Add Child Bone") { Ditto3dRigWeightOps.addChildBone(doc) }
        BarIcon(Ditto3dActionIcons.subdivide, Ditto3dStrings.rigSubdivideBone(), enabled = hasBone) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "subdiv-bone")
        }
        BarIcon(Icons.Orbit, Ditto3dStrings.rigSymmetrize(), enabled = hasBone) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "sym-x")
        }
        BarIcon(Icons.Rotate, Ditto3dStrings.rigRecalcRoll(), enabled = hasBone) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "recalc-roll")
        }
        BarDivider()
        BarIcon(Icons.Link, Ditto3dStrings.skelBindWeights(), enabled = hasActive && hasBone) {
            doc.studio.bindSkinWeights()
        }
        BarIcon(Icons.Layers, Ditto3dStrings.rigEnvWeights(), enabled = hasActive && hasBone) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "env-weights")
        }
        BarDivider()
        BarIcon(Icons.Smooth, Ditto3dStrings.rigSmoothWeights(), enabled = hasActive) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-smooth")
        }
        BarIcon(Icons.Filter, Ditto3dStrings.rigNormWeights(), enabled = hasActive) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-norm")
        }
        BarIcon(Icons.Tools, Ditto3dStrings.rigLimitWeights(), enabled = hasActive) {
            Ditto3dBlenderDispatcher.runRigMenuAction(doc, "w-limit")
        }
    }
}

@Composable
internal fun RigInspectorSections(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val bones = doc.skeletonBones
    val safeIdx = if (bones.isNotEmpty()) doc.selectedBoneIndex.coerceIn(0, bones.lastIndex) else 0
    var pitchDeg by remember(safeIdx) { mutableFloatStateOf(0f) }
    var yawDeg by remember(safeIdx) { mutableFloatStateOf(0f) }
    var rollDeg by remember(safeIdx) { mutableFloatStateOf(0f) }

    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
    val skelObj = skelId?.let { doc.state.objectById(it) }
    val bindTargets = doc.state.order.mapNotNull { doc.state.objectById(it) }
        .filter { it.kind == com.isycat.ditto3d.core.SceneObjectKind.Group || it.isMesh }
    val boundCount = Ditto3dHierarchyOps.boundMeshIds(doc, skelId).size

    InspectorSection(title = Ditto3dStrings.rigSectionSkeleton(), icon = Icons.Animation) {
        TippedFieldRow("Rig Mode", "Switch between Skeleton editing/posing and interactive 3D Weight Painting.") {
            DittoPillSegmented(
                selected = doc.rigSubMode,
                options = RigSubMode.entries,
                label = { it.label },
                onSelect = { mode -> Ditto3dRigWeightOps.setSubMode(doc, mode) },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow("Skeleton") {
            Label(skelObj?.name ?: "None", color = colors.text, modifier = Modifier.weight(1f))
            Button("New") { Ditto3dHierarchyOps.addSkeletonObject(doc) }
        }
        if (skelId != null && skelObj != null) {
            val targetOptions: List<Long?> = listOf(null) + bindTargets.map { it.id }
            FieldRow("Attach To") {
                DittoDropdown(
                    selected = skelObj.targetGroupId?.takeIf { id -> bindTargets.any { it.id == id } },
                    options = targetOptions,
                    label = { tid -> tid?.let { doc.state.objectById(it)?.name } ?: "Active Mesh" },
                    onSelect = { tid -> Ditto3dHierarchyOps.attachSkeletonTarget(doc, skelId, tid) },
                    modifier = Modifier.weight(1f),
                )
            }
            FieldRow("Bound Meshes") {
                Label("$boundCount", color = colors.textSecondary, modifier = Modifier.weight(1f))
            }
        }
        FieldRow(Ditto3dStrings.rigBoneCount()) {
            Label("${bones.size}", color = colors.text, modifier = Modifier.weight(1f))
            Button("+ Bone") { Ditto3dRigWeightOps.addChildBone(doc) }
        }
        if (bones.isNotEmpty()) {
            FieldRow("Active Bone") {
                DittoDropdown(
                    selected = safeIdx,
                    options = bones.indices.toList(),
                    label = { bones[it].name },
                    onSelect = { next -> Ditto3dRigWeightOps.selectBone(doc, next) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
    }
    if (doc.rigSubMode == RigSubMode.WeightPaint && bones.isNotEmpty()) {
        RigWeightPaintInspectorSection(doc)
    } else if (bones.isNotEmpty()) {
        val bone = bones[safeIdx]
        InspectorSection(title = Ditto3dStrings.rigPoseSection(), icon = Icons.Rotate) {
            FieldRow(Ditto3dStrings.rigPosePitch()) {
                DpiMatchedSlider(pitchDeg, -180.0..180.0, { v ->
                    pitchDeg = v
                    Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, pitchDeg, yawDeg, rollDeg)
                }, Modifier.weight(1f), decimals = 0, suffix = "°")
            }
            FieldRow(Ditto3dStrings.rigPoseYaw()) {
                DpiMatchedSlider(yawDeg, -180.0..180.0, { v ->
                    yawDeg = v
                    Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, pitchDeg, yawDeg, rollDeg)
                }, Modifier.weight(1f), decimals = 0, suffix = "°")
            }
            FieldRow(Ditto3dStrings.rigPoseRoll()) {
                DpiMatchedSlider(rollDeg, -180.0..180.0, { v ->
                    rollDeg = v
                    Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, pitchDeg, yawDeg, rollDeg)
                }, Modifier.weight(1f), decimals = 0, suffix = "°")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(Ditto3dStrings.rigPoseReset()) {
                    pitchDeg = 0f
                    yawDeg = 0f
                    rollDeg = 0f
                    Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, 0f, 0f, 0f)
                }
            }
        }
    }
}

@Composable
private fun RigWeightPaintInspectorSection(doc: Ditto3dDocument) {
    val wb = doc.weightBrush
    InspectorSection(title = "Weight Brush", icon = Icons.Paint) {
        TippedFieldRow("Operation", "Add, Subtract, Set exact weight, or Smooth skin weights on the active bone (hold Ctrl to subtract).") {
            DittoPillSegmented(
                selected = wb.op,
                options = WeightBrushOp.entries,
                label = { it.label },
                onSelect = { op -> doc.weightBrush = wb.copy(op = op) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow("Weight", "Target bone weight painted by Add or Set (0% = blue none, 100% = red full).") {
            DpiPercentSlider(wb.targetWeight, { v -> doc.weightBrush = wb.copy(targetWeight = v) }, Modifier.weight(1f))
        }
        TippedFieldRow(Ditto3dStrings.brushRadius(), "World-space influence radius of the weight paint brush.") {
            DpiMatchedSlider(wb.radius, 0.02..2.5, { v -> doc.weightBrush = wb.copy(radius = v) }, Modifier.weight(1f), decimals = 3)
        }
        TippedFieldRow(Ditto3dStrings.brushStrength(), "Weight brush strength per dab.") {
            DpiPercentSlider(wb.strength, { v -> doc.weightBrush = wb.copy(strength = v) }, Modifier.weight(1f), 0.05..1.0)
        }
        TippedFieldRow("Auto-Normalize", "Keep total bone weights per vertex equal to 100% while painting.") {
            Checkbox(wb.autoNormalize, onChange = { on -> doc.weightBrush = wb.copy(autoNormalize = on) })
        }
        TippedFieldRow("X-Mirror", "Mirror weight strokes across the X axis simultaneously.") {
            Checkbox(wb.xMirror, onChange = { on -> doc.weightBrush = wb.copy(xMirror = on) })
        }
    }
}
