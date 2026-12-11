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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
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
)

/** Live drag preview state while the user drags a panel header to re-dock or float it. */
data class PanelDragPreview(val panelKey: String, val pointerInRoot: Offset, val dockSide: FloatingPanelSide?, val dockBottom: Boolean)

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
        map[key] = cur.copy(width = width)
    }

    fun beginDrag(key: String, pointerInRoot: Offset, containerW: Float, containerH: Float) {
        dragPreview = computePreview(key, pointerInRoot, containerW, containerH)
    }

    fun updateDrag(key: String, pointerInRoot: Offset, containerW: Float, containerH: Float) {
        dragPreview = computePreview(key, pointerInRoot, containerW, containerH)
    }

    fun endDrag(key: String, pointerInRoot: Offset, containerW: Float, containerH: Float, grabOffset: Offset) {
        val preview = computePreview(key, pointerInRoot, containerW, containerH)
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

    private fun computePreview(key: String, pt: Offset, containerW: Float, containerH: Float): PanelDragPreview {
        val edgeZone = (containerW * DOCK_EDGE_FRACTION).coerceIn(MIN_DOCK_ZONE_PX, MAX_DOCK_ZONE_PX)
        val dockSide = when {
            pt.x <= edgeZone -> FloatingPanelSide.Left
            pt.x >= containerW - edgeZone -> FloatingPanelSide.Right
            else -> null
        }
        val dockBottom = pt.y > containerH * HALF_HEIGHT
        return PanelDragPreview(panelKey = key, pointerInRoot = pt, dockSide = dockSide, dockBottom = dockBottom)
    }

    private companion object {
        const val DOCK_EDGE_FRACTION = 0.18f
        const val MIN_DOCK_ZONE_PX = 140f
        const val MAX_DOCK_ZONE_PX = 280f
        const val HALF_HEIGHT = 0.5f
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
    onHeaderDragStart: ((localGrab: Offset) -> Unit)? = null,
    onHeaderDragDelta: ((dx: Float, dy: Float) -> Unit)? = null,
    onHeaderDragEnd: (() -> Unit)? = null,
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

    var pressPos by remember { mutableStateOf(Offset.Zero) }
    var lastPos by remember { mutableStateOf(Offset.Zero) }
    var draggingHeader by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .width(width)
            .clip(shape)
            .background(surfaceBg, shape)
            .border(1.dp, borderCol, shape),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PANEL_HEADER_HEIGHT)
                    .background(glow)
                    .hoverable(titleHover.source)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .canvasPointerDrag(
                        onPress = { s ->
                            pressPos = Offset(s.x, s.y)
                            lastPos = pressPos
                            draggingHeader = false
                        },
                        onDrag = { s ->
                            val cur = Offset(s.x, s.y)
                            if (!draggingHeader && onHeaderDragStart != null &&
                                hypot(cur.x - pressPos.x, cur.y - pressPos.y) > HEADER_DRAG_SLOP_PX
                            ) {
                                draggingHeader = true
                                onHeaderDragStart(pressPos)
                            }
                            if (draggingHeader) {
                                onHeaderDragDelta?.invoke(cur.x - lastPos.x, cur.y - lastPos.y)
                            }
                            lastPos = cur
                        },
                        onRelease = {
                            if (draggingHeader) {
                                draggingHeader = false
                                onHeaderDragEnd?.invoke()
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
                    icon = if (collapsed) Icons.ChevronDown else Icons.Up,
                    size = 14.dp,
                    tint = colors.textSecondary,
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
private val NO_GLOW = SolidColor(Color.Transparent)
