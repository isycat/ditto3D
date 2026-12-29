package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.Drop
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.PanelSpec
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.Icons

/** The modifiers of a mesh from the first to the last. The settings of the picked one are a one-off panel. */
internal fun modifiersPanel(doc: Ditto3dDocument, meshId: Long): PanelSpec = workspacePanel(
    key = PanelKey.Modifiers,
    title = Ditto3dStrings.modSection(),
    icon = Icons.Tools,
    actions = {
        AddFromMenuButton(Ditto3dStrings.modAdd()) {
            ObjectModifierKind.entries.map { kind -> MenuItem(kind.localizedLabel()) { doc.addAndEditModifier(meshId, kind) } }
        }
    },
    menu = {
        val several = doc.objectModifiers[meshId].orEmpty().size > 1
        listOfNotNull(MenuItem(Ditto3dStrings.modApplyAll()) { doc.applyAllObjectModifiers(meshId) }.takeIf { several })
    },
    empty = doc.objectModifiers[meshId].isNullOrEmpty(),
) { ModifierList(doc, meshId) }

@Composable
private fun ModifierList(doc: Ditto3dDocument, meshId: Long) {
    val modifiers = doc.objectModifiers[meshId].orEmpty()
    ItemList(
        items = modifiers.map { ListItem(it.uid, it.kind.localizedLabel(), on = it.enabled) },
        picked = (doc.shownEditTool()?.first as? ModifierEdit)?.uid,
        onPick = { doc.editModifier(meshId, it) },
        onSwitch = { uid, _ -> doc.toggleObjectModifier(meshId, uid) },
        onRemove = { doc.removeObjectModifier(meshId, it) },
        onMove = { uid, drop -> doc.moveObjectModifier(meshId, uid, drop) },
        menu = { uid ->
            val modifier = modifiers.firstOrNull { it.uid == uid }
            listOfNotNull(modifier?.let { MenuItem(Ditto3dStrings.modApply()) { doc.applyObjectModifier(meshId, it) } })
        },
    )
}

/** Puts a modifier where it was let go in the list. */
internal fun SceneEditorDocument.moveObjectModifier(meshId: Long, uid: Long, drop: Drop<Long>) {
    val order = objectModifiers[meshId].orEmpty().map { it.uid }
    val from = order.indexOf(uid)
    val at = (order - uid).indexOf(drop.at)
    if (from >= 0 && at >= 0) moveObjectModifierTo(meshId, from, if (drop.where == Drop.Where.After) at + 1 else at)
}

internal fun ObjectModifierKind.localizedLabel(): String = when (this) {
    ObjectModifierKind.Subdivision -> Ditto3dStrings.modKindSubdivision()
    ObjectModifierKind.Mirror -> Ditto3dStrings.modKindMirror()
    ObjectModifierKind.Solidify -> Ditto3dStrings.modKindSolidify()
    ObjectModifierKind.Bevel -> Ditto3dStrings.modKindBevel()
    ObjectModifierKind.Array -> Ditto3dStrings.modKindArray()
    ObjectModifierKind.Displace -> Ditto3dStrings.modKindDisplace()
    ObjectModifierKind.Smooth -> Ditto3dStrings.modKindSmooth()
    ObjectModifierKind.Decimate -> Ditto3dStrings.modKindDecimate()
    ObjectModifierKind.VoxelRemesh -> Ditto3dStrings.modKindVoxelRemesh()
    ObjectModifierKind.SmoothByAngle -> Ditto3dStrings.modKindSmoothAngle()
    ObjectModifierKind.WeightedNormal -> Ditto3dStrings.modKindWeightedNormal()
    ObjectModifierKind.SimpleDeform -> Ditto3dStrings.modKindSimpleDeform()
    ObjectModifierKind.Weld -> Ditto3dStrings.modKindWeld()
    ObjectModifierKind.Triangulate -> Ditto3dStrings.modKindTriangulate()
    ObjectModifierKind.EdgeSplit -> Ditto3dStrings.modKindEdgeSplit()
    ObjectModifierKind.Screw -> Ditto3dStrings.modKindScrew()
    ObjectModifierKind.Shrinkwrap -> Ditto3dStrings.modKindShrinkwrap()
}
