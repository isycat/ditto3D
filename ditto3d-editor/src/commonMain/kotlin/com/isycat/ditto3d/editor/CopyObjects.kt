package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/**
 * Adds copies of [sources] to the scene and selects them, from within an edit. What is under a source in the hierarchy is copied
 * with it. A copy refers to the copies of the objects that its original refers to, or to those objects where they are not copied.
 */
internal suspend fun SceneEditorDocument.addCopies(sources: List<SceneObjectInfo>, label: String) {
    val copyIds = LinkedHashMap<Long, Long>()
    for (id in withAllBelow(sources)) {
        val copy = copyContent(state.objectById(id) ?: continue)
        if (copy > 0L) copyIds[id] = copy
    }
    for ((id, copy) in copyIds) copySettings(id, copy, copyIds)
    val copies = copyIds.mapNotNull { (id, copy) -> state.objectById(id)?.let { copyInfo(it, copy, copyIds) } }
    addObjects(copies, label, select = sources.mapNotNullTo(LinkedHashSet()) { copyIds[it.id] })
}

private fun SceneEditorDocument.withAllBelow(sources: List<SceneObjectInfo>): Set<Long> {
    val childMap = HashMap<Long, MutableList<Long>>()
    for (id in state.order) {
        val parent = state.objectsById[id]?.parentId ?: continue
        childMap.getOrPut(parent) { mutableListOf() }.add(id)
    }
    val found = LinkedHashSet<Long>()
    fun collect(id: Long) {
        if (found.add(id)) childMap[id]?.forEach(::collect)
    }
    sources.forEach { collect(it.id) }
    return found
}

/** Copies what the kernel has of an object, and returns the id of the copy. */
private suspend fun SceneEditorDocument.copyContent(source: SceneObjectInfo): Long {
    if (source.isMesh) return primitives.duplicate(source.id)
    val copy = virtualIds.next(state)
    val bones = bonesBySkeletonId[source.id]
    if (source.kind == SceneObjectKind.Skeleton && bones != null) {
        skeletons.duplicate(source.id, copy)
        clips.load(copy)
        bonePoses.copy(source.id, copy)
        bonesBySkeletonId = bonesBySkeletonId + (copy to bones)
    }
    return copy
}

/** Copies the settings behind a mesh, which the kernel has already applied to its copy. */
private suspend fun SceneEditorDocument.copySettings(source: Long, copy: Long, copyIds: Map<Long, Long>) {
    val modifiers = history.modifiers.now[source].orEmpty().map { modifier ->
        val target = copyIds[modifier.shrinkwrapTargetId] ?: modifier.shrinkwrapTargetId
        modifier.copy(uid = nextModifierUid++, shrinkwrapTargetId = target)
    }
    if (modifiers.isNotEmpty()) history.modifiers.changeNow { it + (copy to modifiers) }
    for ((slot, modifier) in modifiers.withIndex()) {
        if (modifier.shrinkwrapTargetId !in copyIds.values) continue
        primitives.setModifierSlot(copy, slot, modifier.kind.code, modifier.enabled, modifier.toKernelParams())
    }
    history.organic.now[source]?.let { data -> history.organic.changeNow { it + (copy to data) } }
    for ((key, name) in faceGroupNames.filterKeys { it.first == source }) faceGroupNames[copy to key.second] = name
    if (isTextured(source)) projectLayers.doc.showPaintOf(source, copy)
}

private suspend fun SceneEditorDocument.copyInfo(source: SceneObjectInfo, copy: Long, copyIds: Map<Long, Long>): SceneObjectInfo {
    val info = source.copy(
        id = copy,
        name = Labels.objectCopyName(source.name),
        parentId = source.parentId?.let { copyIds[it] ?: it },
        targetGroupId = source.targetGroupId?.let { copyIds[it] ?: it },
    )
    if (!source.isMesh) return info
    val geometry = primitives.objectInfo(copy, info.name)
    return info.copy(
        location = geometry.bounds.center,
        vertexCount = geometry.vertexCount,
        triangleCount = geometry.triangleCount,
        edgeCount = geometry.edgeCount,
        bounds = geometry.bounds,
    )
}
