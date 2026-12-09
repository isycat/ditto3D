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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.ActiveToolKind
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import toolkit.ui.Separator

/**
 * Calm icon-only floating ActionBar matching dittoCAD's ActionBarDock: compact icon toggles
 * using `toolkit.ui.IconButton` with live shortcut tooltips, zero text-pill clutter.
 */
@Composable
internal fun ViewportActionBar(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(8.dp)
    val sculpting = doc.state.activeTool.kind == ActiveToolKind.SculptDraw
    val hasSelection = doc.state.activeObject() != null

    Row(
        modifier = modifier
            .shadow(8.dp, shape)
            .clip(shape)
            .background(colors.panelRaised.copy(alpha = 0.94f))
            .border(1.dp, colors.borderStrong, shape)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            icon = Icons.Select,
            tooltip = Ditto3dStrings.toolSelect(),
            selected = doc.state.gizmoMode == GizmoMode.Select && !sculpting,
            size = 28.dp,
            onClick = { doc.view.setGizmoMode(GizmoMode.Select) },
        )
        IconButton(
            icon = Icons.Move,
            tooltip = "${Ditto3dStrings.toolMove()}  G",
            selected = doc.state.gizmoMode == GizmoMode.Move && !sculpting,
            size = 28.dp,
            onClick = { doc.view.setGizmoMode(GizmoMode.Move) },
        )
        IconButton(
            icon = Icons.Rotate,
            tooltip = "${Ditto3dStrings.toolRotate()}  R",
            selected = doc.state.gizmoMode == GizmoMode.Rotate && !sculpting,
            size = 28.dp,
            onClick = { doc.view.setGizmoMode(GizmoMode.Rotate) },
        )
        IconButton(
            icon = Icons.Scale,
            tooltip = "${Ditto3dStrings.toolScale()}  S",
            selected = doc.state.gizmoMode == GizmoMode.Scale && !sculpting,
            size = 28.dp,
            onClick = { doc.view.setGizmoMode(GizmoMode.Scale) },
        )
        Separator(Modifier.padding(horizontal = 4.dp).height(18.dp), vertical = true)
        IconButton(
            icon = Icons.Raise,
            tooltip = "${Ditto3dStrings.toolSculpt()}  D",
            selected = sculpting,
            size = 28.dp,
            onClick = { doc.studio.toggleSculptTool() },
        )
        IconButton(
            icon = Icons.Tools,
            tooltip = "${Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionSubdivide())}  Ctrl+2",
            enabled = hasSelection,
            size = 28.dp,
            onClick = { doc.actions.subdivideActive() },
        )
        Separator(Modifier.padding(horizontal = 4.dp).height(18.dp), vertical = true)
        IconButton(
            icon = Icons.WorldGrid,
            tooltip = Ditto3dStrings.inspectorFieldGrid(),
            selected = doc.state.viewportPrefs.showGrid,
            size = 28.dp,
            onClick = { doc.view.toggleGrid() },
        )
        IconButton(
            icon = Icons.MeshCollider,
            tooltip = "${Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionToggleWireframe())}  Z",
            selected = doc.state.viewportPrefs.showWireframeOverlay,
            size = 28.dp,
            onClick = { doc.view.toggleWireframeOverlay() },
        )
        IconButton(
            icon = Icons.Camera,
            tooltip = "${Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionFrameSelection())}  F",
            enabled = doc.state.order.isNotEmpty(),
            size = 28.dp,
            onClick = { doc.view.frameSelection() },
        )
    }
}
