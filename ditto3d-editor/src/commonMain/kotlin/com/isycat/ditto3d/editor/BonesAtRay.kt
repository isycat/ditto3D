package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.isEffectivelyVisible

/** The bone of the active skeleton that a click takes, or -1. */
internal fun findBoneAtRay(doc: Ditto3dDocument, normX: Float, normY: Float): Int {
    if (doc.state.bonesShare() == 0f) return -1
    val bones = doc.skeletonBones
    if (bones.isEmpty()) return -1
    val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
    var bestIdx = -1
    var bestScore = 1f
    for ((idx, bone) in bones.withIndex()) {
        val score = Ditto3dRigWeightOps.missedBy(ray, bone)
        if (score < bestScore) {
            bestScore = score
            bestIdx = idx
        }
    }
    return bestIdx
}

/** How far along [ray] a bone is passed. */
private fun depthOf(ray: Ray3, bone: SkeletonBoneItem): Float =
    Ditto3dRigWeightOps.rayToSegmentHit(ray.origin, ray.direction, bone.head, bone.tail).second

/** All bones that a click along the ray could take: the one that it does take, then the others, front to back. */
internal fun bonesAtRay(doc: Ditto3dDocument, normX: Float, normY: Float): List<Int> {
    val first = findBoneAtRay(doc, normX, normY)
    if (first < 0) return emptyList()
    val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
    val bones = doc.skeletonBones
    val others = bones.indices.filter { it != first && Ditto3dRigWeightOps.missedBy(ray, bones[it]) < 1f }
    return listOf(first) + others.sortedBy { depthOf(ray, bones[it]) }
}

/** Chooses a bone of the active skeleton. False if it is gone. */
internal fun chooseBone(doc: Ditto3dDocument, boneId: Int): Boolean {
    val index = doc.skeletonBones.indexOfFirst { it.id == boneId }
    val bone = doc.skeletonBones.getOrNull(index) ?: return false
    Ditto3dRigWeightOps.selectBone(doc, index)
    val label = if (doc.rigSubMode == RigSubMode.WeightPaint) "Weight paint: ${bone.name}" else "Selected ${bone.name}"
    doc.announce(label)
    return true
}

/** A skeleton that is seen at a ray, by the bone that the ray passes closest: how far it misses it, and how far away that is. */
internal class SkeletonOnRay(val id: Long, val missed: Float, val depth: Float)

/** All skeletons that a click along [ray] could take in Edit mode. */
internal fun SceneEditorDocument.skeletonsAtRay(ray: Ray3): List<SkeletonOnRay> {
    val inEdit = state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.MeshEdit
    if (!inEdit || state.bonesShare() == 0f) return emptyList()
    return bonesBySkeletonId.filterKeys(state::isEffectivelyVisible).mapNotNull { (id, bones) ->
        val bone = bones.minByOrNull { Ditto3dRigWeightOps.missedBy(ray, it) } ?: return@mapNotNull null
        SkeletonOnRay(id, Ditto3dRigWeightOps.missedBy(ray, bone), depthOf(ray, bone))
    }.filter { it.missed < SKELETON_PICK }
}
