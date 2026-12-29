package com.isycat.ditto3d.editor

import androidx.compose.runtime.mutableStateMapOf
import com.isycat.ditto3d.core.Vec3

internal data class BonePoseState(val pitchDeg: Float = 0f, val yawDeg: Float = 0f, val rollDeg: Float = 0f, val restRollDeg: Float = 0f)

/** How the bones of a scene are posed, by the ids of their skeleton and their own. */
internal class BonePoses {
    val byBone = mutableStateMapOf<Pair<Long, Int>, BonePoseState>()

    /** Deleted bones, by skeleton. The kernel keeps them, so that the others keep their numbers. */
    private val deleted = HashMap<Long, Set<Int>>()

    fun of(skeleton: Long?, bone: Int): BonePoseState = skeleton?.let { byBone[it to bone] } ?: BonePoseState()

    fun ofSkeletons(skeletons: Set<Long>): Map<Pair<Long, Int>, BonePoseState> = byBone.filterKeys { it.first in skeletons }.toMap()

    fun record(skeleton: Long, bone: Int, angles: Vec3) {
        byBone[skeleton to bone] = of(skeleton, bone).copy(pitchDeg = angles.x, yawDeg = angles.y, rollDeg = angles.z)
    }

    fun isDeleted(skeleton: Long, bone: Int): Boolean = bone in deleted[skeleton].orEmpty()

    fun delete(skeleton: Long, bone: Int) {
        deleted[skeleton] = deleted[skeleton].orEmpty() + bone
        byBone.remove(skeleton to bone)
    }

    /** Gives [to] the poses of [from], a skeleton with the same bones. */
    fun copy(from: Long, to: Long) {
        for ((key, pose) in ofSkeletons(setOf(from))) byBone[to to key.second] = pose
        deleted[from]?.let { deleted[to] = it }
    }

    fun setDeleted(skeleton: Long, bones: Set<Int>) {
        deleted[skeleton] = bones
    }
}

/** Goes from the bones and poses of one side of an undo step to those of the other. */
internal suspend fun SceneEditorDocument.restoreBones(from: SceneMark, to: SceneMark) {
    for (skeleton in from.skeletons.keys + to.skeletons.keys) {
        val position = to.skeletons[skeleton] ?: 0L
        if (from.skeletons[skeleton] != position) skeletons.seek(skeleton, position)
    }
    for (skeleton in from.bones.keys + to.bones.keys) {
        if (from.bones[skeleton] == to.bones[skeleton]) continue
        val shown = to.bones[skeleton].orEmpty().mapTo(HashSet()) { it.id }
        bonePoses.setDeleted(skeleton, skeletons.worldBones(skeleton).indices.toSet() - shown)
    }
    bonesBySkeletonId = to.bones
    selectedBoneIndex = selectedBoneIndex.coerceIn(0, skeletonBones.lastIndex.coerceAtLeast(0))
    for (key in from.poses.keys + to.poses.keys) {
        if (from.poses[key] == to.poses[key]) continue
        val pose = to.poses[key]
        if (pose == null) bonePoses.byBone.remove(key) else bonePoses.byBone[key] = pose
    }
}
