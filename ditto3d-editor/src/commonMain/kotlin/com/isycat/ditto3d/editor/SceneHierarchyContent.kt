package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Along
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Drop
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.HierarchyRowEntry
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.buildVisibleHierarchy
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.keepsPointer
import com.isycat.ditto3d.viewport.menuEntries
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import com.isycat.compose.ditto.MenuItem as SharedMenuItem

internal const val RENAME_KEY = "F2"

/** The room around a list that fills a panel. */
internal val TREE_SIDE = 8.dp

/** The scene's objects, which stay in reach in every mode. */
internal fun hierarchyPanel(doc: Ditto3dDocument): PanelSpec = workspacePanel(
    key = PanelKey.Hierarchy,
    title = Ditto3dStrings.panelHierarchy(),
    scrolls = false,
    actions = { HierarchyAddButton(doc) },
) { Column(Modifier.fillMaxWidth().keepsPointer()) { SceneHierarchyContent(doc) } }

@Composable
private fun ColumnScope.SceneHierarchyContent(doc: Ditto3dDocument) {
    var query by remember { mutableStateOf("") }
    SearchField(
        text = query,
        onText = { query = it },
        placeholder = Ditto3dStrings.hierarchySearch(),
        modifier = Modifier.fillMaxWidth().padding(start = TREE_SIDE, end = TREE_SIDE, bottom = TREE_SIDE),
    )
    val docState = doc.state
    val entries = remember(docState.order, docState.objectsById, query) { docState.buildVisibleHierarchy(query) }
    if (entries.isEmpty()) {
        EmptyState(Ditto3dStrings.hierarchyEmpty())
        return
    }
    val filtered = query.isNotBlank()
    val treeItems = remember(entries, filtered, doc) { entries.map { it.treeItem(doc, filtered = filtered) } }
    Tree(
        items = treeItems,
        chosen = docState.selectedIds,
        onChoose = doc::selectInHierarchy,
        modifier = Modifier.weight(1f, fill = false).fillMaxWidth().padding(start = TREE_SIDE, end = TREE_SIDE, bottom = TREE_SIDE),
        onOpen = { id, _ -> Ditto3dHierarchyOps.toggleCollapsed(doc, id) },
        onRename = doc::renameObject,
        onHide = doc::setHidden,
        // Of a filtered list, only some rows are there to go between.
        onMove = if (query.isBlank()) ({ moved, to -> dropRows(doc, moved, to) }) else null,
        refuses = { _, to ->
            if (to.where == Drop.Where.Into && doc.state.objectById(to.at)?.kind != SceneObjectKind.Group) "" else null
        },
        menu = { id -> doc.state.objectById(id)?.let { buildHierarchyContextMenu(doc, it) }.orEmpty() },
        lazy = rememberLazyListState(),
        onNaming = { doc.renamedObject = it },
        naming = doc.renamedObject?.takeIf { id -> entries.any { it.obj.id == id } },
    )
}

/** While the hierarchy is [filtered], what matches shows inside folded groups too. */
private fun HierarchyRowEntry.treeItem(doc: Ditto3dDocument, filtered: Boolean) = TreeItem(
    key = obj.id,
    name = obj.name,
    onRemove = null,
    locked = obj.locked,
    onLock = { doc.toggleLock(obj.id) },
    level = depth,
    icon = hierarchyKindIcon(obj.kind),
    open = if (hasChildren || obj.kind == SceneObjectKind.Group) filtered || !obj.collapsed else null,
    hidden = !obj.visible,
)

/** Selects objects as the hierarchy has them chosen. The one that was added last becomes the active one. */
internal fun SceneEditorDocument.selectInHierarchy(chosen: Set<Long>) {
    val before = state.selectedIds
    val only = chosen.singleOrNull()
    if (only != null) {
        if (before != chosen || state.activeObjectId != only) selectObjectWithModifiers(only, shift = false, ctrl = false)
        return
    }
    state = state.withSelection(chosen, activeId = (chosen - before).lastOrNull() ?: state.activeObjectId)
    lastObjectPickAnchor = state.activeObjectId
    clearSubSelectionsForRemoved(before - chosen)
    navigation.recordCurrent()
    refreshFaceGroups()
    showLayersOfSelection()
    requestRender()
    refreshUvPreview()
}

@Composable
private fun HierarchyAddButton(doc: Ditto3dDocument) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(DittoIcons.Add, Ditto3dStrings.actionAddMenu(), { open = true }, on = open, opensMenu = true)
        if (open) Menu({ open = false }, along = Along.End) { addObjectMenu(doc).menuEntries() }
    }
}

private fun addObjectMenu(doc: Ditto3dDocument): List<MenuItem> = listOf(
    MenuItem(stripMnemonic(Ditto3dStrings.actionAddCube()), icon = Icons.BoxCollider) { doc.addPrimitive("cube") },
    MenuItem(stripMnemonic(Ditto3dStrings.actionAddQuadSphere()), icon = Icons.Sphere) { doc.addPrimitive("quadsphere") },
    MenuItem(stripMnemonic(Ditto3dStrings.actionAddSphere()), icon = Icons.Sphere) { doc.addPrimitive("sphere") },
    MenuItem(stripMnemonic(Ditto3dStrings.actionAddCylinder()), icon = Icons.Model) { doc.addPrimitive("cylinder") },
    MenuItem(stripMnemonic(Ditto3dStrings.actionAddTorus()), icon = Icons.Orbit) { doc.addPrimitive("torus") },
    MenuItem(stripMnemonic(Ditto3dStrings.actionAddSculptGrid()), icon = Icons.Grid) { doc.addPrimitive("grid") },
    MenuItem.SEPARATOR,
    Ditto3dConstructionOps.constructionAddSubmenu(doc),
    MenuItem("New group", icon = Icons.Directory) { Ditto3dHierarchyOps.addEmptyGroup(doc) },
    MenuItem("Add skeleton", icon = Icons.Animation) { Ditto3dHierarchyOps.addSkeletonObject(doc) },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.actionAddImage(), icon = Ditto3dActionIcons.image) { doc.pickImage() },
    MenuItem(Ditto3dStrings.actionImportMeshFile(), icon = Icons.Directory) { doc.importMeshFile() },
)

internal fun hierarchyKindIcon(kind: SceneObjectKind): ImageVector = when (kind) {
    SceneObjectKind.Group -> Icons.Directory
    SceneObjectKind.Skeleton -> Icons.Animation
    SceneObjectKind.ConstructionPlane -> Icons.Grid
    SceneObjectKind.ConstructionLine -> Icons.Spline
    SceneObjectKind.ConstructionPoint -> Icons.Orbit
    else -> Ditto3dActionIcons.meshCube
}

private fun buildHierarchyContextMenu(doc: SceneEditorDocument, obj: SceneObjectInfo): List<MenuEntry> {
    val id = obj.id
    val moveTargets = doc.state.selectedIds.ifEmpty { setOf(id) }
    val groups = doc.state.order.mapNotNull { doc.state.objectById(it) }.filter { it.kind == SceneObjectKind.Group && it.id != id }
    val moveChildren = buildList {
        add(MenuItem("Root (unparent)") { Ditto3dHierarchyOps.moveToParent(doc, moveTargets, null) })
        for (g in groups) {
            add(MenuItem(g.name, icon = Icons.Directory) { Ditto3dHierarchyOps.moveToParent(doc, moveTargets, g.id) })
        }
    }
    val commands = buildList {
        add(MenuItem(Ditto3dStrings.actionRename(), shortcut = RENAME_KEY) { doc.renamedObject = id })
        add(
            MenuItem(
                stripMnemonic(Ditto3dStrings.actionFrameSelection()),
                shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection),
            ) { doc.view.frameSelection() },
        )
        add(MenuItem.SEPARATOR)
        add(MenuItem("Group selected", shortcut = "Ctrl+G") { Ditto3dHierarchyOps.groupSelected(doc) })
        if (obj.kind == SceneObjectKind.Group) {
            add(MenuItem("Ungroup") { Ditto3dHierarchyOps.ungroup(doc, id) })
            add(MenuItem("Attach new skeleton") { Ditto3dHierarchyOps.addSkeletonObject(doc, explicitTargetId = id) })
        }
        if (obj.kind == SceneObjectKind.Skeleton) {
            val targets = doc.state.order.mapNotNull { doc.state.objectById(it) }
                .filter { it.kind == SceneObjectKind.Group || it.isMesh }
            val attachKids = listOf(
                MenuItem("None", checked = obj.targetGroupId == null) { doc.detachSkeletons(listOf(id)) },
            ) + targets.map { t ->
                MenuItem(t.name, checked = obj.targetGroupId == t.id) {
                    Ditto3dHierarchyOps.attachSkeletonTarget(doc, id, t.id)
                }
            }
            add(MenuItem("Attach to group / mesh", children = attachKids))
        }
        detachSkeletonItem(doc, listOf(id))?.let(::add)
        add(MenuItem("Move to group", children = moveChildren))
        add(MenuItem.SEPARATOR)
        add(MenuItem(Ditto3dStrings.actionCopy(), shortcut = "Ctrl+C") { doc.copyActive() })
        add(MenuItem(Ditto3dStrings.actionPaste(), shortcut = "Ctrl+V") { doc.pasteClipboard() })
        add(
            MenuItem(stripMnemonic(Ditto3dStrings.actionDuplicate()), shortcut = "Ctrl+D") {
                doc.duplicateActive()
            },
        )
        add(MenuItem(if (obj.visible) Ditto3dStrings.actionHide() else Ditto3dStrings.actionShow()) { doc.toggleVisibility(id) })
        add(MenuItem(if (obj.locked) Ditto3dStrings.actionUnlock() else Ditto3dStrings.actionLock()) { doc.toggleLock(id) })
    }
    val delete = SharedMenuItem(stripMnemonic(Ditto3dStrings.actionDelete()), keys = "Del", deletes = true) { doc.deleteActive() }
    return commands.menuEntries { doc.whyMenusAreOff() } + MenuLine + delete
}

/** Clears the link between skeletons and meshes for [ids], which may be of either. Null where there is none. */
internal fun detachSkeletonItem(doc: SceneEditorDocument, ids: Collection<Long>): MenuItem? {
    val skeletons = doc.attachedSkeletons(ids).ifEmpty { return null }
    return MenuItem(Ditto3dStrings.objectDetachSkeleton()) { doc.detachSkeletons(skeletons) }
}

internal fun stripMnemonic(text: String): String = text.replace("&", "")
