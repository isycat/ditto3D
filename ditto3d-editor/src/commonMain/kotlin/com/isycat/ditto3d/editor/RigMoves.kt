package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.movedTogether
import com.isycat.ditto3d.core.skeletonsHolding
import com.isycat.ditto3d.i18n.Ditto3dStrings

private const val LEAST_SCALE = 0.01f

internal typealias BonesBySkeleton = Map<Long, List<SkeletonBoneItem>>

/** Objects that move as one: skeletons and the meshes that they hold, or one object by itself. */
internal class Rig(val meshes: List<Long>, val skeletons: List<Long>) {
    val all: List<Long> get() = meshes + skeletons
}

/** What moves when [id] is moved. */
internal fun SceneEditorDocument.rigOf(id: Long): Rig {
    val (skeletons, others) = state.movedTogether(id).partition { state.objectById(it)?.kind == SceneObjectKind.Skeleton }
    return Rig(others.filter { state.objectById(it)?.isMesh == true }, skeletons)
}

/** Whether an object can be moved, turned and scaled. */
internal val SceneObjectInfo.isMovable: Boolean get() = isMesh || kind == SceneObjectKind.Skeleton

/** The box around an object. That of a skeleton is around its [bones] as they are posed. */
internal fun SceneObjectInfo.boundsWith(bones: BonesBySkeleton): BoundingBox {
    val ends = bones[id].orEmpty().flatMap { listOf(it.head, it.tail) }
    if (kind != SceneObjectKind.Skeleton || ends.isEmpty()) return bounds
    return BoundingBox(
        Vec3(ends.minOf { it.x }, ends.minOf { it.y }, ends.minOf { it.z }),
        Vec3(ends.maxOf { it.x }, ends.maxOf { it.y }, ends.maxOf { it.z }),
    )
}

/** Moves all of a rig, as part of an edit of its meshes. */
internal suspend fun SceneEditorDocument.moveRig(rig: Rig, matrices: List<FloatArray>, label: String? = null) {
    for (matrix in matrices) {
        for (id in rig.meshes) primitives.transformWholeMesh(id, matrix)
        takeBonesAlong(rig, matrix)
    }
    for (id in rig.skeletons) showMovedBones(id)
    for (id in rig.meshes) refreshGeometryAfterEdit(id, label)
}

/** Moves the skeletons of a rig after its meshes. Their bones are shown there with [showMovedBones]. */
internal suspend fun SceneEditorDocument.takeBonesAlong(rig: Rig, matrix: FloatArray) {
    if (rig.skeletons.isEmpty()) return
    for (id in rig.meshes) skeletons.transformSkin(id, matrix)
    for (id in rig.skeletons) {
        skeletons.transform(id, matrix)
        state = state.withUpdatedObject(id) {
            val way = it.location.movedBy(matrix) - it.location
            it.copy(location = it.location + way, bounds = BoundingBox(it.bounds.min + way, it.bounds.max + way))
        }
    }
}

/** Notes for all of a rig that it was turned and scaled further. */
internal fun SceneEditorDocument.noteTurnAndScale(rig: Rig, turnedBy: Vec3, scaledBy: Vec3) {
    for (id in rig.all) {
        state = state.withUpdatedObject(id) {
            it.copy(
                rotationDeg = it.rotationDeg + turnedBy,
                scale = Vec3(
                    (it.scale.x * scaledBy.x).coerceAtLeast(LEAST_SCALE),
                    (it.scale.y * scaledBy.y).coerceAtLeast(LEAST_SCALE),
                    (it.scale.z * scaledBy.z).coerceAtLeast(LEAST_SCALE),
                ),
            )
        }
    }
}

/** The skeletons that are attached to any of [ids], or that are among them and attached to something. */
internal fun SceneEditorDocument.attachedSkeletons(ids: Collection<Long>): Set<Long> =
    ids.flatMapTo(LinkedHashSet()) { state.skeletonsHolding(it) }

/** Clears the link between skeletons and their meshes. Both stay as they are, and the meshes keep their weights. */
internal fun SceneEditorDocument.detachSkeletons(skeletons: Collection<Long>) {
    val next = skeletons.fold(state) { scene, id -> scene.withUpdatedObject(id) { it.copy(targetGroupId = null, detached = true) } }
    if (next != state) Ditto3dHierarchyOps.commitVirtualState(this, Ditto3dStrings.objectDetachSkeleton(), state, next)
}
