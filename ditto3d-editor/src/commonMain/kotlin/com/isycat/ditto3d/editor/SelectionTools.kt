package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.BarFill
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Tool
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.editormodule.host.ActionBarPiece
import toolkit.ui.Icons

/** Whether the person wants buttons on the action bar for what every selection can do ("Clicky" in Preferences). */
internal val barHoldsSelectionTools: Boolean get() = Ditto3dHostHooks.interfaceSettings?.actionBar == BarFill.Clicky

/** What every selection can do, for a bar that is to hold it. Delete comes last, in [danger]. */
internal fun selectionTools(doc: Ditto3dDocument, danger: Color): List<Tool> {
    val active = doc.state.activeObject()
    val chosen = doc.state.selectedIds
    return listOf(
        Tool(
            name = if (active?.visible == false) Ditto3dStrings.actionShow() else Ditto3dStrings.actionHide(),
            icon = if (active?.visible == false) DittoIcons.Visibility else DittoIcons.VisibilityOff,
            enabled = active != null,
            why = Ditto3dStrings.offNothingSelected(),
        ) { doc.setHidden(chosen, hidden = active?.visible == true) },
        Tool(
            Ditto3dStrings.actionIsolate(),
            ISOLATE,
            on = doc.isIsolating,
            enabled = doc.isIsolating || active != null,
            why = Ditto3dStrings.offNothingSelected(),
        ) {
            doc.toggleIsolation()
        },
        Tool(plain(Ditto3dStrings.actionFrameSelection()), FRAME, doc.toolKeys(Ditto3dKeys.frameSelection)) { doc.view.frameSelection() },
        Tool(
            plain(Ditto3dStrings.actionDuplicate()),
            DittoIcons.ContentCopy,
            listOf("Ctrl", "D"),
            enabled = active != null,
            why = Ditto3dStrings.offNothingSelected(),
        ) {
            doc.duplicateActive()
        },
        Tool(
            plain(Ditto3dStrings.actionDelete()),
            DittoIcons.Delete,
            listOf("Del"),
            enabled = active != null,
            why = Ditto3dStrings.offNothingSelected(),
            color = danger,
        ) {
            doc.actions.deleteInContext()
        },
    )
}

/** A piece of the Edit bar as each choice shows it, small enough for the question that asks for the choice once. */
internal fun actionBarPiece(): ActionBarPiece {
    fun sample(name: String, icon: ImageVector, on: Boolean = false, color: Color = Color.Unspecified) =
        Tool(name, icon, on = on, color = color) {}
    val tools = listOf(
        sample(Ditto3dStrings.selectModeBox(), Ditto3dActionIcons.selectTool, on = true),
        sample(Ditto3dStrings.toolMove(), Icons.Move),
        sample(Ditto3dStrings.toolRotate(), Icons.Rotate),
    )
    val selection = listOf(
        sample(Ditto3dStrings.actionHide(), DittoIcons.VisibilityOff),
        sample(Ditto3dStrings.actionIsolate(), ISOLATE),
        sample(plain(Ditto3dStrings.actionDelete()), DittoIcons.Delete, color = Ditto3dTheme.colors.error),
    )
    return ActionBarPiece(slick = listOf(tools), clicky = listOf(tools, selection))
}

private fun plain(label: String) = Ditto3dDocument.stripMnemonic(label)

private val ISOLATE = Icons.line(
    "M12.0,8.0 L15.5,10.0 L15.5,14.0 L12.0,16.0 L8.5,14.0 L8.5,10.0 Z",
    "M4.0,4.0 L4.0,7.0 M4.0,4.0 L7.0,4.0 M20.0,4.0 L17.0,4.0 M20.0,4.0 L20.0,7.0",
    "M4.0,20.0 L4.0,17.0 M4.0,20.0 L7.0,20.0 M20.0,20.0 L17.0,20.0 M20.0,20.0 L20.0,17.0",
)

private val FRAME = Icons.line(
    "M4.0,8.0 L4.0,4.0 L8.0,4.0",
    "M16.0,4.0 L20.0,4.0 L20.0,8.0",
    "M20.0,16.0 L20.0,20.0 L16.0,20.0",
    "M8.0,20.0 L4.0,20.0 L4.0,16.0",
)
