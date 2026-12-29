package com.isycat.ditto3d.core

/**
 * Resolves every mesh deformed by [skeletonId]:
 * 1. If the skeleton is explicitly attached to a `targetGroupId`, all meshes in that group/subtree.
 * 2. Otherwise, any meshes parented directly under the skeleton or sharing its parent Group.
 * 3. Otherwise, the selected meshes.
 */
fun SceneDocumentState.skeletonBoundMeshIds(skeletonId: Long): List<Long> {
    if (skeletonId !in objectsById) return emptyList()
    return skeletonOwnMeshIds(skeletonId) ?: selectedIds.filter { objectsById[it]?.kind == SceneObjectKind.Mesh }
}

/** The meshes that [skeletonId] holds whatever is selected, or null where it is attached to nothing and in no group. */
private fun SceneDocumentState.skeletonOwnMeshIds(skeletonId: Long): List<Long>? {
    val skel = objectsById[skeletonId] ?: return null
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
    if (skeletonOwnMeshIds(skeletonId).isNullOrEmpty()) withUpdatedObject(skeletonId) { it.copy(targetGroupId = meshId) } else this
