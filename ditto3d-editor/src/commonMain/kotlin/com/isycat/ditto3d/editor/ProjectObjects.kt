package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SavedBone
import com.isycat.ditto3d.core.SavedObject
import com.isycat.ditto3d.core.SavedSkeleton
import com.isycat.ditto3d.core.SceneFileContents
import com.isycat.ditto3d.core.SceneFileSkeleton
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/** The objects of the outliner in its order. */
internal fun SceneEditorDocument.savedObjects(contents: ProjectContents): List<SavedObject> {
    val objects = state.order.mapNotNull { state.objectById(it) }
    val places = objects.withIndex().associate { (place, info) -> info.id to place }
    val meshes = contents.meshes.withIndex().associate { (ordinal, id) -> id to ordinal }
    return objects.map { info ->
        SavedObject(
            name = info.name,
            kind = info.kind,
            mesh = meshes[info.id],
            parent = places[info.parentId],
            visible = info.visible,
            locked = info.locked,
            collapsed = info.collapsed,
            location = info.location,
            rotationDeg = info.rotationDeg,
            scale = info.scale,
            bounds = info.bounds,
            construction = info.construction,
            target = places[info.targetGroupId],
            detached = info.detached,
            skeleton = contents.skeletons.indexOf(info.id).takeIf { it >= 0 }?.let { SavedSkeleton(it, savedBones(info.id)) },
            looks = info.looks,
            look = info.look,
        )
    }
}

private fun SceneEditorDocument.savedBones(skeleton: Long): List<SavedBone> = bonesBySkeletonId[skeleton].orEmpty().map { bone ->
    val pose = bonePoses.of(skeleton, bone.id)
    SavedBone(
        id = bone.id,
        name = bone.name,
        parent = bone.parentId,
        head = bone.head,
        tail = bone.tail,
        pose = Vec3(pose.pitchDeg, pose.yawDeg, pose.rollDeg),
        restRoll = pose.restRollDeg,
    )
}

/** The objects of a project that was read into the kernel, in the order of its outliner. */
internal suspend fun SceneEditorDocument.restoredObjects(saved: List<SavedObject>, contents: SceneFileContents): List<SceneObjectInfo> {
    // The places of the objects in the file, with the ids that they have now.
    val ids = saved.withIndex().mapNotNull { (place, info) ->
        val id = if (info.kind == SceneObjectKind.Mesh) contents.meshes.getOrNull(info.mesh ?: -1)?.id else virtualIds.next(state)
        id?.let { place to it }
    }.toMap()
    val objects = ids.map { (place, id) -> restoredObject(saved[place], id, ids) }
    for ((place, id) in ids) {
        val skeleton = saved[place].skeleton ?: continue
        val read = contents.skeletons.getOrNull(skeleton.ordinal) ?: continue
        skeletons.adopt(id, read.handle)
        showBones(id, skeleton.bones, read)
    }
    // Only meshes that were deleted, but that something still uses, are in the file without an object.
    val meshes = objects.mapTo(HashSet()) { it.id }
    for (mesh in contents.meshes) if (mesh.id !in meshes) primitives.setVisible(mesh.id, false)
    val named = saved.mapNotNullTo(HashSet()) { it.skeleton?.ordinal }
    val others = contents.skeletons.filterIndexed { ordinal, _ -> ordinal !in named }
    return objects + skeletonObjects(others, objects)
}

private suspend fun SceneEditorDocument.restoredObject(info: SavedObject, id: Long, ids: Map<Int, Long>): SceneObjectInfo {
    val now = if (info.kind == SceneObjectKind.Mesh) {
        primitives.objectInfo(id, info.name)
    } else {
        SceneObjectInfo(id, info.name, info.kind, location = info.location, bounds = info.bounds)
    }
    return now.copy(
        parentId = ids[info.parent],
        visible = info.visible,
        locked = info.locked,
        collapsed = info.collapsed,
        rotationDeg = info.rotationDeg,
        scale = info.scale,
        construction = info.construction,
        targetGroupId = ids[info.target],
        detached = info.detached,
        looks = info.looks,
        look = info.look,
    )
}

/** The objects of a project from before December 2026, which has only meshes and at most one skeleton. */
internal suspend fun SceneEditorDocument.objectsOfOldProject(name: String, contents: SceneFileContents): List<SceneObjectInfo> {
    val meshes = contents.meshes.mapIndexed { index, mesh ->
        primitives.objectInfo(mesh.id, mesh.name.ifBlank { "$name ${index + 1}" }).copy(visible = mesh.visible)
    }
    return meshes + skeletonObjects(contents.skeletons, meshes)
}

/** Objects for skeletons that the file has none for. */
internal suspend fun SceneEditorDocument.skeletonObjects(
    read: List<SceneFileSkeleton>,
    objects: List<SceneObjectInfo>,
    target: SceneObjectInfo? = objects.singleOrNull { it.isMesh },
): List<SceneObjectInfo> {
    val before = (state.objectsById.values + objects).count { it.kind == SceneObjectKind.Skeleton }
    return read.mapIndexed { index, skeleton ->
        val id = virtualIds.next(state)
        skeletons.adopt(id, skeleton.handle)
        showBones(id, emptyList(), skeleton)
        skeletonInfo(id, Labels.objectSkeleton(before + index + 1), target)
    }
}

/** Shows the bones of a skeleton that the kernel has. Without [saved] ones, those that have a name are shown. */
private suspend fun SceneEditorDocument.showBones(id: Long, saved: List<SavedBone>, read: SceneFileSkeleton) {
    clips.load(id)
    val bones = saved.map { SkeletonBoneItem(it.id, it.name, it.parent, it.head, it.tail) }.ifEmpty {
        skeletons.worldBones(id).mapIndexed { index, (head, tail) ->
            SkeletonBoneItem(index, read.bones[index].name, read.bones[index].parent, head, tail)
        }.filter { it.name.isNotBlank() }
    }
    val shown = bones.mapTo(HashSet()) { it.id }
    bonePoses.setDeleted(id, read.bones.indices.toSet() - shown)
    for (bone in saved) {
        bonePoses.byBone[id to bone.id] = BonePoseState(bone.pose.x, bone.pose.y, bone.pose.z, bone.restRoll)
    }
    bonesBySkeletonId = bonesBySkeletonId + (id to bones)
}
