package com.isycat.ditto3d.core

/**
 * Pure `commonMain` scene hierarchy tree queries & immutable mutations:
 * collapsible directory groups, cycle-safe reparenting, effective ancestor visibility,
 * and multi-mesh Skeleton-to-Group binding resolution (for multi-part characters).
 */
fun SceneDocumentState.childrenOf(parentId: Long?): List<Long> = order.filter { id ->
    val obj = objectsById[id] ?: return@filter false
    if (parentId == null) {
        obj.parentId == null || obj.parentId !in objectsById
    } else {
        obj.parentId == parentId
    }
}

fun SceneDocumentState.isEffectivelyVisible(id: Long): Boolean {
    var cur: Long? = id
    var guard = 0
    while (cur != null && guard <= order.size) {
        val obj = objectsById[cur] ?: return false
        if (!obj.visible) return false
        cur = obj.parentId?.takeIf { it in objectsById }
        guard++
    }
    return true
}

fun SceneDocumentState.buildVisibleHierarchy(query: String = ""): List<HierarchyRowEntry> {
    val trimmed = query.trim()
    val ctx = HierarchyWalkCtx(
        childMap = buildChildMap(),
        matchingIds = if (trimmed.isEmpty()) null else computeMatchingWithAncestors(trimmed),
        visited = HashSet(),
        out = ArrayList(order.size),
    )
    walkVisibleSubtree(ctx, parentId = null, depth = 0)
    return ctx.out
}

private class HierarchyWalkCtx(
    val childMap: Map<Long?, List<Long>>,
    val matchingIds: Set<Long>?,
    val visited: MutableSet<Long>,
    val out: MutableList<HierarchyRowEntry>,
)

private fun SceneDocumentState.buildChildMap(): Map<Long?, List<Long>> {
    val map = HashMap<Long?, MutableList<Long>>()
    for (id in order) {
        val obj = objectsById[id] ?: continue
        val pid = obj.parentId?.takeIf { it in objectsById && it != id }
        map.getOrPut(pid) { mutableListOf() }.add(id)
    }
    return map
}

private fun SceneDocumentState.walkVisibleSubtree(ctx: HierarchyWalkCtx, parentId: Long?, depth: Int) {
    val kids = ctx.childMap[parentId] ?: return
    for (id in kids) {
        val obj = objectsById[id]
        val matches = ctx.matchingIds == null || id in ctx.matchingIds
        if (obj != null && matches && ctx.visited.add(id)) {
            val hasChildren = !ctx.childMap[id].isNullOrEmpty()
            ctx.out.add(HierarchyRowEntry(obj, depth, hasChildren))
            if (hasChildren && (!obj.collapsed || ctx.matchingIds != null)) {
                walkVisibleSubtree(ctx, id, depth + 1)
            }
        }
    }
}

private fun SceneDocumentState.computeMatchingWithAncestors(query: String): Set<Long> {
    val keep = HashSet<Long>()
    for (id in order) {
        val obj = objectsById[id] ?: continue
        if (!obj.name.contains(query, ignoreCase = true)) continue
        var cur: Long? = id
        var guard = 0
        while (cur != null && guard <= order.size && keep.add(cur)) {
            cur = objectsById[cur]?.parentId?.takeIf { it in objectsById }
            guard++
        }
    }
    return keep
}

fun SceneDocumentState.descendantMeshIds(rootId: Long): List<Long> {
    val root = objectsById[rootId] ?: return emptyList()
    if (root.kind == SceneObjectKind.Mesh) return listOf(rootId)
    val out = ArrayList<Long>()
    val visited = HashSet<Long>()
    fun collect(id: Long) {
        if (!visited.add(id)) return
        val obj = objectsById[id] ?: return
        if (obj.kind == SceneObjectKind.Mesh) out.add(id)
        for (childId in childrenOf(id)) collect(childId)
    }
    collect(rootId)
    return out
}

/**
 * Resolves every mesh deformed by [skeletonId]:
 * 1. If the skeleton is explicitly attached to a `targetGroupId`, all meshes in that group/subtree.
 * 2. Otherwise, any meshes parented directly under the skeleton or sharing its parent Group.
 */
fun SceneDocumentState.skeletonBoundMeshIds(skeletonId: Long): List<Long> {
    val skel = objectsById[skeletonId] ?: return emptyList()
    val explicit = skel.targetGroupId?.takeIf { it in objectsById }
    val direct = if (explicit == null) descendantMeshIds(skeletonId) else emptyList()
    val parentGroup = skel.parentId?.takeIf { objectsById[it]?.kind == SceneObjectKind.Group }
    return when {
        explicit != null -> descendantMeshIds(explicit)
        direct.isNotEmpty() -> direct
        parentGroup != null -> descendantMeshIds(parentGroup)
        else -> selectedIds.filter { objectsById[it]?.kind == SceneObjectKind.Mesh }
    }
}

fun SceneDocumentState.wouldCreateHierarchyCycle(childId: Long, targetParentId: Long?): Boolean {
    if (targetParentId == null) return false
    var cur: Long? = targetParentId
    var guard = 0
    while (cur != null && guard <= order.size) {
        if (cur == childId) return true
        cur = objectsById[cur]?.parentId?.takeIf { it in objectsById }
        guard++
    }
    return false
}

fun SceneDocumentState.withReparented(childId: Long, newParentId: Long?): SceneDocumentState {
    if (childId !in objectsById) return this
    if (newParentId != null && (newParentId !in objectsById || wouldCreateHierarchyCycle(childId, newParentId))) {
        return this
    }
    return withUpdatedObject(childId) { it.copy(parentId = newParentId) }
}

fun SceneDocumentState.withToggledCollapsed(id: Long): SceneDocumentState = withUpdatedObject(id) { it.copy(collapsed = !it.collapsed) }
