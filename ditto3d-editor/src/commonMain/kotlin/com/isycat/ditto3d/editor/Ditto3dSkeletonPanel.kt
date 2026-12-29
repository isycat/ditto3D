package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.keepsPointer
import toolkit.ui.Icons

/** The rows of the bones that no folded one hides, from the top, each under its parent. The cross of a row calls [onRemove]. */
internal fun boneTreeItems(bones: List<SkeletonBoneItem>, folded: Set<Int>, onRemove: (id: Int) -> Unit): List<TreeItem<Int>> {
    val ids = bones.mapTo(HashSet()) { it.id }
    val (roots, others) = bones.partition { it.parentId !in ids || it.parentId == it.id }
    val children = others.groupBy { it.parentId }
    val seen = HashSet<Int>()
    val rows = ArrayList<TreeItem<Int>>(bones.size)
    fun add(bone: SkeletonBoneItem, level: Int, hidden: Boolean) {
        if (!seen.add(bone.id)) return
        val within = children[bone.id].orEmpty()
        val open = if (within.isEmpty()) null else bone.id !in folded
        if (!hidden) {
            rows += TreeItem(
                key = bone.id,
                name = bone.name,
                onRemove = { onRemove(bone.id) },
                level = level,
                icon = Ditto3dActionIcons.bone,
                open = open,
            )
        }
        for (child in within) add(child, level + 1, hidden || open == false)
    }
    for (bone in roots) add(bone, level = 0, hidden = false)
    // Bones that are each other's parents hang from no root.
    for (bone in others) add(bone, level = 0, hidden = false)
    return rows
}

internal fun bonesPanel(doc: Ditto3dDocument): PanelSpec =
    workspacePanel(PanelKey.Bones, Ditto3dStrings.meshSkeleton(), scrolls = false, actions = { BoneTreeActions(doc) }) {
        if (doc.skeletonBones.isEmpty()) {
            EmptyState(
                text = Ditto3dStrings.rigNoBones(),
                about = Ditto3dStrings.timelineEmpty(),
                action = Ditto3dStrings.skelAddBone(),
                onAction = doc.studio::addSkeletonBone,
            )
        } else {
            BoneTree(doc)
        }
    }

@Composable
private fun RowScope.BoneTreeActions(doc: Ditto3dDocument) {
    if (doc.skeletonBones.isEmpty()) return
    IconButton(Icons.Raise, Ditto3dStrings.rigBarAddChildBone(), { Ditto3dRigWeightOps.addChildBone(doc) })
    IconButton(Ditto3dActionIcons.symmetry, Ditto3dStrings.rigSymmetrize(), { Ditto3dMeshDispatcher.runRigMenuAction(doc, "sym-x") })
}

@Composable
private fun BoneTree(doc: Ditto3dDocument) {
    val bones = doc.skeletonBones
    val skeleton = Ditto3dHierarchyOps.activeSkeletonId(doc)
    var folded by remember(skeleton) { mutableStateOf(emptySet<Int>()) }
    var naming by remember(skeleton) { mutableStateOf<Int?>(null) }
    val active = bones.getOrNull(doc.selectedBoneIndex)?.id
    fun indexOf(id: Int) = bones.indexOfFirst { it.id == id }
    Tree(
        items = remember(doc, bones, folded) { boneTreeItems(bones, folded, onRemove = { deleteBoneById(doc, it) }) },
        chosen = setOfNotNull(active),
        // One bone is active at a time: whichever comes to be chosen besides takes its place.
        onChoose = { ids -> (ids - setOfNotNull(active)).singleOrNull()?.let { Ditto3dRigWeightOps.selectBone(doc, indexOf(it)) } },
        modifier = Modifier.fillMaxWidth().padding(
            start = TREE_SIDE,
            end = TREE_SIDE,
            bottom = TREE_SIDE,
        ).keepsPointer().hearsKeysFirst(doc) { event ->
            when (event.key) {
                Key.F2 -> naming = active
                Key.Delete -> active?.let { deleteBoneById(doc, it) }
                else -> return@hearsKeysFirst false
            }
            true
        },
        onOpen = { id, open -> folded = if (open) folded - id else folded + id },
        onRename = { id, name -> Ditto3dRigBoneOps.renameBone(doc, indexOf(id), name) },
        menu = { id -> boneMenu(doc, indexOf(id), onRename = { naming = id }) },
        lazy = rememberLazyListState(),
        onNaming = { naming = it },
        naming = naming,
    )
}

/** Its place is looked up as the cross is pressed, since bones before it may be gone by then. */
private fun deleteBoneById(doc: Ditto3dDocument, id: Int) =
    Ditto3dRigBoneOps.deleteBone(doc, doc.skeletonBones.indexOfFirst { it.id == id })

private fun boneMenu(doc: Ditto3dDocument, boneIndex: Int, onRename: () -> Unit): List<MenuEntry> = listOf(
    MenuItem(Ditto3dStrings.rigBarAddChildBone()) { Ditto3dRigWeightOps.addChildBone(doc, boneIndex) },
    MenuItem(Ditto3dStrings.rigSubdivideBone()) {
        Ditto3dRigWeightOps.selectBone(doc, boneIndex)
        Ditto3dMeshDispatcher.runRigMenuAction(doc, "subdiv-bone")
    },
    MenuItem(Ditto3dStrings.actionRename(), keys = "F2", onClick = onRename),
    MenuItem(Ditto3dStrings.rigSymmetrize()) { Ditto3dMeshDispatcher.runRigMenuAction(doc, "sym-x") },
    MenuItem(Ditto3dStrings.rigPoseReset()) { Ditto3dRigBoneOps.resetPose(doc, boneIndex) },
    MenuLine,
    MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()), deletes = true) {
        Ditto3dRigBoneOps.deleteBone(doc, boneIndex)
    },
)
