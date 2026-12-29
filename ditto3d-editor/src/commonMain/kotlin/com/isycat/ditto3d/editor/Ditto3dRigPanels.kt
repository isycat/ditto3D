package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.AxisField
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Part
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.Icons

private const val HALF_TURN = 180.0

/** The skeleton in work, then its active bone: its weights while they are painted, else its rest and pose. The shapes of its mesh follow. */
internal fun rigPanels(doc: Ditto3dDocument): List<PanelSpec> {
    val bones = doc.skeletonBones
    val boneIndex = doc.selectedBoneIndex.coerceIn(0, bones.lastIndex.coerceAtLeast(0))
    val bone = bones.getOrNull(boneIndex)
    val painting = doc.rigSubMode == RigSubMode.WeightPaint
    val resting = bone?.takeIf { !painting }
    return listOfNotNull(
        bonesPanel(doc),
        workspacePanel(PanelKey.Skeleton, Ditto3dStrings.rigSectionSkeleton(), Icons.Animation) { SkeletonRows(doc, boneIndex) },
        bone?.takeIf { painting }?.let { weightBrushPanel(doc, it, boneIndex) },
        resting?.let {
            workspacePanel(PanelKey.Bone, Ditto3dStrings.rigBoneSection(), Ditto3dActionIcons.bone) { BoneRows(doc, it, boneIndex) }
        },
        resting?.let { workspacePanel(PanelKey.Pose, Ditto3dStrings.rigPoseSection(), Icons.Rotate) { PoseRows(doc, it) } },
        doc.shapeKeyMesh()?.let { shapeKeysPanel(doc, it) },
    )
}

@Composable
private fun SkeletonRows(doc: Ditto3dDocument, boneIndex: Int) {
    val skeleton = Ditto3dHierarchyOps.activeSkeletonId(doc)?.let { doc.state.objectById(it) }
    val objects = doc.state.order.mapNotNull { doc.state.objectById(it) }
    PropertyRow(Ditto3dStrings.rigModeLabel(), tip = Ditto3dStrings.rigModeTip()) {
        SegmentedChoice(
            choices = RigSubMode.entries.map { Choice(it, it.localizedLabel()) },
            chosen = doc.rigSubMode,
            onChoose = { Ditto3dRigWeightOps.setSubMode(doc, it) },
            modifier = Modifier.weight(1f),
            fill = true,
        )
    }
    val skeletonName = Ditto3dStrings.rigLabelSkeleton()
    PropertyRow(skeletonName) {
        SelectField(
            options = objects.filter { it.kind == SceneObjectKind.Skeleton }.map { Option(it.id, it.name) },
            chosen = skeleton?.id,
            onChoose = { chooseSkeleton(doc, it) },
            name = skeletonName,
            modifier = Modifier.weight(1f),
            placeholder = Ditto3dStrings.rigLabelNone(),
            actions = listOf(MenuItem(Ditto3dStrings.rigNewSkeleton(), Icons.Plus) { Ditto3dHierarchyOps.addSkeletonObject(doc) }),
        )
    }
    if (skeleton != null) {
        AttachToRow(doc, skeleton, objects)
        PropertyRow(Ditto3dStrings.rigLabelBoundMeshes()) {
            ReadValue("${Ditto3dHierarchyOps.boundMeshIds(doc, skeleton.id).size}", Modifier.weight(1f))
        }
    }
    PropertyRow(Ditto3dStrings.rigBoneCount()) {
        ReadValue("${doc.skeletonBones.size}", Modifier.weight(1f))
        IconButton(Icons.Plus, Ditto3dStrings.skelAddBone(), { Ditto3dRigWeightOps.addChildBone(doc) })
    }
    if (doc.skeletonBones.isNotEmpty()) ActiveBoneRow(doc, boneIndex)
}

/** Stands for no object among the ids of those that a skeleton can be attached to. */
private const val NOTHING = Long.MIN_VALUE

private fun chooseSkeleton(doc: Ditto3dDocument, id: Long) {
    if (id == Ditto3dHierarchyOps.activeSkeletonId(doc)) return
    doc.selectObject(id)
    Ditto3dRigWeightOps.selectBone(doc, 0)
}

@Composable
private fun AttachToRow(doc: Ditto3dDocument, skeleton: SceneObjectInfo, objects: List<SceneObjectInfo>) {
    val name = Ditto3dStrings.rigLabelAttachTo()
    val targets = objects.filter { it.kind == SceneObjectKind.Group || it.isMesh }
    PropertyRow(name) {
        SelectField<Long?>(
            options = listOf(
                Option<Long?>(NOTHING, Ditto3dStrings.objectNone()),
                Option<Long?>(null, Ditto3dStrings.rigLabelActiveMesh()),
            ) + targets.map { Option(it.id, it.name) },
            chosen = if (skeleton.detached) NOTHING else skeleton.targetGroupId?.takeIf { id -> targets.any { it.id == id } },
            onChoose = {
                if (it == NOTHING) {
                    doc.detachSkeletons(listOf(skeleton.id))
                } else {
                    Ditto3dHierarchyOps.attachSkeletonTarget(doc, skeleton.id, it)
                }
            },
            name = name,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun ActiveBoneRow(doc: Ditto3dDocument, boneIndex: Int) {
    val bones = doc.skeletonBones
    val name = Ditto3dStrings.rigLabelActiveBone()
    PropertyRow(name) {
        SelectField(
            options = bones.mapIndexed { index, bone -> Option(index, "${bone.name} (${index + 1}/${bones.size})") },
            chosen = boneIndex,
            onChoose = { Ditto3dRigWeightOps.selectBone(doc, it) },
            name = name,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun BoneRows(doc: Ditto3dDocument, bone: SkeletonBoneItem, boneIndex: Int) {
    val roll = doc.bonePoses.of(Ditto3dHierarchyOps.activeSkeletonId(doc), bone.id).restRollDeg
    val length = doc.sceneLength()
    val boneName = Ditto3dStrings.inspectorFieldName()
    PropertyRow(boneName, tip = Ditto3dStrings.rigBoneNameTip()) {
        Field(bone.name, { Ditto3dRigBoneOps.renameBone(doc, boneIndex, it) }, boneName, Modifier.weight(1f))
    }
    BoneEndRow(Ditto3dStrings.rigBoneHead(), bone.head, length) { head ->
        Ditto3dRigBoneOps.updateBoneRest(doc, boneIndex, head, bone.tail, roll)
    }
    BoneEndRow(Ditto3dStrings.rigBoneTail(), bone.tail, length) { tail ->
        Ditto3dRigBoneOps.updateBoneRest(doc, boneIndex, bone.head, tail, roll)
    }
    AngleRow(Ditto3dStrings.rigBoneRoll(), roll) { Ditto3dRigBoneOps.updateBoneRest(doc, boneIndex, bone.head, bone.tail, it) }
    PropertyRow(Ditto3dStrings.rigBoneLength()) {
        val shown = length.shown((bone.tail - bone.head).length())
        ReadValue(NumberFormatter.decimal(shown, length.decimals), Modifier.weight(1f), length.measure.symbol)
        IconButton(Icons.Raise, Ditto3dStrings.rigBarAddChildBone(), { Ditto3dRigWeightOps.addChildBone(doc, boneIndex) })
    }
}

/** Where one end of a bone stands in the scene. */
@Composable
private fun BoneEndRow(name: String, at: Vec3, length: SceneLength, onMove: (Vec3) -> Unit) {
    fun part(metres: Float, moved: (Float) -> Vec3): Part {
        val move = { shown: Double -> onMove(moved(length.kept(shown))) }
        return Part(length.shown(metres), move, move)
    }
    AxisField(
        name = name,
        x = part(at.x) { at.copy(x = it) },
        y = part(at.y) { at.copy(y = it) },
        z = part(at.z) { at.copy(z = it) },
        unit = length.measure,
        step = length.step,
        decimals = length.decimals,
    )
}

@Composable
private fun PoseRows(doc: Ditto3dDocument, bone: SkeletonBoneItem) {
    val pose = doc.bonePoses.of(Ditto3dHierarchyOps.activeSkeletonId(doc), bone.id)
    fun turn(pitch: Float = pose.pitchDeg, yaw: Float = pose.yawDeg, roll: Float = pose.rollDeg) =
        Ditto3dRound3Actions.poseBoneEuler(doc, bone.id, pitch, yaw, roll)
    AngleRow(Ditto3dStrings.rigPosePitch(), pose.pitchDeg) { turn(pitch = it) }
    AngleRow(Ditto3dStrings.rigPoseYaw(), pose.yawDeg) { turn(yaw = it) }
    AngleRow(Ditto3dStrings.rigPoseRoll(), pose.rollDeg) { turn(roll = it) }
}

@Composable
private fun AngleRow(name: String, degrees: Float, onTurn: (Float) -> Unit) {
    PropertyRow(name) {
        NumberField(
            value = degrees.toDouble(),
            onSet = { onTurn(it.toFloat()) },
            name = name,
            modifier = Modifier.weight(1f),
            unit = Measure.Degrees,
            onLive = { onTurn(it.toFloat()) },
            limits = Limits(-HALF_TURN, HALF_TURN),
            decimals = 1,
        )
    }
}
