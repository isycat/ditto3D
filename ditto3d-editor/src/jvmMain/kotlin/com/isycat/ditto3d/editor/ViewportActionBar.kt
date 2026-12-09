package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import toolkit.ui.Button
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import toolkit.ui.Separator

/**
 * Context-aware floating ActionBar strictly scoped to the active `Model` tool mode.
 * Display controls (Grid, Wireframe, Frame Selection) live in the bottom-right `ViewportViewMenu`.
 * Tooltips read live shortcuts directly from the host's [Keymap].
 */
@Composable
internal fun ViewportActionBar(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(8.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.panelRaised)
            .border(1.dp, colors.borderStrong, shape)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (doc.state.toolMode) {
            ModelToolMode.MeshEdit -> MeshEditActionButtons(doc)
            ModelToolMode.Sculpt -> SculptActionButtons(doc)
            ModelToolMode.Paint -> PaintActionButtons(doc)
        }
    }
}

@Composable
private fun MeshEditActionButtons(doc: Ditto3dDocument) {
    val hasSelection = doc.state.activeObject() != null
    IconButton(
        icon = Icons.Select,
        tooltip = Ditto3dStrings.toolSelect(),
        selected = doc.state.gizmoMode == GizmoMode.Select,
        size = 28.dp,
        onClick = { doc.view.setGizmoMode(GizmoMode.Select) },
    )
    IconButton(
        icon = Icons.Move,
        tooltip = doc.tipWithShortcut(Ditto3dStrings.toolMove(), Ditto3dKeys.toolMove),
        selected = doc.state.gizmoMode == GizmoMode.Move,
        size = 28.dp,
        onClick = { doc.view.setGizmoMode(GizmoMode.Move) },
    )
    IconButton(
        icon = Icons.Rotate,
        tooltip = doc.tipWithShortcut(Ditto3dStrings.toolRotate(), Ditto3dKeys.toolRotate),
        selected = doc.state.gizmoMode == GizmoMode.Rotate,
        size = 28.dp,
        onClick = { doc.view.setGizmoMode(GizmoMode.Rotate) },
    )
    IconButton(
        icon = Icons.Scale,
        tooltip = doc.tipWithShortcut(Ditto3dStrings.toolScale(), Ditto3dKeys.toolScale),
        selected = doc.state.gizmoMode == GizmoMode.Scale,
        size = 28.dp,
        onClick = { doc.view.setGizmoMode(GizmoMode.Scale) },
    )
    Separator(Modifier.padding(horizontal = 4.dp).height(18.dp), vertical = true)
    Button(
        text = Ditto3dStrings.editDomainObject(),
        primary = doc.state.editContext == EditContext.Object || doc.state.editContext == EditContext.Scene,
    ) { doc.view.setEditContext(EditContext.Object) }
    Button(
        text = Ditto3dStrings.editDomainVertex(),
        primary = doc.state.editContext == EditContext.Vertex,
    ) { doc.view.setEditContext(EditContext.Vertex) }
    Button(
        text = Ditto3dStrings.editDomainEdge(),
        primary = doc.state.editContext == EditContext.Edge,
    ) { doc.view.setEditContext(EditContext.Edge) }
    Button(
        text = Ditto3dStrings.editDomainFace(),
        primary = doc.state.editContext == EditContext.Face,
    ) { doc.view.setEditContext(EditContext.Face) }
    Separator(Modifier.padding(horizontal = 4.dp).height(18.dp), vertical = true)
    IconButton(
        icon = Icons.Tools,
        tooltip = doc.tipWithShortcut(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionSubdivide()), Ditto3dKeys.subdivide),
        enabled = hasSelection,
        size = 28.dp,
        onClick = { doc.actions.subdivideActive() },
    )
    IconButton(
        icon = Icons.Raise,
        tooltip = doc.tipWithShortcut(Ditto3dStrings.actionExtrude(), Ditto3dKeys.extrude),
        enabled = hasSelection,
        size = 28.dp,
        onClick = { doc.actions.extrudeActive() },
    )
}

@Composable
private fun SculptActionButtons(doc: Ditto3dDocument) {
    val brushes = listOf(
        BrushKind.Draw to Ditto3dStrings.brushDraw(),
        BrushKind.Clay to Ditto3dStrings.brushClay(),
        BrushKind.Inflate to Ditto3dStrings.brushInflate(),
        BrushKind.Smooth to Ditto3dStrings.brushSmooth(),
        BrushKind.Grab to Ditto3dStrings.brushGrab(),
        BrushKind.Crease to Ditto3dStrings.brushCrease(),
    )
    for ((kind, label) in brushes) {
        Button(text = label, primary = doc.activeBrush == kind) { doc.studio.selectBrush(kind) }
    }
    Separator(Modifier.padding(horizontal = 4.dp).height(18.dp), vertical = true)
    Button(Ditto3dStrings.modVoxelRemesh()) { doc.actions.applyModifier("voxel") }
}

@Composable
private fun PaintActionButtons(doc: Ditto3dDocument) {
    Button(Ditto3dStrings.paintEditMaterial(), icon = Icons.Layers, primary = true) {
        doc.studio.openActiveMaterialInEditor()
    }
    Button(Ditto3dStrings.paintExportSmartGroup(), icon = Icons.Duplicate) {
        doc.studio.exportSmartGroupToMaterialEditor()
    }
    IconButton(Icons.Tools, Ditto3dStrings.materialBakeMaps(), size = 28.dp) {
        doc.studio.bakeMaterialMaps()
    }
}
