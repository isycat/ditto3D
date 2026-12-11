package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.viewport.DittoFloatingPanel
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.FloatingPanelSide
import com.isycat.ditto3d.viewport.PanelDockState
import com.isycat.ditto3d.viewport.PanelDragPreview
import com.isycat.ditto3d.viewport.PanelPlacement
import toolkit.ui.LabelColumn
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.ScrollColumn
import kotlin.math.roundToInt

internal const val PANEL_KEY_HIERARCHY = "hierarchy"
internal const val PANEL_KEY_INSPECTOR = "inspector"
internal const val PANEL_KEY_PAINT_BRUSH = "paint-brush"
internal const val PANEL_KEY_PAINT_LAYERS = "paint-layers"

private val DEFAULT_LEFT_WIDTH = 224.dp
private val DEFAULT_BRUSH_WIDTH = 286.dp
private val DEFAULT_RIGHT_WIDTH = 316.dp
private val MAX_FLOAT_HEIGHT = 560.dp
private val DROP_ZONE_WIDTH = 220.dp
private val DROP_ZONE_RADIUS = 12.dp

internal data class DockablePanelSpec(val key: String, val title: String, val content: @Composable ColumnScope.() -> Unit)

internal fun createDefaultPanelDock(): PanelDockState = PanelDockState(
    mapOf(
        PANEL_KEY_HIERARCHY to PanelPlacement(FloatingPanelSide.Left, DEFAULT_LEFT_WIDTH, bottom = false),
        PANEL_KEY_INSPECTOR to PanelPlacement(FloatingPanelSide.Right, DEFAULT_RIGHT_WIDTH, bottom = false),
        PANEL_KEY_PAINT_BRUSH to PanelPlacement(FloatingPanelSide.Left, DEFAULT_BRUSH_WIDTH, bottom = true),
        PANEL_KEY_PAINT_LAYERS to PanelPlacement(FloatingPanelSide.Right, DEFAULT_RIGHT_WIDTH, bottom = false),
    ),
)

internal fun dockedEdgeInset(dock: PanelDockState, panels: List<DockablePanelSpec>, side: FloatingPanelSide): Dp {
    val maxWidth = panels
        .map { dock.placement(it.key) }
        .filter { it.floatingAt == null && it.side == side && !it.collapsed }
        .maxOfOrNull { it.width }
    return if (maxWidth == null) FLOATING_PANEL_GAP else maxWidth + FLOATING_PANEL_GAP * 2
}

@Composable
internal fun BoxScope.PanelDockOverlay(dock: PanelDockState, panels: List<DockablePanelSpec>, rootSize: IntSize) {
    val leftPanels = panels.filter {
        val p = dock.placement(it.key)
        p.floatingAt == null && p.side == FloatingPanelSide.Left
    }.sortedBy { if (dock.placement(it.key).bottom) 1 else 0 }

    val rightPanels = panels.filter {
        val p = dock.placement(it.key)
        p.floatingAt == null && p.side == FloatingPanelSide.Right
    }.sortedBy { if (dock.placement(it.key).bottom) 1 else 0 }

    val floatingPanels = panels.filter { dock.placement(it.key).floatingAt != null }

    if (leftPanels.isNotEmpty()) {
        DockedSideColumn(
            dock = dock,
            panels = leftPanels,
            rootSize = rootSize,
            modifier = Modifier.align(Alignment.TopStart).fillMaxHeight().padding(FLOATING_PANEL_GAP),
        )
    }
    if (rightPanels.isNotEmpty()) {
        DockedSideColumn(
            dock = dock,
            panels = rightPanels,
            rootSize = rootSize,
            modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight().padding(FLOATING_PANEL_GAP),
        )
    }
    for (spec in floatingPanels) {
        val p = dock.placement(spec.key)
        val pos = p.floatingAt ?: Offset.Zero
        DraggableDockPanel(
            dock = dock,
            spec = spec,
            placement = p,
            rootSize = rootSize,
            modifier = Modifier
                .offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                .then(if (p.collapsed) Modifier else Modifier.heightIn(max = MAX_FLOAT_HEIGHT)),
        )
    }
    dock.dragPreview?.let { preview ->
        DockDropZoneOverlay(preview = preview, rootSize = rootSize)
    }
}

@Composable
private fun DockedSideColumn(dock: PanelDockState, panels: List<DockablePanelSpec>, rootSize: IntSize, modifier: Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(FLOATING_PANEL_GAP)) {
        for (spec in panels) {
            val p = dock.placement(spec.key)
            val panelMod = if (p.collapsed) Modifier else Modifier.weight(1f)
            DraggableDockPanel(dock = dock, spec = spec, placement = p, rootSize = rootSize, modifier = panelMod)
        }
    }
}

@Composable
private fun DraggableDockPanel(
    dock: PanelDockState,
    spec: DockablePanelSpec,
    placement: PanelPlacement,
    rootSize: IntSize,
    modifier: Modifier,
) {
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var dragPointer by remember { mutableStateOf(Offset.Zero) }
    var grabOffset by remember { mutableStateOf(Offset.Zero) }

    DittoFloatingPanel(
        title = spec.title,
        side = placement.side,
        width = placement.width,
        collapsed = placement.collapsed,
        onToggleCollapsed = { dock.toggleCollapsed(spec.key) },
        onResizeWidth = { dock.resizeWidth(spec.key, it) },
        onHeaderDragStart = { localGrab ->
            grabOffset = localGrab
            dragPointer = rootOrigin + localGrab
            dock.beginDrag(spec.key, dragPointer, rootSize.width.toFloat(), rootSize.height.toFloat())
        },
        onHeaderDragDelta = { dx, dy ->
            dragPointer = Offset(dragPointer.x + dx, dragPointer.y + dy)
            dock.updateDrag(spec.key, dragPointer, rootSize.width.toFloat(), rootSize.height.toFloat())
        },
        onHeaderDragEnd = {
            dock.endDrag(spec.key, dragPointer, rootSize.width.toFloat(), rootSize.height.toFloat(), grabOffset)
        },
        modifier = modifier.onGloballyPositioned { coords -> rootOrigin = coords.positionInRoot() },
        content = spec.content,
    )
}

@Composable
private fun BoxScope.DockDropZoneOverlay(preview: PanelDragPreview, rootSize: IntSize) {
    val side = preview.dockSide ?: return
    val colors = LocalColors.current
    val shape = RoundedCornerShape(DROP_ZONE_RADIUS)
    val align = when {
        side == FloatingPanelSide.Left && !preview.dockBottom -> Alignment.TopStart
        side == FloatingPanelSide.Left && preview.dockBottom -> Alignment.BottomStart
        side == FloatingPanelSide.Right && !preview.dockBottom -> Alignment.TopEnd
        else -> Alignment.BottomEnd
    }
    val halfH = ((rootSize.height * 0.46f).roundToInt()).coerceAtLeast(160)
    Box(
        modifier = Modifier
            .align(align)
            .padding(FLOATING_PANEL_GAP)
            .width(DROP_ZONE_WIDTH)
            .height(with(androidx.compose.ui.platform.LocalDensity.current) { halfH.toDp() })
            .background(colors.accent.copy(alpha = 0.14f), shape)
            .border(1.5.dp, colors.accent.copy(alpha = 0.72f), shape),
    )
}

@Composable
internal fun InspectorScrollContainer(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    var labelWidth by remember { mutableStateOf(112.dp) }
    val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 96.0..180.0) { labelWidth = it } }
    CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
        ScrollColumn(modifier, Modifier.padding(top = 0.dp, bottom = 8.dp), content = content)
    }
}
