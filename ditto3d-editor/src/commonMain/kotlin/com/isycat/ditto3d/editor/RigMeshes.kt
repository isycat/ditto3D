package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.withSkeletonHolding

/** The meshes that binding and the weight tools work on: the ones bound to the skeleton, or else the only mesh of the scene. */
internal fun SceneEditorDocument.rigMeshIds(skeletonId: Long? = Ditto3dHierarchyOps.activeSkeletonId(this)): List<Long> =
    Ditto3dHierarchyOps.boundMeshIds(this, skeletonId).ifEmpty {
        listOfNotNull(state.objectsById.values.singleOrNull { it.isMesh }?.id)
    }

/** Attaches a skeleton that holds nothing yet to the one mesh that a tool is used on. This is part of the tool's own edit. */
internal fun SceneEditorDocument.holdMesh(meshIds: Collection<Long>, skeletonId: Long? = Ditto3dHierarchyOps.activeSkeletonId(this)) {
    val mesh = meshIds.singleOrNull() ?: return
    if (skeletonId != null) state = state.withSkeletonHolding(skeletonId, mesh)
}
