package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.ParticleBrushKind
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.holdOrSecondaryOpens
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import toolkit.ui.Separator

private val BAR_HEIGHT = 46.dp
private val BAR_CORNER = 12.dp
private val TOOL_BUTTON_SIZE = 34.dp
private val TOOL_ICON_SIZE = 18.dp
private val DIVIDER_HEIGHT = 24.dp
private val HOLD_MARK_SIZE = 6.dp
private val HOLD_MARK_INSET = 2.dp
private val HOLD_CORNER_SHAPE = GenericShape { size, _ ->
    moveTo(size.width, 0f)
    lineTo(size.width, size.height)
    lineTo(0f, size.height)
    close()
}
private const val FLOATING_ALPHA = 0.86f

/**
 * Icon-only floating ActionBar matching dittoCAD's `ActionBarDock` + `CreateBar` (`ToolButton`):
 * - Translucent rounded `FloatingSurface` (`46.dp` tall, `12.dp` radius) with drag grip
 * - Strictly uniform `34.dp` icon buttons (`18.dp` centered 24x24 vectors) across every tool & menu
 * - Single source of truth for active tool/brush selection (never duplicated in Inspector)
 */
@Composable
internal fun FloatingActionBarRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(BAR_CORNER)
    Row(
        modifier = modifier
            .height(BAR_HEIGHT)
            .clip(shape)
            .background(colors.panelRaised.copy(alpha = FLOATING_ALPHA))
            .border(1.dp, colors.borderStrong.copy(alpha = 0.8f), shape)
            .padding(horizontal = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
internal fun ViewportActionBar(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    FloatingActionBarRow(modifier = modifier) {
        when (doc.state.toolMode) {
            ModelToolMode.MeshEdit -> MeshEditActionButtons(doc)
            ModelToolMode.Sculpt -> SculptActionButtons(doc)
            ModelToolMode.Paint -> PaintActionButtons(doc)
        }
    }
}

@Composable
internal fun BarIcon(icon: ImageVector, tooltip: String, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(
        icon = icon,
        tooltip = tooltip,
        selected = selected,
        enabled = enabled,
        size = TOOL_BUTTON_SIZE,
        iconSize = TOOL_ICON_SIZE,
        onClick = onClick,
    )
}

@Composable
internal fun BarMenuButton(icon: ImageVector = Icons.Plus, tooltip: String, enabled: Boolean = true, items: () -> List<MenuItem>) {
    var open by remember { mutableStateOf(false) }
    Box {
        BarIcon(icon = icon, tooltip = tooltip, selected = open, enabled = enabled) { open = true }
        if (open) {
            ActionBarPopupMenu(onDismiss = { open = false }, items = items())
        }
    }
}

@Composable
internal fun BarDivider() {
    Separator(Modifier.padding(horizontal = 4.dp).height(DIVIDER_HEIGHT), vertical = true)
}

@Composable
internal fun HoldMenuBarButton(
    icon: ImageVector,
    tooltip: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    items: () -> List<MenuItem>,
) {
    val colors = LocalColors.current
    var open by remember { mutableStateOf(false) }
    Box(if (enabled) Modifier.holdOrSecondaryOpens { open = true } else Modifier) {
        BarIcon(icon = icon, tooltip = tooltip, selected = selected || open, enabled = enabled, onClick = onClick)
        if (enabled) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(HOLD_MARK_INSET)
                    .size(HOLD_MARK_SIZE)
                    .background(colors.textMuted.copy(alpha = 0.72f), HOLD_CORNER_SHAPE),
            )
        }
        if (open) {
            ActionBarPopupMenu(onDismiss = { open = false }, items = items())
        }
    }
}

@Composable
private fun MeshEditActionButtons(doc: Ditto3dDocument) {
    val hasSelection = doc.state.activeObject() != null
    val inSubEdit = doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
    val selectModeLabel = when (doc.state.selectTool) {
        SelectToolKind.Box -> Ditto3dStrings.selectModeBox()
        SelectToolKind.Circle -> Ditto3dStrings.selectModeCircle()
        SelectToolKind.Lasso -> Ditto3dStrings.selectModeLasso()
    }
    HoldMenuBarButton(
        icon = Ditto3dActionIcons.selectTool,
        tooltip = selectModeLabel,
        selected = doc.state.gizmoMode == GizmoMode.Select,
        onClick = { doc.view.setGizmoMode(GizmoMode.Select) },
        items = {
            listOf(
                MenuItem(
                    label = Ditto3dStrings.selectModeBox(),
                    icon = Ditto3dActionIcons.selectTool,
                    checked = doc.state.selectTool == SelectToolKind.Box,
                ) {
                    doc.state = doc.state.copy(gizmoMode = GizmoMode.Select, selectTool = SelectToolKind.Box)
                },
                MenuItem(
                    label = Ditto3dStrings.selectModeCircle(),
                    icon = Icons.Orbit,
                    checked = doc.state.selectTool == SelectToolKind.Circle,
                ) {
                    doc.state = doc.state.copy(gizmoMode = GizmoMode.Select, selectTool = SelectToolKind.Circle)
                },
                MenuItem(
                    label = Ditto3dStrings.selectModeLasso(),
                    icon = Icons.Spline,
                    checked = doc.state.selectTool == SelectToolKind.Lasso,
                ) {
                    doc.state = doc.state.copy(gizmoMode = GizmoMode.Select, selectTool = SelectToolKind.Lasso)
                },
            )
        },
    )
    BarIcon(
        Icons.Eye,
        "Select Through (X-Ray Selection)",
        selected = doc.state.viewportPrefs.xraySelection,
    ) {
        val next = !doc.state.viewportPrefs.xraySelection
        doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(xraySelection = next))
        doc.announce(if (next) "Select Through: ON" else "Select Through: OFF")
        doc.requestRender()
    }
    BarIcon(
        Icons.Move,
        doc.tipWithShortcut(Ditto3dStrings.toolMove(), Ditto3dKeys.toolMove),
        selected = doc.state.gizmoMode == GizmoMode.Move,
    ) {
        doc.view.setGizmoMode(GizmoMode.Move)
    }
    BarIcon(
        Icons.Rotate,
        doc.tipWithShortcut(Ditto3dStrings.toolRotate(), Ditto3dKeys.toolRotate),
        selected = doc.state.gizmoMode == GizmoMode.Rotate,
    ) {
        doc.view.setGizmoMode(GizmoMode.Rotate)
    }
    BarIcon(
        Icons.Scale,
        doc.tipWithShortcut(Ditto3dStrings.toolScale(), Ditto3dKeys.toolScale),
        selected = doc.state.gizmoMode == GizmoMode.Scale,
    ) {
        doc.view.setGizmoMode(GizmoMode.Scale)
    }
    BarDivider()
    BarIcon(
        Ditto3dActionIcons.domainObject,
        doc.tipWithShortcut(Ditto3dStrings.editDomainObject(), Ditto3dKeys.domainObject),
        selected = doc.state.editContext == EditContext.Object || doc.state.editContext == EditContext.Scene,
    ) { doc.view.setEditContext(EditContext.Object) }
    BarIcon(
        Ditto3dActionIcons.domainVertex,
        doc.tipWithShortcut(Ditto3dStrings.editDomainVertex(), Ditto3dKeys.domainVertex),
        selected = doc.state.editContext == EditContext.Vertex,
    ) { doc.view.setEditContext(EditContext.Vertex) }
    BarIcon(
        Ditto3dActionIcons.domainEdge,
        doc.tipWithShortcut(Ditto3dStrings.editDomainEdge(), Ditto3dKeys.domainEdge),
        selected = doc.state.editContext == EditContext.Edge,
    ) { doc.view.setEditContext(EditContext.Edge) }
    BarIcon(
        Ditto3dActionIcons.domainFace,
        doc.tipWithShortcut(Ditto3dStrings.editDomainFace(), Ditto3dKeys.domainFace),
        selected = doc.state.editContext == EditContext.Face,
    ) { doc.view.setEditContext(EditContext.Face) }
    BarDivider()
    BarIcon(
        Ditto3dActionIcons.subdivide,
        doc.tipWithShortcut(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionSubdivide()), Ditto3dKeys.subdivide),
        enabled = hasSelection,
    ) { doc.actions.subdivideActive() }
    BarIcon(
        Icons.Raise,
        doc.tipWithShortcut(Ditto3dStrings.actionExtrude(), Ditto3dKeys.extrude),
        enabled = hasSelection,
    ) { doc.actions.extrudeActive() }
    BarIcon(
        Ditto3dActionIcons.dissolve,
        doc.tipWithShortcut(Ditto3dStrings.actionDissolve(), Ditto3dKeys.dissolve),
        enabled = hasSelection && inSubEdit,
    ) { doc.actions.dissolveActive() }
    BarIcon(
        Icons.Trash,
        "${Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete())} (Del)",
        enabled = hasSelection,
    ) { doc.actions.deleteInContext() }
    BarMenuButton(
        tooltip = Ditto3dStrings.actionModelingOps(),
        items = {
            listOf(
                MenuItem(Ditto3dStrings.actionInset(), shortcut = "I") { doc.actions.insetActive() },
                MenuItem(Ditto3dStrings.actionBevel(), shortcut = "Ctrl+B") { doc.actions.bevelActive() },
                MenuItem(Ditto3dStrings.actionSmoothSubdivide()) { doc.actions.smoothSubdivideActive() },
                MenuItem.SEPARATOR,
                MenuItem(Ditto3dStrings.actionTrisToQuads(), shortcut = "Alt+J") {
                    Ditto3dBlenderDispatcher.runTopologyAction(doc, "tris-to-quads")
                },
            )
        },
    )
}

@Composable
private fun SculptActionButtons(doc: Ditto3dDocument) {
    val primaryBrushes = listOf(
        Triple(BrushKind.Draw, Icons.Pen, Ditto3dStrings.brushDraw()),
        Triple(BrushKind.Clay, Ditto3dActionIcons.brushClay, Ditto3dStrings.brushClay()),
        Triple(BrushKind.Inflate, Ditto3dActionIcons.brushInflate, Ditto3dStrings.brushInflate()),
        Triple(BrushKind.Smooth, Icons.Smooth, Ditto3dStrings.brushSmooth()),
        Triple(BrushKind.Grab, Ditto3dActionIcons.brushGrab, Ditto3dStrings.brushGrab()),
        Triple(BrushKind.Crease, Ditto3dActionIcons.brushCrease, Ditto3dStrings.brushCrease()),
        Triple(BrushKind.Flatten, Icons.Flatten, Ditto3dStrings.brushFlatten()),
        Triple(BrushKind.Pinch, Ditto3dActionIcons.brushPinch, Ditto3dStrings.brushPinch()),
        Triple(BrushKind.Simplify, Ditto3dActionIcons.brushSimplify, Ditto3dStrings.brushSimplify()),
        Triple(BrushKind.Mask, Ditto3dActionIcons.brushMask, Ditto3dStrings.brushMask()),
    )
    for ((kind, icon, label) in primaryBrushes) {
        BarIcon(icon, label, selected = doc.activeBrush == kind) { doc.studio.selectBrush(kind) }
    }
    BarMenuButton(
        tooltip = Ditto3dStrings.brushMore(),
        items = { extraSculptBrushItems(doc) },
    )
}

private fun extraSculptBrushItems(doc: Ditto3dDocument): List<MenuItem> = listOf(
    BrushKind.ClayStrips to Ditto3dStrings.brushClayStrips(),
    BrushKind.DrawSharp to Ditto3dStrings.brushDrawSharp(),
    BrushKind.Elastic to Ditto3dStrings.brushElastic(),
    BrushKind.SnakeHook to Ditto3dStrings.brushSnakeHook(),
    BrushKind.Scrape to Ditto3dStrings.brushScrape(),
    BrushKind.Fill to Ditto3dStrings.brushFill(),
    BrushKind.Layer to Ditto3dStrings.brushLayer(),
    BrushKind.Blob to Ditto3dStrings.brushBlob(),
    BrushKind.Twist to Ditto3dStrings.brushTwist(),
    BrushKind.Thumb to Ditto3dStrings.brushThumb(),
    BrushKind.Nudge to Ditto3dStrings.brushNudge(),
    BrushKind.SlideRelax to Ditto3dStrings.brushSlideRelax(),
    BrushKind.Cloth to Ditto3dStrings.brushCloth(),
    BrushKind.Pose to Ditto3dStrings.brushPose(),
).map { (kind, label) ->
    MenuItem(label = label, checked = doc.activeBrush == kind) { doc.studio.selectBrush(kind) }
}

@Composable
private fun PaintActionButtons(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    val tool = brush.tool
    BarIcon(Icons.Paint, Ditto3dStrings.paintToolBrush(), selected = tool == PaintToolKind.Brush) {
        doc.paint.updateBrush { it.copy(tool = PaintToolKind.Brush) }
    }
    BarIcon(Icons.Erase, Ditto3dStrings.paintToolEraser(), selected = tool == PaintToolKind.Eraser) {
        doc.paint.updateBrush { it.copy(tool = PaintToolKind.Eraser) }
    }
    BarIcon(Icons.Smooth, "Smudge", selected = tool == PaintToolKind.Smudge) {
        doc.paint.updateBrush { it.copy(tool = PaintToolKind.Smudge) }
    }
    BarIcon(Ditto3dActionIcons.polyFill, Ditto3dStrings.paintToolPolyFill(), selected = tool == PaintToolKind.PolygonFill) {
        doc.paint.updateBrush { it.copy(tool = PaintToolKind.PolygonFill) }
    }
    HoldMenuBarButton(
        icon = Ditto3dActionIcons.brushMask,
        tooltip = Ditto3dStrings.paintToolMask(),
        selected = tool == PaintToolKind.MaskPaint,
        onClick = { doc.paint.updateBrush { it.copy(tool = PaintToolKind.MaskPaint) } },
        items = {
            listOf(
                MenuItem(Ditto3dStrings.paintMaskPaintWhite(), checked = brush.maskPaintWhite) {
                    doc.paint.updateBrush { it.copy(tool = PaintToolKind.MaskPaint, maskPaintWhite = true) }
                },
                MenuItem(Ditto3dStrings.paintMaskPaintBlack(), checked = !brush.maskPaintWhite) {
                    doc.paint.updateBrush { it.copy(tool = PaintToolKind.MaskPaint, maskPaintWhite = false) }
                },
            )
        },
    )
    HoldMenuBarButton(
        icon = Icons.Spline,
        tooltip = Ditto3dStrings.paintToolParticle(),
        selected = tool == PaintToolKind.Particle,
        onClick = { doc.paint.updateBrush { it.copy(tool = PaintToolKind.Particle) } },
        items = {
            listOf(
                ParticleBrushKind.RainDrips to Ditto3dStrings.particleRain(),
                ParticleBrushKind.Leaks to Ditto3dStrings.particleLeaks(),
                ParticleBrushKind.Dust to Ditto3dStrings.particleDust(),
                ParticleBrushKind.Fracture to Ditto3dStrings.particleFracture(),
            ).map { (kind, label) ->
                MenuItem(label, checked = brush.particleKind == kind) {
                    doc.paint.updateBrush { it.copy(tool = PaintToolKind.Particle, particleKind = kind) }
                }
            }
        },
    )
    BarDivider()
    BarIcon(Icons.Search, Ditto3dStrings.paintToolEyedropper(), selected = tool == PaintToolKind.Eyedropper) {
        doc.paint.updateBrush { it.copy(tool = PaintToolKind.Eyedropper) }
    }
    BarDivider()
    BarIcon(
        Icons.Grid,
        "2D Texture Map View",
        selected = doc.texture2dViewMode != Texture2dViewMode.Hidden,
    ) {
        doc.texture2dViewMode = when (doc.texture2dViewMode) {
            Texture2dViewMode.Hidden -> Texture2dViewMode.Docked
            Texture2dViewMode.Docked -> Texture2dViewMode.Expanded
            Texture2dViewMode.Expanded -> Texture2dViewMode.Hidden
        }
    }
}
