package com.isycat.ditto3d.core

/**
 * Resolves every mesh deformed by [skeletonId]:
 * 1. If the skeleton is explicitly attached to a `targetGroupId`, all meshes in that group/subtree.
 * 2. Otherwise, any meshes parented directly under the skeleton or sharing its parent Group.
 * 3. Otherwise, the selected meshes.
 *
 * One that was detached deforms none.
 */
fun SceneDocumentState.skeletonBoundMeshIds(skeletonId: Long): List<Long> {
    if (skeletonId !in objectsById) return emptyList()
    return skeletonOwnMeshIds(skeletonId) ?: selectedIds.filter { objectsById[it]?.kind == SceneObjectKind.Mesh }
}

/** The meshes that [skeletonId] holds whatever is selected, or null where it is attached to nothing and in no group. */
fun SceneDocumentState.skeletonOwnMeshIds(skeletonId: Long): List<Long>? {
    val skel = objectsById[skeletonId] ?: return null
    if (skel.detached) return emptyList()
    val explicit = skel.targetGroupId?.takeIf { it in objectsById }
    val direct = if (explicit == null) descendantMeshIds(skeletonId) else emptyList()
    val parentGroup = skel.parentId?.takeIf { objectsById[it]?.kind == SceneObjectKind.Group }
    return when {
        explicit != null -> descendantMeshIds(explicit)
        direct.isNotEmpty() -> direct
        parentGroup != null -> descendantMeshIds(parentGroup)
        else -> null
    }
}

/** The scene with [skeletonId] attached to [meshId], unless it holds meshes already. */
fun SceneDocumentState.withSkeletonHolding(skeletonId: Long, meshId: Long): SceneDocumentState =
    if (skeletonOwnMeshIds(skeletonId).isNullOrEmpty()) withUpdatedObject(skeletonId) { it.attachedTo(meshId) } else this

/** The skeleton attached to a mesh or a group, or to whatever is selected where [target] is null. */
fun SceneObjectInfo.attachedTo(target: Long?): SceneObjectInfo = copy(targetGroupId = target, detached = false)

/** The skeletons that hold [id], or a mesh in it if it is a group. A skeleton that holds something gives itself. */
fun SceneDocumentState.skeletonsHolding(id: Long): List<Long> {
    val meshes = descendantMeshIds(id).toSet()
    return objectsById.values.filter { it.kind == SceneObjectKind.Skeleton }.map { it.id }.filter { skeleton ->
        val held = skeletonOwnMeshIds(skeleton).orEmpty()
        if (skeleton == id) held.isNotEmpty() else held.any(meshes::contains)
    }
}

/**
 * What moves as one with [id], itself first: a skeleton takes along the meshes that it holds, and a mesh the skeletons that hold it.
 * Locked objects stay where they are.
 */
fun SceneDocumentState.movedTogether(id: Long): List<Long> {
    val held = objectsById.values.filter { it.kind == SceneObjectKind.Skeleton }.associate { it.id to skeletonOwnMeshIds(it.id).orEmpty() }
    val found = linkedSetOf(id)
    do {
        val before = found.size
        for ((skeleton, meshes) in held) {
            if (skeleton !in found && meshes.none(found::contains)) continue
            found += skeleton
            found += meshes
        }
    } while (found.size > before)
    return found.filter { it == id || objectsById[it]?.locked == false }
}
