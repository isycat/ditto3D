package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoNumberField
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.ditto3d.viewport.trackFocusedInput
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.FieldRow
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.TextInput

private val WEIGHT_PRESETS = listOf(
    0.0f to "0%",
    0.25f to "25%",
    0.5f to "50%",
    0.75f to "75%",
    1.0f to "100%",
)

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
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
    val hasBone = doc.skeletonBones.isNotEmpty()
    val hasBoundMesh = Ditto3dHierarchyOps.boundMeshIds(doc, skelId).isNotEmpty()
    val isWeight = doc.rigSubMode == RigSubMode.WeightPaint
    FloatingActionBarRow(modifier = modifier) {
        BarIcon(Icons.Animation, Ditto3dStrings.rigBarSkeletonPose(), selected = !isWeight) {
            Ditto3dRigWeightOps.setSubMode(doc, RigSubMode.Skeleton)
        }
        BarIcon(Icons.Paint, Ditto3dStrings.rigBarWeightPaint(), selected = isWeight, enabled = hasBone) {
            Ditto3dRigWeightOps.setSubMode(doc, RigSubMode.WeightPaint)
        }
        BarDivider()
        BarIcon(Icons.Plus, Ditto3dStrings.skelAddBone()) { doc.studio.addSkeletonBone() }
        BarIcon(Icons.Raise, Ditto3dStrings.rigBarAddChildBone(), enabled = hasBone) {
            Ditto3dRigWeightOps.addChildBone(doc)
        }
        BarIcon(Ditto3dActionIcons.subdivide, Ditto3dStrings.rigSubdivideBone(), enabled = hasBone) {
            Ditto3dMeshDispatcher.runRigMenuAction(doc, "subdiv-bone")
        }
        BarIcon(Ditto3dActionIcons.symmetry, Ditto3dStrings.rigSymmetrize(), enabled = hasBone) {
            Ditto3dMeshDispatcher.runRigMenuAction(doc, "sym-x")
        }
        BarIcon(Icons.Rotate, Ditto3dStrings.rigRecalcRoll(), enabled = hasBone) {
            Ditto3dMeshDispatcher.runRigMenuAction(doc, "recalc-roll")
        }
        BarDivider()
        BarIcon(Icons.Link, Ditto3dStrings.skelBindWeights(), enabled = hasBoundMesh && hasBone) {
            doc.studio.bindSkinWeights()
        }
        BarIcon(Icons.Layers, Ditto3dStrings.rigEnvWeights(), enabled = hasBoundMesh && hasBone) {
            Ditto3dMeshDispatcher.runRigMenuAction(doc, "env-weights")
        }
        BarIcon(Icons.Orbit, Ditto3dStrings.rigPoseReset(), enabled = hasBone) {
            Ditto3dRigBoneOps.resetPose(doc)
        }
        BarDivider()
        BarIcon(Icons.Smooth, Ditto3dStrings.rigSmoothWeights(), enabled = hasBoundMesh && hasBone) {
            Ditto3dRigWeightOps.runWeightTool(doc, "smooth")
        }
        BarIcon(Icons.Filter, Ditto3dStrings.rigNormWeights(), enabled = hasBoundMesh) {
            Ditto3dRigWeightOps.runWeightTool(doc, "normalize")
        }
        BarIcon(Icons.Tools, Ditto3dStrings.rigLimitWeights(), enabled = hasBoundMesh) {
            Ditto3dRigWeightOps.runWeightTool(doc, "limit4")
        }
    }
}

@Composable
internal fun RigInspectorSections(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val bones = doc.skeletonBones
    val safeIdx = if (bones.isNotEmpty()) doc.selectedBoneIndex.coerceIn(0, bones.lastIndex) else 0
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
    val skelObj = skelId?.let { doc.state.objectById(it) }
    val bindTargets = doc.state.order.mapNotNull { doc.state.objectById(it) }
        .filter { it.kind == SceneObjectKind.Group || it.isMesh }
    val boundCount = Ditto3dHierarchyOps.boundMeshIds(doc, skelId).size

    InspectorSection(title = Ditto3dStrings.rigSectionSkeleton(), icon = Icons.Animation) {
        TippedFieldRow(Ditto3dStrings.rigModeLabel(), Ditto3dStrings.rigModeTip()) {
            DittoPillSegmented(
                selected = doc.rigSubMode,
                options = RigSubMode.entries,
                label = { it.localizedLabel() },
                onSelect = { mode -> Ditto3dRigWeightOps.setSubMode(doc, mode) },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.rigLabelSkeleton()) {
            Label(skelObj?.name ?: Ditto3dStrings.rigLabelNone(), color = colors.text, modifier = Modifier.weight(1f))
            Button(Ditto3dStrings.rigBtnNew()) { Ditto3dHierarchyOps.addSkeletonObject(doc) }
        }
        if (skelId != null && skelObj != null) {
            val targetOptions: List<Long?> = listOf(null) + bindTargets.map { it.id }
            FieldRow(Ditto3dStrings.rigLabelAttachTo()) {
                DittoDropdown(
                    selected = skelObj.targetGroupId?.takeIf { id -> bindTargets.any { it.id == id } },
                    options = targetOptions,
                    label = { tid -> tid?.let { doc.state.objectById(it)?.name } ?: Ditto3dStrings.rigLabelActiveMesh() },
                    onSelect = { tid -> Ditto3dHierarchyOps.attachSkeletonTarget(doc, skelId, tid) },
                    modifier = Modifier.weight(1f),
                )
            }
            FieldRow(Ditto3dStrings.rigLabelBoundMeshes()) {
                Label("$boundCount", color = colors.textSecondary, modifier = Modifier.weight(1f))
            }
        }
        FieldRow(Ditto3dStrings.rigBoneCount()) {
            Label("${bones.size}", color = colors.text, modifier = Modifier.weight(1f))
            Button(Ditto3dStrings.rigBtnAddBone()) { Ditto3dRigWeightOps.addChildBone(doc) }
        }
        if (bones.isNotEmpty()) {
            FieldRow(Ditto3dStrings.rigLabelActiveBone()) {
                Button("<") { Ditto3dRigBoneOps.stepSelectedBone(doc, -1) }
                DittoDropdown(
                    selected = safeIdx,
                    options = bones.indices.toList(),
                    label = { "${bones[it].name} (${it + 1}/${bones.size})" },
                    onSelect = { next -> Ditto3dRigWeightOps.selectBone(doc, next) },
                    modifier = Modifier.weight(1f),
                )
                Button(">") { Ditto3dRigBoneOps.stepSelectedBone(doc, 1) }
            }
        }
        Spacer(Modifier.height(2.dp))
    }
    if (doc.rigSubMode == RigSubMode.WeightPaint && bones.isNotEmpty()) {
        RigWeightPaintInspectorSection(doc, bones[safeIdx], safeIdx, bones.size)
    } else if (bones.isNotEmpty()) {
        RigBonePropertiesAndPoseSections(doc, skelId, bones[safeIdx], safeIdx)
    }
    RigGameAssetSection(doc)
}

@Composable
private fun RigBonePropertiesAndPoseSections(doc: Ditto3dDocument, skelId: Long?, bone: SkeletonBoneItem, boneIndex: Int) {
    val colors = LocalColors.current
    val pose = Ditto3dRigBoneOps.boneState(skelId, bone.id)
    val boneLen = (bone.tail - bone.head).length()
    InspectorSection(title = "Bone Properties", icon = Icons.Tools) {
        TippedFieldRow(
            Ditto3dStrings.inspectorFieldName(),
            "Bone name (use .L / .R suffix for X-Symmetrize and X-Mirror weight paint).",
        ) {
            TextInput(
                value = bone.name,
                onCommit = { next -> Ditto3dRigBoneOps.renameBone(doc, boneIndex, next) },
                selectOnFocus = true,
                modifier = Modifier.weight(1f).trackFocusedInput(),
            )
        }
        TippedFieldRow("Head", "Bone head position in world space (X, Y, Z).") {
            BoneVec3Row(bone.head, Modifier.weight(1f)) { nextHead ->
                Ditto3dRigBoneOps.updateBoneRest(doc, boneIndex, nextHead, bone.tail, pose.restRollDeg)
            }
        }
        TippedFieldRow("Tail", "Bone tail position in world space (X, Y, Z).") {
            BoneVec3Row(bone.tail, Modifier.weight(1f)) { nextTail ->
                Ditto3dRigBoneOps.updateBoneRest(doc, boneIndex, bone.head, nextTail, pose.restRollDeg)
            }
        }
        FieldRow("Roll") {
            DpiMatchedSlider(pose.restRollDeg, -180.0..180.0, { v ->
                Ditto3dRigBoneOps.updateBoneRest(doc, boneIndex, bone.head, bone.tail, v)
            }, Modifier.weight(1f), decimals = 0, suffix = "°")
        }
        FieldRow("Length") {
            Label(NumberFormatter.decimal(boneLen.toDouble(), 3), color = colors.textSecondary, modifier = Modifier.weight(1f))
            Button(Ditto3dStrings.rigBarAddChildBone()) { Ditto3dRigWeightOps.addChildBone(doc, boneIndex) }
        }
    }
    InspectorSection(title = Ditto3dStrings.rigPoseSection(), icon = Icons.Rotate) {
        Label("Click bone in 3D to select · Drag bone to pose", color = colors.textSecondary)
        FieldRow(Ditto3dStrings.rigPosePitch()) {
            DpiMatchedSlider(pose.pitchDeg, -180.0..180.0, { v ->
                Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, v, pose.yawDeg, pose.rollDeg)
            }, Modifier.weight(1f), decimals = 0, suffix = "°")
        }
        FieldRow(Ditto3dStrings.rigPoseYaw()) {
            DpiMatchedSlider(pose.yawDeg, -180.0..180.0, { v ->
                Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, pose.pitchDeg, v, pose.rollDeg)
            }, Modifier.weight(1f), decimals = 0, suffix = "°")
        }
        FieldRow(Ditto3dStrings.rigPoseRoll()) {
            DpiMatchedSlider(pose.rollDeg, -180.0..180.0, { v ->
                Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, pose.pitchDeg, pose.yawDeg, v)
            }, Modifier.weight(1f), decimals = 0, suffix = "°")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(Ditto3dStrings.rigPoseReset(), modifier = Modifier.weight(1f)) {
                Ditto3dRigBoneOps.resetPose(doc, boneIndex)
            }
            Button("Reset All", modifier = Modifier.weight(1f)) {
                Ditto3dRigBoneOps.resetPose(doc)
            }
            Button("Apply Pose", modifier = Modifier.weight(1f)) {
                Ditto3dRigBoneOps.applyPose(doc)
            }
        }
    }
}

@Composable
private fun BoneVec3Row(value: Vec3, modifier: Modifier, onChange: (Vec3) -> Unit) {
    val colors = LocalColors.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DittoNumberField(
            value = value.x,
            onChange = { onChange(value.copy(x = it)) },
            step = 0.05f,
            decimals = 2,
            accent = colors.axisX,
            modifier = Modifier.weight(1f),
        )
        DittoNumberField(
            value = value.y,
            onChange = { onChange(value.copy(y = it)) },
            step = 0.05f,
            decimals = 2,
            accent = colors.axisY,
            modifier = Modifier.weight(1f),
        )
        DittoNumberField(
            value = value.z,
            onChange = { onChange(value.copy(z = it)) },
            step = 0.05f,
            decimals = 2,
            accent = colors.axisZ,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RigWeightPaintInspectorSection(doc: Ditto3dDocument, activeBone: SkeletonBoneItem, boneIndex: Int, boneCount: Int) {
    val colors = LocalColors.current
    val wb = doc.weightBrush
    val mirrorBone = Ditto3dRigBoneOps.findMirrorBone(doc.skeletonBones, boneIndex)
    val baseTitle = if (wb.xMirror && mirrorBone != null) "${activeBone.name} ↔ ${mirrorBone.name}" else activeBone.name
    val boneStatus = "$baseTitle (${boneIndex + 1}/$boneCount)"

    InspectorSection(title = Ditto3dStrings.weightSectionBrush(), icon = Icons.Paint) {
        FieldRow(Ditto3dStrings.rigLabelActiveBone()) {
            Button("<") { Ditto3dRigBoneOps.stepSelectedBone(doc, -1) }
            Label(boneStatus, color = colors.accent, modifier = Modifier.weight(1f))
            Button(">") { Ditto3dRigBoneOps.stepSelectedBone(doc, 1) }
        }
        Label("Shift+Click bone in 3D to switch · Ctrl: subtract", color = colors.textSecondary)
        TippedFieldRow(Ditto3dStrings.weightLabelOp(), Ditto3dStrings.weightOpTip()) {
            DittoPillSegmented(
                selected = wb.op,
                options = WeightBrushOp.entries,
                label = { if (it == WeightBrushOp.Set) "Mix" else it.localizedLabel() },
                onSelect = { op -> doc.weightBrush = wb.copy(op = op) },
                modifier = Modifier.weight(1f),
            )
        }
        TippedFieldRow(Ditto3dStrings.weightLabelWeight(), Ditto3dStrings.weightWeightTip()) {
            DpiPercentSlider(wb.targetWeight, { v -> doc.weightBrush = wb.copy(targetWeight = v) }, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for ((value, label) in WEIGHT_PRESETS) {
                Button(label, modifier = Modifier.weight(1f)) {
                    doc.weightBrush = wb.copy(targetWeight = value)
                }
            }
        }
        TippedFieldRow(Ditto3dStrings.brushRadius(), Ditto3dStrings.weightRadiusTip()) {
            DpiMatchedSlider(wb.radius, 0.02..2.5, { v -> doc.weightBrush = wb.copy(radius = v) }, Modifier.weight(1f), decimals = 3)
        }
        TippedFieldRow(Ditto3dStrings.brushStrength(), Ditto3dStrings.weightStrengthTip()) {
            DpiPercentSlider(wb.strength, { v -> doc.weightBrush = wb.copy(strength = v) }, Modifier.weight(1f), 0.05..1.0)
        }
        TippedFieldRow(Ditto3dStrings.weightLabelAutoNormalize(), Ditto3dStrings.weightAutoNormalizeTip()) {
            Checkbox(wb.autoNormalize, onChange = { on -> doc.weightBrush = wb.copy(autoNormalize = on) })
        }
        TippedFieldRow(Ditto3dStrings.weightLabelXMirror(), Ditto3dStrings.weightXMirrorTip()) {
            Checkbox(wb.xMirror, onChange = { on -> doc.weightBrush = wb.copy(xMirror = on) })
        }
        Spacer(Modifier.height(4.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(Ditto3dStrings.meshNormalizeAll(), modifier = Modifier.weight(1f)) {
                    Ditto3dRigWeightOps.runWeightTool(doc, "normalize")
                }
                Button(Ditto3dStrings.rigSmoothWeights(), modifier = Modifier.weight(1f)) {
                    Ditto3dRigWeightOps.runWeightTool(doc, "smooth")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button("Limit 4", modifier = Modifier.weight(1f)) {
                    Ditto3dRigWeightOps.runWeightTool(doc, "limit4")
                }
                Button("Clear Weights", modifier = Modifier.weight(1f)) {
                    Ditto3dRigWeightOps.runWeightTool(doc, "clear")
                }
            }
        }
    }
}
