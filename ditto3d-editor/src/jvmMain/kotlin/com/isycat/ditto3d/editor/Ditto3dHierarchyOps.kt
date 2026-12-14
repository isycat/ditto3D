package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.childrenOf
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.core.skeletonBoundMeshIds
import com.isycat.ditto3d.core.withReparented
import com.isycat.ditto3d.core.withToggledCollapsed
import com.isycat.ditto3d.viewport.BoneOverlaySegment

private const val SKELETON_BOUNDS_PAD = 0.5f

/**
 * Scene hierarchy directory groups (create, group selected, ungroup, reparent, collapse/expand)
 * and per-object Skeleton hierarchy entities attachable to multi-mesh groups.
 */
internal object Ditto3dHierarchyOps {
    fun addEmptyGroup(doc: Ditto3dDocument) {
        val prev = doc.state
        val id = Ditto3dConstructionOps.nextVirtualObjectId(prev)
        val count = prev.objectsById.values.count { it.kind == SceneObjectKind.Group } + 1
        val info = SceneObjectInfo(id = id, name = "Group $count", kind = SceneObjectKind.Group)
        Ditto3dConstructionOps.commitVirtualState(doc, "New Group", prev, prev.withAddedObject(info))
    }

    fun groupSelected(doc: Ditto3dDocument) {
        val prev = doc.state
        val targets = prev.selectedIds.filter { it in prev.objectsById }
        if (targets.isEmpty()) {
            addEmptyGroup(doc)
            return
        }
        val commonParent = prev.objectById(targets.first())?.parentId?.takeIf { pid ->
            targets.all { prev.objectById(it)?.parentId == pid }
        }
        val groupId = Ditto3dConstructionOps.nextVirtualObjectId(prev)
        val count = prev.objectsById.values.count { it.kind == SceneObjectKind.Group } + 1
        val group = SceneObjectInfo(
            id = groupId,
            name = "Group $count",
            kind = SceneObjectKind.Group,
            parentId = commonParent,
        )
        var next = prev.withAddedObject(group, select = false)
        for (tid in targets) {
            next = next.withReparented(tid, groupId)
        }
        next = next.copy(selectedIds = setOf(groupId), activeObjectId = groupId)
        Ditto3dConstructionOps.commitVirtualState(doc, "Group Selected", prev, next)
    }

    fun ungroup(doc: Ditto3dDocument, groupId: Long) {
        val prev = doc.state
        val group = prev.objectById(groupId)?.takeIf { it.kind == SceneObjectKind.Group } ?: return
        var next = prev
        for (childId in prev.childrenOf(groupId)) {
            next = next.withReparented(childId, group.parentId)
        }
        next = next.withRemovedObject(groupId)
        Ditto3dConstructionOps.commitVirtualState(doc, "Ungroup ${group.name}", prev, next)
    }

    fun moveToParent(doc: Ditto3dDocument, ids: Set<Long>, newParentId: Long?) {
        val prev = doc.state
        var next = prev
        for (id in ids) {
            next = next.withReparented(id, newParentId)
        }
        if (next != prev) {
            val label = newParentId?.let { prev.objectById(it)?.name }?.let { "Move to $it" } ?: "Move to Root"
            Ditto3dConstructionOps.commitVirtualState(doc, label, prev, next)
        }
    }

    fun toggleCollapsed(doc: Ditto3dDocument, id: Long) {
        doc.state = doc.state.withToggledCollapsed(id)
    }

    fun addSkeletonObject(doc: Ditto3dDocument, explicitTargetId: Long? = null): Long {
        val prev = doc.state
        val targetId = explicitTargetId ?: prev.activeObjectId?.takeIf {
            val k = prev.objectById(it)?.kind
            k == SceneObjectKind.Group || k == SceneObjectKind.Mesh
        }
        val id = Ditto3dConstructionOps.nextVirtualObjectId(prev)
        val count = prev.objectsById.values.count { it.kind == SceneObjectKind.Skeleton } + 1
        val pad = Vec3(SKELETON_BOUNDS_PAD, SKELETON_BOUNDS_PAD, SKELETON_BOUNDS_PAD)
        val targetObj = targetId?.let { prev.objectById(it) }
        val center = targetObj?.bounds?.center ?: Vec3.ZERO
        val info = SceneObjectInfo(
            id = id,
            name = "Skeleton $count",
            kind = SceneObjectKind.Skeleton,
            parentId = if (targetObj?.kind == SceneObjectKind.Group) targetObj.id else targetObj?.parentId,
            location = center,
            bounds = BoundingBox(center - pad, center + pad),
            targetGroupId = targetId,
        )
        val next = prev.withAddedObject(info)
        Ditto3dConstructionOps.commitVirtualState(doc, "Add ${info.name}", prev, next)
        return id
    }

    fun attachSkeletonTarget(doc: Ditto3dDocument, skeletonId: Long, targetId: Long?) {
        val prev = doc.state
        val skel = prev.objectById(skeletonId)?.takeIf { it.kind == SceneObjectKind.Skeleton } ?: return
        val next = prev.withUpdatedObject(skeletonId) { it.copy(targetGroupId = targetId) }
        val targetName = targetId?.let { prev.objectById(it)?.name } ?: "None"
        Ditto3dConstructionOps.commitVirtualState(doc, "Attach ${skel.name} to $targetName", prev, next)
    }

    fun activeSkeletonId(doc: Ditto3dDocument): Long? {
        val st = doc.state
        val active = st.activeObjectId
        val activeSkel = active?.takeIf { st.objectById(it)?.kind == SceneObjectKind.Skeleton }
        val selectedSkel = st.selectedIds.firstOrNull { st.objectById(it)?.kind == SceneObjectKind.Skeleton }
        val attached = active?.let { a ->
            st.order.firstOrNull { id ->
                val o = st.objectById(id)
                o?.kind == SceneObjectKind.Skeleton && (o.targetGroupId == a || o.parentId == a)
            }
        }
        return activeSkel ?: selectedSkel ?: attached
            ?: st.order.firstOrNull { st.objectById(it)?.kind == SceneObjectKind.Skeleton }
    }

    fun boundMeshIds(doc: Ditto3dDocument, skeletonId: Long?): List<Long> {
        val st = doc.state
        val fromSkel = skeletonId?.let { st.skeletonBoundMeshIds(it) }.orEmpty()
        if (fromSkel.isNotEmpty()) return fromSkel
        val activeMesh = st.activeObjectId?.takeIf { st.objectById(it)?.isMesh == true }
        return listOfNotNull(activeMesh)
    }

    fun collectBoneOverlays(doc: Ditto3dDocument): List<BoneOverlaySegment> {
        val st = doc.state
        val out = ArrayList<BoneOverlaySegment>()
        val activeSkel = activeSkeletonId(doc)
        val inRig = st.macroMode == com.isycat.ditto3d.core.MacroMode.Rig
        val activeBoneIdx = doc.selectedBoneIndex
        for (id in st.order) {
            val obj = st.objectById(id) ?: continue
            if (obj.kind != SceneObjectKind.Skeleton || !st.isEffectivelyVisible(id)) continue
            val isActiveSkel = id == activeSkel
            val bones = doc.bonesBySkeletonId[id].orEmpty()
            for ((idx, bone) in bones.withIndex()) {
                val boneSelected = if (inRig && isActiveSkel) {
                    idx == activeBoneIdx
                } else {
                    id in st.selectedIds || isActiveSkel
                }
                out.add(BoneOverlaySegment(head = bone.head, tail = bone.tail, selected = boneSelected))
            }
        }
        return out
    }
}
