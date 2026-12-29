package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Tool
import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.core.UvUnwrapMethod
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.Icons

/** UV mode's tools: what a drag does in the flat view, the parts that are chosen, seams, unwrapping, and tidying islands. */
internal fun uvTools(doc: Ditto3dDocument): List<List<Tool>> = listOf(
    listOf(
        dragTool(doc, Ditto3dStrings.uvToolSelect(), Ditto3dActionIcons.selectTool, UvToolKind.Select),
        dragTool(doc, Ditto3dStrings.uvToolMove(), Icons.Move, UvToolKind.Move),
        dragTool(doc, Ditto3dStrings.uvToolRotate(), Icons.Rotate, UvToolKind.Rotate),
        dragTool(doc, Ditto3dStrings.uvToolScale(), Icons.Scale, UvToolKind.Scale),
        brushTool(doc),
    ),
    listOf(
        partTool(doc, Ditto3dStrings.editDomainVertex(), Ditto3dActionIcons.domainVertex, EditContext.Vertex),
        partTool(doc, Ditto3dStrings.editDomainEdge(), Ditto3dActionIcons.domainEdge, EditContext.Edge),
        partTool(doc, Ditto3dStrings.editDomainFace(), Ditto3dActionIcons.domainFace, EditContext.Face),
    ),
    seamTools(doc),
    listOf(unwrapTool(doc)),
    listOf(
        actionTool(doc, Ditto3dStrings.uvOrient(), Icons.Orbit, "orient"),
        actionTool(doc, Ditto3dStrings.uvEqualize(), Ditto3dActionIcons.subdivide, "avg-scale"),
        actionTool(doc, Ditto3dStrings.uvPackUdim(), Icons.Layers, "pack", keys = listOf("P")),
        actionTool(doc, Ditto3dStrings.uvRelax(), Icons.Smooth, "relax"),
    ),
)

private fun dragTool(doc: Ditto3dDocument, name: String, icon: ImageVector, kind: UvToolKind) =
    Tool(name, icon, on = doc.state.uvPrefs.activeTool == kind) { doc.updateUvPrefs { it.copy(activeTool = kind) } }

private fun actionTool(doc: Ditto3dDocument, name: String, icon: ImageVector, action: String, keys: List<String> = emptyList()) =
    Tool(name, icon, keys, enabled = doc.state.activeObject() != null, why = Ditto3dStrings.offNoMesh()) { doc.runUvAction(action) }

private fun partTool(doc: Ditto3dDocument, name: String, icon: ImageVector, part: EditContext): Tool {
    val possible = doc.state.canSubEdit
    return Tool(name, icon, on = possible && doc.state.editContext == part, enabled = possible, why = Ditto3dStrings.offNoMesh()) {
        doc.view.setEditContext(part)
    }
}

/** The brushes that push islands about. The one used last is on the button. */
private fun brushTool(doc: Ditto3dDocument): Tool {
    val brushes = listOf(
        dragTool(doc, Ditto3dStrings.uvToolSculptRelax(), Icons.Pen, UvToolKind.SculptRelax),
        dragTool(doc, Ditto3dStrings.uvToolSculptGrab(), Icons.Pen, UvToolKind.SculptGrab),
        dragTool(doc, Ditto3dStrings.uvToolSculptPinch(), Icons.Pen, UvToolKind.SculptPinch),
    )
    val shown = brushes.firstOrNull { it.on } ?: brushes.first()
    return Tool(shown.name, shown.icon, on = shown.on, family = brushes, onPick = shown.onPick)
}

private fun seamTools(doc: Ditto3dDocument): List<Tool> {
    val possible = doc.state.activeObject() != null
    val inHand = doc.state.uvPrefs.activeTool
    fun seamTool(name: String, icon: ImageVector, kind: UvToolKind) =
        Tool(name, icon, on = inHand == kind, enabled = possible, why = Ditto3dStrings.offNoMesh()) {
            doc.view.setEditContext(EditContext.Edge)
            doc.updateUvPrefs { it.copy(activeTool = kind) }
        }
    val cut = seamTool(Ditto3dStrings.uvToolCutSeam(), Ditto3dActionIcons.cutSeam, UvToolKind.CutSeam)
    val weld = seamTool(Ditto3dStrings.uvToolWeldSeam(), Ditto3dActionIcons.weldSeam, UvToolKind.WeldSeam)
    val clearSeam = actionTool(doc, Ditto3dStrings.uvClearSeam(), Ditto3dActionIcons.weldSeam, "clear-seam", keys = listOf("Del"))
    val family =
        listOf(
            cut,
            weld,
            actionTool(doc, Ditto3dStrings.uvMarkSeam(), Ditto3dActionIcons.cutSeam, "mark-seam", keys = listOf("C")),
            clearSeam,
        )
    val shown = if (weld.on) weld else cut
    val seams = Tool(shown.name, shown.icon, on = shown.on, enabled = possible, why = Ditto3dStrings.offNoMesh(), family = family) {
        if (shown.on) doc.updateUvPrefs { it.copy(activeTool = UvToolKind.Select) } else shown.onPick()
    }
    return listOfNotNull(
        seams,
        clearSeam.takeIf { Ditto3dPreferencesPages.accessibilityPrefs.actionBar.isEnabled(BasicQuickAction.Delete) },
        actionTool(doc, Ditto3dStrings.uvAutoSeams(), Icons.Spline, "seams"),
    )
}

/** Unwraps by the method in use. Held, it offers the other methods, of which the one chosen runs at once. */
private fun unwrapTool(doc: Ditto3dDocument): Tool {
    val possible = doc.state.activeObject() != null
    val inUse = doc.state.uvPrefs.unwrapMethod
    val name = "${Ditto3dStrings.uvUnwrap()} (${uvUnwrapMethodLabel(inUse)})"
    val methods = UvUnwrapMethod.entries.map { method ->
        val label = if (method == inUse) name else uvUnwrapMethodLabel(method)
        Tool(label, Icons.Grid, on = method == inUse, enabled = possible, why = Ditto3dStrings.offNoMesh()) { doc.runUvUnwrap(method) }
    }
    val others = listOf(
        Tool(Ditto3dStrings.uvMirrorU(), Icons.Grid, enabled = possible, why = Ditto3dStrings.offNoMesh()) {
            Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0)
        },
        Tool(Ditto3dStrings.uvMirrorV(), Icons.Grid, enabled = possible, why = Ditto3dStrings.offNoMesh()) {
            Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1)
        },
        actionTool(doc, Ditto3dStrings.uvReset(), Icons.Grid, "reset"),
    )
    return Tool(name, Icons.Grid, listOf("U"), enabled = possible, why = Ditto3dStrings.offNoMesh(), family = methods + others) {
        doc.runUvUnwrap()
    }
}
