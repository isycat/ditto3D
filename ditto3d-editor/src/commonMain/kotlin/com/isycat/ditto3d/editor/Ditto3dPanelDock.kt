package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.isycat.ditto3d.viewport.DittoFloatingPanel
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.FloatingPanelSide
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.PanelDockState
import com.isycat.ditto3d.viewport.PanelDragPreview
import com.isycat.ditto3d.viewport.PanelPlacement
import com.isycat.ditto3d.viewport.canvasPointerDrag
import com.isycat.ditto3d.viewport.verticalResizeCursor
import toolkit.ui.LabelColumn
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.rememberHover
import kotlin.math.roundToInt

internal const val PANEL_KEY_HIERARCHY = "hierarchy"
internal const val PANEL_KEY_INSPECTOR = "inspector"
internal const val PANEL_KEY_TOOL = "tool"
internal const val PANEL_KEY_PAINT_BRUSH = "paint-brush"
internal const val PANEL_KEY_PAINT_LAYERS = "paint-layers"
internal const val PANEL_KEY_SKELETON = "skeleton"

private val DEFAULT_LEFT_WIDTH = 224.dp
private val DEFAULT_RIGHT_WIDTH = 316.dp
private val MAX_FLOAT_HEIGHT = 560.dp
private val DROP_ZONE_WIDTH = 220.dp
private val DROP_ZONE_RADIUS = 12.dp
private const val DOCK_Z = 1f
private const val FLOAT_Z = 2f
private const val DROP_ZONE_Z = 5f
private const val DRAG_Z = 10f
private const val DRAG_SHADOW_PX = 18f
private const val DRAG_ALPHA = 0.94f

internal data class DockablePanelSpec(val key: String, val title: String, val content: @Composable ColumnScope.() -> Unit)

internal fun createDefaultPanelDock(): PanelDockState = PanelDockState(
    mapOf(
        PANEL_KEY_HIERARCHY to PanelPlacement(FloatingPanelSide.Left, DEFAULT_LEFT_WIDTH, bottom = false),
        PANEL_KEY_SKELETON to PanelPlacement(FloatingPanelSide.Left, DEFAULT_LEFT_WIDTH, bottom = true),
        PANEL_KEY_INSPECTOR to PanelPlacement(FloatingPanelSide.Right, DEFAULT_RIGHT_WIDTH, bottom = false),
        PANEL_KEY_TOOL to PanelPlacement(FloatingPanelSide.Right, DEFAULT_RIGHT_WIDTH, bottom = true),
        PANEL_KEY_PAINT_BRUSH to PanelPlacement(FloatingPanelSide.Right, DEFAULT_RIGHT_WIDTH, bottom = false),
        PANEL_KEY_PAINT_LAYERS to PanelPlacement(FloatingPanelSide.Right, DEFAULT_RIGHT_WIDTH, bottom = true),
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
    val draggedKey = dock.dragPreview?.panelKey

    if (leftPanels.isNotEmpty()) {
        val leftZ = if (leftPanels.any { it.key == draggedKey }) DRAG_Z else DOCK_Z
        DockedSideColumn(
            dock = dock,
            panels = leftPanels,
            rootSize = rootSize,
            modifier = Modifier.align(Alignment.TopStart).zIndex(leftZ).fillMaxHeight().padding(FLOATING_PANEL_GAP),
        )
    }
    if (rightPanels.isNotEmpty()) {
        val rightZ = if (rightPanels.any { it.key == draggedKey }) DRAG_Z else DOCK_Z
        DockedSideColumn(
            dock = dock,
            panels = rightPanels,
            rootSize = rootSize,
            modifier = Modifier.align(Alignment.TopEnd).zIndex(rightZ).fillMaxHeight().padding(FLOATING_PANEL_GAP),
        )
    }
    for (spec in floatingPanels) {
        key(spec.key) {
            val p = dock.placement(spec.key)
            val pos = p.floatingAt ?: Offset.Zero
            val panelZ = if (spec.key == draggedKey) DRAG_Z else FLOAT_Z
            DraggableDockPanel(
                dock = dock,
                spec = spec,
                placement = p,
                rootSize = rootSize,
                modifier = Modifier
                    .zIndex(panelZ)
                    .offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                    .then(if (p.collapsed) Modifier else Modifier.heightIn(max = MAX_FLOAT_HEIGHT)),
            )
        }
    }
    dock.dragPreview?.let { preview ->
        DockDropZoneOverlay(preview = preview, rootSize = rootSize)
    }
}

@Composable
private fun DockedSideColumn(dock: PanelDockState, panels: List<DockablePanelSpec>, rootSize: IntSize, modifier: Modifier) {
    val unifiedWidth = panels.maxOf { dock.placement(it.key).width }
    var colHeightPx by remember { mutableFloatStateOf(1f) }
    Column(
        modifier = modifier.onSizeChanged { colHeightPx = it.height.toFloat().coerceAtLeast(1f) },
        verticalArrangement = Arrangement.Top,
    ) {
        panels.forEachIndexed { idx, spec ->
            val p = dock.placement(spec.key).copy(width = unifiedWidth)
            key(spec.key) {
                val panelMod = if (p.collapsed) Modifier else Modifier.weight(p.splitWeight.coerceAtLeast(0.15f))
                DraggableDockPanel(dock = dock, spec = spec, placement = p, rootSize = rootSize, modifier = panelMod)
            }
            if (idx < panels.lastIndex) {
                val nextSpec = panels[idx + 1]
                val nextP = dock.placement(nextSpec.key)
                if (!p.collapsed && !nextP.collapsed) {
                    DockedSplitResizeHandle(
                        width = unifiedWidth,
                        onDragPx = { dy -> dock.resizeSplit(spec.key, nextSpec.key, dy / colHeightPx) },
                    )
                } else {
                    Spacer(Modifier.height(FLOATING_PANEL_GAP))
                }
            }
        }
    }
}

@Composable
private fun DockedSplitResizeHandle(width: Dp, onDragPx: (Float) -> Unit) {
    val colors = LocalColors.current
    val hover = rememberHover()
    var lastY by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(width)
            .height(FLOATING_PANEL_GAP)
            .hoverable(hover.source)
            .pointerHoverIcon(verticalResizeCursor)
            .canvasPointerDrag(
                onPress = { s ->
                    lastY = s.y
                    dragging = true
                },
                onDrag = { s ->
                    val dy = s.y - lastY
                    lastY = s.y
                    if (dy != 0f) onDragPx(dy)
                },
                onRelease = { dragging = false },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (hover.hovered || dragging) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(2.dp)
                    .background(colors.accent.copy(alpha = if (dragging) 0.95f else 0.72f), RoundedCornerShape(1.dp)),
            )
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
    var grabOffset by remember { mutableStateOf(Offset.Zero) }
    val activeDrag = dock.dragPreview?.takeIf { it.panelKey == spec.key }
    val dragTransformMod = if (activeDrag != null) {
        val delta = activeDrag.dragDelta
        Modifier.zIndex(DRAG_Z).graphicsLayer {
            translationX = delta.x
            translationY = delta.y
            shadowElevation = DRAG_SHADOW_PX
            alpha = DRAG_ALPHA
        }
    } else {
        Modifier
    }

    DittoFloatingPanel(
        title = spec.title,
        side = placement.side,
        width = placement.width,
        collapsed = placement.collapsed,
        onToggleCollapsed = { dock.toggleCollapsed(spec.key) },
        onResizeWidth = { dock.resizeWidth(spec.key, it) },
        onHeaderDragStart = { startRoot, localGrab ->
            grabOffset = localGrab
            dock.beginDrag(spec.key, startRoot, rootSize.width.toFloat(), rootSize.height.toFloat())
        },
        onHeaderDragMove = { pointerInRoot ->
            dock.updateDrag(spec.key, pointerInRoot, rootSize.width.toFloat(), rootSize.height.toFloat())
        },
        onHeaderDragEnd = { pointerInRoot ->
            dock.endDrag(spec.key, pointerInRoot, rootSize.width.toFloat(), rootSize.height.toFloat(), grabOffset)
        },
        modifier = modifier.then(dragTransformMod),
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
            .zIndex(DROP_ZONE_Z)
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
        HintedScrollColumn(modifier, Modifier.padding(top = 0.dp, bottom = 8.dp), content = content)
    }
}
