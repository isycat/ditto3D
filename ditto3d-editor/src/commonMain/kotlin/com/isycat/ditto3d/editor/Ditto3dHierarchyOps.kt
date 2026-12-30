package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.attachedTo
import com.isycat.ditto3d.core.childrenOf
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.core.skeletonBoundMeshIds
import com.isycat.ditto3d.core.withReparentedAll
import com.isycat.ditto3d.core.withToggledCollapsed
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private const val SKELETON_BOUNDS_PAD = 0.5f
private const val BONE_JOINED_EPS = 1e-4f

/**
 * Scene hierarchy directory groups (create, group selected, ungroup, reparent, collapse/expand)
 * and per-object Skeleton hierarchy entities attachable to multi-mesh groups.
 */
internal object Ditto3dHierarchyOps {
    fun addEmptyGroup(doc: SceneEditorDocument) {
        val prev = doc.state
        val id = doc.virtualIds.next(prev)
        val count = prev.objectsById.values.count { it.kind == SceneObjectKind.Group } + 1
        val info = SceneObjectInfo(id = id, name = Labels.objectGroup(count), kind = SceneObjectKind.Group)
        commitVirtualState(doc, Labels.objectNewGroup(), prev, prev.withAddedObject(info))
    }

    fun groupSelected(doc: SceneEditorDocument) {
        val prev = doc.state
        val targets = prev.selectedIds.filter { it in prev.objectsById }
        if (targets.isEmpty()) {
            addEmptyGroup(doc)
            return
        }
        val commonParent = prev.objectById(targets.first())?.parentId?.takeIf { pid ->
            targets.all { prev.objectById(it)?.parentId == pid }
        }
        val groupId = doc.virtualIds.next(prev)
        val count = prev.objectsById.values.count { it.kind == SceneObjectKind.Group } + 1
        val group = SceneObjectInfo(
            id = groupId,
            name = Labels.objectGroup(count),
            kind = SceneObjectKind.Group,
            parentId = commonParent,
        )
        val next = prev
            .withAddedObject(group, select = false)
            .withReparentedAll(targets, groupId)
            .withSelection(setOf(groupId), activeId = groupId)
        commitVirtualState(doc, Labels.objectGroupSelected(), prev, next)
    }

    fun ungroup(doc: SceneEditorDocument, groupId: Long) {
        val prev = doc.state
        val group = prev.objectById(groupId)?.takeIf { it.kind == SceneObjectKind.Group } ?: return
        val next = prev
            .withReparentedAll(prev.childrenOf(groupId), group.parentId)
            .withRemovedObject(groupId)
        commitVirtualState(doc, Labels.objectUngroup(group.name), prev, next)
    }

    fun moveToParent(doc: SceneEditorDocument, ids: Set<Long>, newParentId: Long?) {
        val prev = doc.state
        val next = prev.withReparentedAll(ids, newParentId)
        if (next != prev) {
            val label = newParentId?.let { prev.objectById(it)?.name }?.let { Labels.objectMove(it) } ?: Labels.objectMoveRoot()
            commitVirtualState(doc, label, prev, next)
        }
    }

    fun toggleCollapsed(doc: SceneEditorDocument, id: Long) {
        doc.state = doc.state.withToggledCollapsed(id)
    }

    fun addSkeletonObject(doc: SceneEditorDocument, explicitTargetId: Long? = null): Long {
        val prev = doc.state
        val targetId = explicitTargetId ?: prev.activeObjectId?.takeIf {
            val k = prev.objectById(it)?.kind
            k == SceneObjectKind.Group || k == SceneObjectKind.Mesh
        }
        val id = doc.virtualIds.next(prev)
        val count = prev.objectsById.values.count { it.kind == SceneObjectKind.Skeleton } + 1
        val info = skeletonInfo(id, Labels.objectSkeleton(count), targetId?.let { prev.objectById(it) })
        val next = prev.withAddedObject(info)
        commitVirtualState(doc, Labels.objectAdd(info.name), prev, next)
        return id
    }

    fun attachSkeletonTarget(doc: SceneEditorDocument, skeletonId: Long, targetId: Long?) {
        val prev = doc.state
        val skel = prev.objectById(skeletonId)?.takeIf { it.kind == SceneObjectKind.Skeleton } ?: return
        val next = prev.withUpdatedObject(skeletonId) { it.attachedTo(targetId) }
        val targetName = targetId?.let { prev.objectById(it)?.name } ?: Labels.objectNone()
        commitVirtualState(doc, Labels.objectAttach(skel.name, targetName), prev, next)
    }

    fun activeSkeletonId(doc: SceneEditorDocument): Long? = activeSkeletonId(doc, doc.state.order)

    private fun activeSkeletonId(doc: SceneEditorDocument, candidates: Collection<Long>): Long? {
        val st = doc.state
        val active = st.activeObjectId
        val selected = active?.takeIf { st.objectById(it)?.kind == SceneObjectKind.Skeleton }
            ?: st.selectedIds.firstOrNull { st.objectById(it)?.kind == SceneObjectKind.Skeleton }
        if (selected != null) return selected
        val attached = active?.let { a ->
            candidates.firstOrNull { id ->
                val o = st.objectById(id)
                o?.kind == SceneObjectKind.Skeleton && (o.targetGroupId == a || o.parentId == a)
            }
        }
        return attached ?: candidates.firstOrNull { st.objectById(it)?.kind == SceneObjectKind.Skeleton }
    }

    fun boundMeshIds(doc: SceneEditorDocument, skeletonId: Long?): List<Long> {
        val st = doc.state
        val fromSkel = skeletonId?.let { st.skeletonBoundMeshIds(it) }.orEmpty()
        if (fromSkel.isNotEmpty() || skeletonId?.let(st::objectById)?.detached == true) return fromSkel
        val activeMesh = st.activeObjectId?.takeIf { st.objectById(it)?.isMesh == true }
        return listOfNotNull(activeMesh)
    }

    fun bonesOnView(doc: SceneEditorDocument): List<BoneOnView> {
        val st = doc.state
        if (doc.bonesBySkeletonId.isEmpty()) return emptyList()
        val out = ArrayList<BoneOnView>()
        val activeSkel = activeSkeletonId(doc, doc.bonesBySkeletonId.keys)
        val inRig = st.macroMode == com.isycat.ditto3d.core.MacroMode.Rig
        val activeBoneIdx = doc.selectedBoneIndex
        val lit = doc.thingLight.thing
        for ((id, bones) in doc.bonesBySkeletonId) {
            if (!st.isEffectivelyVisible(id)) continue
            val isActiveSkel = id == activeSkel
            val moved = doc.bonesMovedBy(id)
            val placed = if (moved == null) bones else bones.map { it.copy(head = it.head.movedBy(moved), tail = it.tail.movedBy(moved)) }
            val byId = placed.associateBy { it.id }
            for ((idx, bone) in placed.withIndex()) {
                val boneSelected = when {
                    lit is LitThing.Bone -> isActiveSkel && idx == lit.index
                    lit is LitThing.Object -> id == lit.id
                    inRig && isActiveSkel -> idx == activeBoneIdx
                    else -> id in st.selectedIds || isActiveSkel
                }
                val linkFrom = byId[bone.parentId]?.takeIf { (it.tail - bone.head).length() > BONE_JOINED_EPS }?.head
                out.add(BoneOnView(head = bone.head, tail = bone.tail, chosen = boneSelected, linkFrom = linkFrom))
            }
        }
        return out
    }
}

/** The skeleton that a file of the mesh takes along: the one attached to it, or else the active one. */
internal fun SceneEditorDocument.skeletonOf(meshId: Long): Long? {
    val skeletons = state.order.filter { state.objectById(it)?.kind == SceneObjectKind.Skeleton }
    return skeletons.firstOrNull { meshId in state.skeletonBoundMeshIds(it) }
        ?: Ditto3dHierarchyOps.activeSkeletonId(this)?.takeIf { state.objectById(it)?.detached == false }
}

/** A new skeleton object, attached to [target] and in the middle of it. */
internal fun skeletonInfo(id: Long, name: String, target: SceneObjectInfo?): SceneObjectInfo {
    val pad = Vec3(SKELETON_BOUNDS_PAD, SKELETON_BOUNDS_PAD, SKELETON_BOUNDS_PAD)
    val center = target?.bounds?.center ?: Vec3.ZERO
    return SceneObjectInfo(
        id = id,
        name = name,
        kind = SceneObjectKind.Skeleton,
        parentId = if (target?.kind == SceneObjectKind.Group) target.id else target?.parentId,
        location = center,
        bounds = BoundingBox(center - pad, center + pad),
        targetGroupId = target?.id,
    )
}
