package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.Tool
import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.appshell.keys.KeyDeclaration
import toolkit.ui.Icons

/** What selects and moves, what is worked on, the actions at hand, and those asked for in Preferences. */
internal fun meshEditTools(doc: Ditto3dDocument): List<List<Tool>> = listOf(
    listOf(
        selectTool(doc),
        gizmoTool(doc, Ditto3dStrings.toolMove(), Icons.Move, Ditto3dKeys.toolMove, GizmoMode.Move) { moveMenu(doc) },
        gizmoTool(doc, Ditto3dStrings.toolRotate(), Icons.Rotate, Ditto3dKeys.toolRotate, GizmoMode.Rotate),
        gizmoTool(doc, Ditto3dStrings.toolScale(), Icons.Scale, Ditto3dKeys.toolScale, GizmoMode.Scale),
    ),
    listOf(
        Tool(
            name = Ditto3dStrings.editDomainObject(),
            icon = Ditto3dActionIcons.domainObject,
            keys = doc.toolKeys(Ditto3dKeys.domainObject),
            on = doc.state.editContext == EditContext.Object || doc.state.editContext == EditContext.Scene,
        ) { doc.view.setEditContext(EditContext.Object) },
        partTool(doc, Ditto3dStrings.editDomainVertex(), Ditto3dActionIcons.domainVertex, Ditto3dKeys.domainVertex, EditContext.Vertex),
        partTool(doc, Ditto3dStrings.editDomainEdge(), Ditto3dActionIcons.domainEdge, Ditto3dKeys.domainEdge, EditContext.Edge),
        partTool(doc, Ditto3dStrings.editDomainFace(), Ditto3dActionIcons.domainFace, Ditto3dKeys.domainFace, EditContext.Face),
    ),
    listOf(
        Tool(
            name = Ditto3dStrings.actionExtrude(),
            icon = Icons.Raise,
            keys = doc.toolKeys(Ditto3dKeys.extrude),
            enabled = doc.state.canSubEdit,
            why = Ditto3dStrings.offNoMesh(),
        ) { doc.actions.extrudeActive() },
        Tool(
            Ditto3dStrings.toolMeasureFeature(),
            Ditto3dActionIcons.measure,
            keys = listOf("Shift", "M"),
            on = doc.measureSession.active,
        ) {
            Ditto3dMeasureTool.toggle(doc)
        },
        snapTool(doc),
    ),
    quickActionTools(doc),
)

private fun selectTool(doc: Ditto3dDocument): Tool {
    val name = when (doc.state.selectTool) {
        SelectToolKind.Box -> Ditto3dStrings.selectModeBox()
        SelectToolKind.Circle -> Ditto3dStrings.selectModeCircle()
        SelectToolKind.Lasso -> Ditto3dStrings.selectModeLasso()
    }
    val inHand = doc.state.gizmoMode == GizmoMode.Select
    return Tool(name, Ditto3dActionIcons.selectTool, { selectMenu(doc) }, keys = listOf("Q"), on = inHand) {
        doc.view.setGizmoMode(GizmoMode.Select)
    }
}

private fun gizmoTool(
    doc: Ditto3dDocument,
    name: String,
    icon: ImageVector,
    key: KeyDeclaration,
    mode: GizmoMode,
    menu: (() -> List<MenuEntry>)? = null,
) = Tool(name, icon, menu, doc.toolKeys(key), on = doc.state.gizmoMode == mode) { doc.view.setGizmoMode(mode) }

private fun partTool(doc: Ditto3dDocument, name: String, icon: ImageVector, key: KeyDeclaration, part: EditContext): Tool {
    val hasMesh = doc.state.canSubEdit
    return Tool(
        name,
        icon,
        doc.toolKeys(key),
        on = hasMesh && doc.state.editContext == part,
        enabled = hasMesh,
        why = Ditto3dStrings.offNoMesh(),
    ) {
        doc.view.setEditContext(part)
    }
}

private fun snapTool(doc: Ditto3dDocument): Tool {
    val snap = doc.state.snapSettings
    return Tool(
        name = "${Ditto3dStrings.snapToggleLabel()} (${snapTargetLabel(snap.target)})",
        icon = Ditto3dActionIcons.snapMagnet,
        menu = { snapMenu(doc) },
        keys = listOf("Shift", "Tab"),
        on = snap.enabled,
    ) { Ditto3dModelingTool.toggleSnap(doc) }
}

/** Common keys as buttons, for those who asked for them in the accessibility preferences. */
private fun quickActionTools(doc: Ditto3dDocument): List<Tool> {
    val wanted = Ditto3dPreferencesPages.accessibilityPrefs.actionBar
    val dissolve = Tool(
        name = Ditto3dStrings.actionDissolve(),
        icon = Ditto3dActionIcons.dissolve,
        keys = doc.toolKeys(Ditto3dKeys.dissolve),
        enabled = doc.state.isInMeshSubEdit,
        why = if (doc.state.canSubEdit) Ditto3dStrings.offNoParts() else Ditto3dStrings.offNoMesh(),
    ) { doc.actions.dissolveActive() }
    val delete = Tool(
        name = Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()),
        icon = Icons.Trash,
        keys = listOf("Del"),
        enabled = doc.state.activeObject() != null,
        why = Ditto3dStrings.offNothingSelected(),
    ) { doc.actions.deleteInContext() }
    val reset = Tool(Ditto3dStrings.viewReset(), Icons.Orbit, doc.toolKeys(Ditto3dKeys.frameSelection)) { doc.view.frameSelection() }
    return listOfNotNull(
        dissolve.takeIf { wanted.isEnabled(BasicQuickAction.Dissolve) },
        delete.takeIf { wanted.isEnabled(BasicQuickAction.Delete) && !barHoldsSelectionTools },
        reset.takeIf { wanted.isEnabled(BasicQuickAction.ResetView) && !barHoldsSelectionTools },
    )
}
