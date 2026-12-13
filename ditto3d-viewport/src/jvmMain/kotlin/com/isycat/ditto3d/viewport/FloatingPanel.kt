package com.isycat.ditto3d.viewport

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.rememberHover
import java.awt.Cursor
import kotlin.math.hypot

enum class FloatingPanelSide { Left, Right }

/**
 * Placement of a dockable floating panel matching `dittoCAD/Panels.kt`:
 * docked at Left or Right (top or bottom slot), or free-floating at [floatingAt] over the viewport.
 */
data class PanelPlacement(
    val side: FloatingPanelSide,
    val width: Dp,
    val collapsed: Boolean = false,
    val bottom: Boolean = false,
    val floatingAt: Offset? = null,
    val splitWeight: Float = 1f,
)

/** Live drag preview state while the user drags a panel header to re-dock or float it. */
data class PanelDragPreview(
    val panelKey: String,
    val startPointerInRoot: Offset,
    val pointerInRoot: Offset,
    val dockSide: FloatingPanelSide?,
    val dockBottom: Boolean,
) {
    val dragDelta: Offset get() = pointerInRoot - startPointerInRoot
}

/**
 * Stateful dock manager for draggable / dockable floating panels matching `dittoCAD`'s `PanelPlaces`.
 */
class PanelDockState(private val defaults: Map<String, PanelPlacement>) {
    private val map = mutableStateMapOf<String, PanelPlacement>().apply { putAll(defaults) }
    var dragPreview: PanelDragPreview? by mutableStateOf(null)
        private set

    fun placement(key: String): PanelPlacement = map[key] ?: defaults[key] ?: PanelPlacement(FloatingPanelSide.Left, 240.dp)

    fun toggleCollapsed(key: String) {
        val cur = placement(key)
        map[key] = cur.copy(collapsed = !cur.collapsed)
    }

    fun resizeWidth(key: String, width: Dp) {
        val cur = placement(key)
        if (cur.floatingAt == null) {
            // Keep all panels docked in the same side column aligned to one crisp unified width.
            for (k in map.keys.toList()) {
                val p = map[k] ?: continue
                if (p.floatingAt == null && p.side == cur.side) {
                    map[k] = p.copy(width = width)
                }
            }
        } else {
            map[key] = cur.copy(width = width)
        }
    }

    fun resizeSplit(topKey: String, bottomKey: String, deltaFraction: Float) {
        val top = placement(topKey)
        val bottom = placement(bottomKey)
        val total = (top.splitWeight + bottom.splitWeight).coerceAtLeast(MIN_SPLIT_WEIGHT * 2f)
        val minW = total * MIN_SPLIT_FRACTION
        val maxW = total - minW
        val nextTop = (top.splitWeight + deltaFraction * total).coerceIn(minW, maxW)
        val nextBottom = (total - nextTop).coerceAtLeast(minW)
        map[topKey] = top.copy(splitWeight = nextTop)
        map[bottomKey] = bottom.copy(splitWeight = nextBottom)
    }

    fun beginDrag(key: String, pointerInRoot: Offset, containerW: Float, containerH: Float) {
        dragPreview = computePreview(key, pointerInRoot, pointerInRoot, containerW, containerH)
    }

    fun updateDrag(key: String, pointerInRoot: Offset, containerW: Float, containerH: Float) {
        val start = dragPreview?.takeIf { it.panelKey == key }?.startPointerInRoot ?: pointerInRoot
        dragPreview = computePreview(key, start, pointerInRoot, containerW, containerH)
    }

    fun endDrag(key: String, pointerInRoot: Offset, containerW: Float, containerH: Float, grabOffset: Offset) {
        val start = dragPreview?.takeIf { it.panelKey == key }?.startPointerInRoot ?: pointerInRoot
        val preview = computePreview(key, start, pointerInRoot, containerW, containerH)
        dragPreview = null
        val cur = placement(key)
        map[key] = if (preview.dockSide != null) {
            cur.copy(side = preview.dockSide, bottom = preview.dockBottom, floatingAt = null)
        } else {
            val fx = (pointerInRoot.x - grabOffset.x).coerceIn(8f, (containerW - 120f).coerceAtLeast(8f))
            val fy = (pointerInRoot.y - grabOffset.y).coerceIn(8f, (containerH - 60f).coerceAtLeast(8f))
            cur.copy(floatingAt = Offset(fx, fy))
        }
    }

    fun resetAll() {
        dragPreview = null
        map.clear()
        map.putAll(defaults)
    }

    private fun computePreview(key: String, startPt: Offset, pt: Offset, containerW: Float, containerH: Float): PanelDragPreview {
        val edgeZone = (containerW * DOCK_EDGE_FRACTION).coerceIn(MIN_DOCK_ZONE_PX, MAX_DOCK_ZONE_PX)
        val dockSide = when {
            pt.x <= edgeZone -> FloatingPanelSide.Left
            pt.x >= containerW - edgeZone -> FloatingPanelSide.Right
            else -> null
        }
        val dockBottom = pt.y > containerH * HALF_HEIGHT
        return PanelDragPreview(
            panelKey = key,
            startPointerInRoot = startPt,
            pointerInRoot = pt,
            dockSide = dockSide,
            dockBottom = dockBottom,
        )
    }

    private companion object {
        const val DOCK_EDGE_FRACTION = 0.18f
        const val MIN_DOCK_ZONE_PX = 140f
        const val MAX_DOCK_ZONE_PX = 280f
        const val HALF_HEIGHT = 0.5f
        const val MIN_SPLIT_WEIGHT = 0.2f
        const val MIN_SPLIT_FRACTION = 0.16f
    }
}

/** Insets applied to HUD elements inside [Ditto3dViewport] so they never overlap floating panels or pills. */
data class ViewportHudInsets(val headsUpTop: Dp = 12.dp, val topEnd: Dp = 10.dp, val bottomStart: Dp = 12.dp, val bottomEnd: Dp = 10.dp)

/**
 * Translucent rounded dockable panel floating over the full-bleed 3D viewport, matching `dittoCAD`'s
 * `FloatingSurface` + `FloatingPanel` (`12.dp` corners, `0.80` alpha surface, hairline border,
 * lavender accent title with subtle hover glow, click-to-collapse, drag-header to re-dock or float,
 * and resizable edge).
 */
@Composable
fun DittoFloatingPanel(
    title: String,
    side: FloatingPanelSide,
    width: Dp,
    collapsed: Boolean,
    onToggleCollapsed: () -> Unit,
    onResizeWidth: (Dp) -> Unit,
    modifier: Modifier = Modifier,
    minWidth: Dp = 196.dp,
    maxWidth: Dp = 440.dp,
    onHeaderDragStart: ((startRoot: Offset, localGrab: Offset) -> Unit)? = null,
    onHeaderDragMove: ((pointerInRoot: Offset) -> Unit)? = null,
    onHeaderDragEnd: ((pointerInRoot: Offset) -> Unit)? = null,
    headerActions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val density = LocalDensity.current
    val shape = RoundedCornerShape(PANEL_RADIUS)
    val titleHover = rememberHover()
    val glow = if (titleHover.hovered) {
        Brush.verticalGradient(0f to colors.accent.copy(alpha = TITLE_GLOW_ALPHA), GLOW_STOP to Color.Transparent)
    } else {
        NO_GLOW
    }
    val surfaceBg = colors.panel.copy(alpha = PANEL_ALPHA)
    val borderCol = colors.borderStrong.copy(alpha = PANEL_BORDER_ALPHA)

    var headerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var pressLocal by remember { mutableStateOf(Offset.Zero) }
    var pressRoot by remember { mutableStateOf(Offset.Zero) }
    var lastRoot by remember { mutableStateOf(Offset.Zero) }
    var draggingHeader by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .width(width)
            .graphicsLayer()
            .clip(shape)
            .background(surfaceBg, shape)
            .border(1.dp, borderCol, shape),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PANEL_HEADER_HEIGHT)
                    .onGloballyPositioned { headerCoords = it }
                    .background(glow)
                    .hoverable(titleHover.source)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .canvasPointerDrag(
                        onPress = { s ->
                            val local = Offset(s.x, s.y)
                            val root = headerCoords?.localToRoot(local) ?: local
                            pressLocal = local
                            pressRoot = root
                            lastRoot = root
                            draggingHeader = false
                        },
                        onDrag = { s ->
                            val local = Offset(s.x, s.y)
                            val root = headerCoords?.localToRoot(local) ?: local
                            if (!draggingHeader && onHeaderDragStart != null &&
                                hypot(root.x - pressRoot.x, root.y - pressRoot.y) > HEADER_DRAG_SLOP_PX
                            ) {
                                draggingHeader = true
                                onHeaderDragStart(pressRoot, pressLocal)
                            }
                            if (draggingHeader) {
                                onHeaderDragMove?.invoke(root)
                            }
                            lastRoot = root
                        },
                        onRelease = {
                            if (draggingHeader) {
                                draggingHeader = false
                                onHeaderDragEnd?.invoke(lastRoot)
                            } else {
                                onToggleCollapsed()
                            }
                        },
                    )
                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Label(
                    text = title,
                    style = type.heading,
                    color = colors.accent,
                    modifier = Modifier.weight(1f),
                )
                if (!collapsed) headerActions()
                Icon(
                    icon = Icons.ChevronDown,
                    size = 14.dp,
                    tint = colors.textSecondary,
                    modifier = Modifier.rotate(if (collapsed) 0f else CHEVRON_FLIP_DEG),
                )
            }
            if (!collapsed) {
                content()
            }
        }
        if (!collapsed) {
            val edgeAlign = if (side == FloatingPanelSide.Right) Alignment.CenterStart else Alignment.CenterEnd
            val resizeDir = if (side == FloatingPanelSide.Right) -1f else 1f
            var pressX by remember { mutableFloatStateOf(0f) }
            Box(
                modifier = Modifier
                    .align(edgeAlign)
                    .width(RESIZE_HANDLE_WIDTH)
                    .fillMaxHeight()
                    .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
                    .canvasPointerDrag(
                        onPress = { s -> pressX = s.x },
                        onDrag = { s ->
                            val deltaDp = with(density) { ((s.x - pressX) * resizeDir).toDp() }
                            onResizeWidth((width + deltaDp).coerceIn(minWidth, maxWidth))
                        },
                    ),
            )
        }
    }
}

/**
 * Compact floating translucent pill anchored at top-center over the full-bleed viewport,
 * replacing rigid opaque full-width header strips so the 3D scene reaches edge-to-edge.
 */
@Composable
fun DittoFloatingTopPill(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(PANEL_RADIUS)
    Row(
        modifier = modifier
            .height(TOP_PILL_HEIGHT)
            .graphicsLayer()
            .clip(shape)
            .background(colors.panelRaised.copy(alpha = TOP_PILL_ALPHA), shape)
            .border(1.dp, colors.borderStrong.copy(alpha = TOP_PILL_BORDER_ALPHA), shape)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

val FLOATING_PANEL_GAP = 10.dp
private val PANEL_RADIUS = 12.dp
private val PANEL_HEADER_HEIGHT = 36.dp
private val TOP_PILL_HEIGHT = 34.dp
private val RESIZE_HANDLE_WIDTH = 8.dp
private const val HEADER_DRAG_SLOP_PX = 6f
private const val PANEL_ALPHA = 0.80f
private const val PANEL_BORDER_ALPHA = 0.65f
private const val TOP_PILL_ALPHA = 0.84f
private const val TOP_PILL_BORDER_ALPHA = 0.72f
private const val TITLE_GLOW_ALPHA = 0.06f
private const val GLOW_STOP = 0.55f
private const val CHEVRON_FLIP_DEG = 180f
private val NO_GLOW = SolidColor(Color.Transparent)
