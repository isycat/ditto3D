package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.HierarchyRowEntry
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.buildVisibleHierarchy
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.onModifiedPrimaryClick
import com.isycat.ditto3d.viewport.onSecondaryClick
import com.isycat.ditto3d.viewport.trackFocusedInput
import toolkit.ui.EmptyMessage
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.SearchField
import toolkit.ui.TextInput
import toolkit.ui.rememberHover

/**
 * Scene Hierarchy sidebar kept persistently visible across Model, UV, Nodes, and Rig modes.
 */
@Composable
internal fun SceneHierarchyContent(doc: SceneEditorDocument, modifier: Modifier = Modifier) {
    var query by remember { mutableStateOf("") }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SearchField(
                query = query,
                onQuery = { query = it },
                placeholder = Ditto3dStrings.hierarchySearch(),
                modifier = Modifier.weight(1f).trackFocusedInput(),
            )
            HierarchyAddButton(doc)
        }
        val entries = doc.state.buildVisibleHierarchy(query)
        if (entries.isEmpty()) {
            EmptyMessage(Ditto3dStrings.hierarchyEmpty(), Modifier.fillMaxSize().padding(16.dp))
        } else {
            HintedScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(vertical = 4.dp)) {
                for (entry in entries) {
                    HierarchyObjectRow(doc = doc, entry = entry)
                }
            }
        }
    }
}

@Composable
private fun HierarchyAddButton(doc: SceneEditorDocument) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(
            icon = Icons.Plus,
            tooltip = Ditto3dStrings.actionAddMenu(),
            selected = open,
            size = 24.dp,
            iconSize = 14.dp,
            onClick = { open = true },
        )
        if (open) {
            ActionBarPopupMenu(
                onDismiss = { open = false },
                alignEnd = true,
                preferAbove = false,
                items = listOf(
                    MenuItem(stripMnemonic(Ditto3dStrings.actionAddCube()), icon = Icons.BoxCollider) {
                        doc.addPrimitive("cube")
                    },
                    MenuItem(stripMnemonic(Ditto3dStrings.actionAddQuadSphere()), icon = Icons.Sphere) {
                        doc.addPrimitive("quadsphere")
                    },
                    MenuItem(stripMnemonic(Ditto3dStrings.actionAddSphere()), icon = Icons.Sphere) {
                        doc.addPrimitive("sphere")
                    },
                    MenuItem(stripMnemonic(Ditto3dStrings.actionAddCylinder()), icon = Icons.Model) {
                        doc.addPrimitive("cylinder")
                    },
                    MenuItem(stripMnemonic(Ditto3dStrings.actionAddTorus()), icon = Icons.Orbit) {
                        doc.addPrimitive("torus")
                    },
                    MenuItem(stripMnemonic(Ditto3dStrings.actionAddSculptGrid()), icon = Icons.Grid) {
                        doc.addPrimitive("grid")
                    },
                    MenuItem.SEPARATOR,
                    Ditto3dConstructionOps.constructionAddSubmenu(doc),
                    MenuItem("New Group (Folder)", icon = Icons.Directory) { Ditto3dHierarchyOps.addEmptyGroup(doc) },
                    MenuItem("Add Skeleton", icon = Icons.Animation) { Ditto3dHierarchyOps.addSkeletonObject(doc) },
                    MenuItem.SEPARATOR,
                    MenuItem(Ditto3dStrings.actionImportMeshFile(), icon = Icons.Directory) {
                        doc.importMeshFile()
                    },
                ),
            )
        }
    }
}

private val HIERARCHY_BASE_INDENT = 8.dp
private val HIERARCHY_DEPTH_STEP = 14.dp
private val HIERARCHY_CHEVRON_SLOT = 18.dp

private fun hierarchyKindIcon(kind: SceneObjectKind): ImageVector = when (kind) {
    SceneObjectKind.Group -> Icons.Directory
    SceneObjectKind.Skeleton -> Icons.Animation
    SceneObjectKind.ConstructionPlane -> Icons.Grid
    SceneObjectKind.ConstructionLine -> Icons.Spline
    SceneObjectKind.ConstructionPoint -> Icons.Orbit
    else -> Ditto3dActionIcons.organicMesh
}

@Composable
private fun HierarchyObjectRow(doc: SceneEditorDocument, entry: HierarchyRowEntry) {
    val obj = entry.obj
    val id = obj.id
    val selected = id in doc.state.selectedIds
    val colors = LocalColors.current
    val hover = rememberHover()
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    val expandable = entry.hasChildren || obj.kind == SceneObjectKind.Group
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Metrics.rowHeight + 2.dp)
                .background(bg)
                .hoverable(hover.source)
                .onSecondaryClick {
                    if (id !in doc.state.selectedIds) doc.selectObject(id)
                    menuOpen = true
                }
                .onModifiedPrimaryClick { shift, ctrl ->
                    doc.selectObjectWithModifiers(id, shift = shift, ctrl = ctrl)
                }
                .padding(start = HIERARCHY_BASE_INDENT + HIERARCHY_DEPTH_STEP * entry.depth, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Fixed chevron column keeps siblings at identical left margins regardless of kind or children.
            if (expandable) {
                Box(
                    modifier = Modifier
                        .size(HIERARCHY_CHEVRON_SLOT)
                        .clickable { Ditto3dHierarchyOps.toggleCollapsed(doc, id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.ChevronDown,
                        size = 11.dp,
                        tint = colors.textMuted,
                        modifier = Modifier.rotate(if (obj.collapsed) -90f else 0f),
                    )
                }
            } else {
                Spacer(Modifier.width(HIERARCHY_CHEVRON_SLOT))
            }
            Icon(hierarchyKindIcon(obj.kind), size = 14.dp, tint = if (selected) colors.accent else colors.textSecondary)
            Spacer(Modifier.width(6.dp))
            if (renaming) {
                TextInput(
                    value = obj.name,
                    onCommit = { next ->
                        doc.renameObject(id, next)
                        renaming = false
                    },
                    selectOnFocus = true,
                    onEscape = { renaming = false },
                    modifier = Modifier.weight(1f).trackFocusedInput(),
                )
            } else {
                Label(
                    text = obj.name,
                    color = if (obj.visible) colors.text else colors.textMuted,
                    modifier = Modifier.weight(1f),
                )
            }
            IconButton(
                icon = if (obj.visible) Icons.Eye else Icons.EyeOff,
                tooltip = null,
                tint = if (obj.visible) colors.textSecondary else colors.textDisabled,
                size = 22.dp,
                iconSize = 13.dp,
                onClick = { doc.toggleVisibility(id) },
            )
            IconButton(
                icon = Icons.Lock,
                tooltip = null,
                tint = if (obj.locked) colors.accent else colors.textDisabled,
                size = 22.dp,
                iconSize = 12.dp,
                onClick = { doc.toggleLock(id) },
            )
        }
        if (menuOpen) {
            ActionBarPopupMenu(
                onDismiss = { menuOpen = false },
                preferAbove = false,
                items = buildHierarchyContextMenu(doc, obj, onRename = { renaming = true }),
            )
        }
    }
}

private fun buildHierarchyContextMenu(
    doc: SceneEditorDocument,
    obj: com.isycat.ditto3d.core.SceneObjectInfo,
    onRename: () -> Unit,
): List<MenuItem> {
    val id = obj.id
    val moveTargets = doc.state.selectedIds.ifEmpty { setOf(id) }
    val groups = doc.state.order.mapNotNull { doc.state.objectById(it) }.filter { it.kind == SceneObjectKind.Group && it.id != id }
    val moveChildren = buildList {
        add(MenuItem("Root (Unparent)") { Ditto3dHierarchyOps.moveToParent(doc, moveTargets, null) })
        for (g in groups) {
            add(MenuItem(g.name, icon = Icons.Directory) { Ditto3dHierarchyOps.moveToParent(doc, moveTargets, g.id) })
        }
    }
    return buildList {
        add(MenuItem(Ditto3dStrings.actionRename(), shortcut = "F2") { onRename() })
        add(
            MenuItem(
                stripMnemonic(Ditto3dStrings.actionFrameSelection()),
                shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection),
            ) { doc.view.frameSelection() },
        )
        add(MenuItem.SEPARATOR)
        add(MenuItem("Group Selected", shortcut = "Ctrl+G") { Ditto3dHierarchyOps.groupSelected(doc) })
        if (obj.kind == SceneObjectKind.Group) {
            add(MenuItem("Ungroup") { Ditto3dHierarchyOps.ungroup(doc, id) })
            add(MenuItem("Attach New Skeleton") { Ditto3dHierarchyOps.addSkeletonObject(doc, explicitTargetId = id) })
        }
        if (obj.kind == SceneObjectKind.Skeleton) {
            val targets = doc.state.order.mapNotNull { doc.state.objectById(it) }
                .filter { it.kind == SceneObjectKind.Group || it.isMesh }
            val attachKids = listOf(
                MenuItem("None", checked = obj.targetGroupId == null) { Ditto3dHierarchyOps.attachSkeletonTarget(doc, id, null) },
            ) + targets.map { t ->
                MenuItem(t.name, checked = obj.targetGroupId == t.id) {
                    Ditto3dHierarchyOps.attachSkeletonTarget(doc, id, t.id)
                }
            }
            add(MenuItem("Attach to Group / Mesh", children = attachKids))
        }
        add(MenuItem("Move to Group", children = moveChildren))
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
        add(MenuItem.SEPARATOR)
        add(MenuItem(stripMnemonic(Ditto3dStrings.actionDelete()), shortcut = "Del") { doc.deleteActive() })
    }
}

internal fun stripMnemonic(text: String): String = text.replace("&", "")
