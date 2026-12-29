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
    val childMap = buildChildMap()
    val out = ArrayList<Long>()
    val visited = HashSet<Long>()
    fun collect(id: Long) {
        if (!visited.add(id)) return
        val obj = objectsById[id] ?: return
        if (obj.kind == SceneObjectKind.Mesh) out.add(id)
        for (childId in childMap[id].orEmpty()) collect(childId)
    }
    collect(rootId)
    return out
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

fun SceneDocumentState.withReparentedAll(childIds: Collection<Long>, newParentId: Long?): SceneDocumentState {
    if (childIds.isEmpty()) return this
    if (newParentId != null && newParentId !in objectsById) return this
    val valid = childIds.filter { id -> id in objectsById && !wouldCreateHierarchyCycle(id, newParentId) }
    return withUpdatedObjects(valid) { it.copy(parentId = newParentId) }
}

fun SceneDocumentState.withToggledCollapsed(id: Long): SceneDocumentState = withUpdatedObject(id) { it.copy(collapsed = !it.collapsed) }

/** [ids] in this order beside [target] among the objects, in the group that it is in. What can't go there stays. */
fun SceneDocumentState.withPlaced(ids: List<Long>, target: Long, after: Boolean): SceneDocumentState {
    val parent = objectsById[target]?.parentId
    val moved = ids.filter { it in objectsById && it != target && !wouldCreateHierarchyCycle(it, parent) }
    val next = if (parent == null || parent in objectsById) {
        withUpdatedObjects(moved) { it.copy(parentId = parent) }
    } else {
        this
    }
    val movedSet = moved.toHashSet()
    val rest = order.filterNot { it in movedSet }
    val at = rest.indexOf(target) + if (after) 1 else 0
    if (at < 0) return this
    val placed = ArrayList<Long>(order.size).apply {
        addAll(rest.subList(0, at))
        addAll(moved)
        addAll(rest.subList(at, rest.size))
    }
    return if (placed == order) next else next.copy(order = placed, revision = next.revision + 1L)
}

/** [ids] without those that lie in another one of them, which goes along. */
fun SceneDocumentState.withoutTheirChildren(ids: List<Long>): List<Long> {
    if (ids.size <= 1) return ids
    val idSet = ids.toHashSet()
    return ids.filter { id ->
        var cur = objectsById[id]?.parentId?.takeIf { it in objectsById }
        var guard = 0
        var hasAncestor = false
        while (cur != null && guard <= order.size) {
            if (cur != id && cur in idSet) {
                hasAncestor = true
                break
            }
            cur = objectsById[cur]?.parentId?.takeIf { it in objectsById }
            guard++
        }
        !hasAncestor
    }
}
