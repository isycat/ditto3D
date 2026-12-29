package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Drop
import com.isycat.ditto3d.core.childrenOf
import com.isycat.ditto3d.core.withPlaced
import com.isycat.ditto3d.core.withReparented
import com.isycat.ditto3d.core.withoutTheirChildren
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/** Lets rows that were dragged go where [to] says: into a group, or beside another row. */
internal fun dropRows(doc: SceneEditorDocument, ids: List<Long>, to: Drop<Long>) {
    val prev = doc.state
    val moved = prev.withoutTheirChildren(ids)
    val firstInside = prev.childrenOf(to.at).firstOrNull()
    val next = when {
        to.where == Drop.Where.Into -> {
            val inside = moved.fold(prev) { state, id -> state.withReparented(id, to.at) }
            val last = inside.childrenOf(to.at).lastOrNull { it !in moved }
            if (last == null) inside else inside.withPlaced(moved, last, after = true)
        }
        // Under the row of an open group is the first place in it.
        to.where == Drop.Where.After && firstInside != null && prev.objectById(to.at)?.collapsed == false ->
            prev.withPlaced(moved, firstInside, after = false)
        else -> prev.withPlaced(moved, to.at, after = to.where == Drop.Where.After)
    }
    if (next != prev) Ditto3dHierarchyOps.commitVirtualState(doc, Labels.toolMove(), prev, next)
}
