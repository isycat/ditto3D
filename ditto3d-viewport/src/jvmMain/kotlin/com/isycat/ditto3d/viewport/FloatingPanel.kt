package com.isycat.ditto3d.viewport

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

enum class FloatingPanelSide { Left, Right }

/** Insets applied to HUD elements inside [Ditto3dViewport] so they never overlap floating panels or pills. */
data class ViewportHudInsets(val headsUpTop: Dp = 12.dp, val topEnd: Dp = 10.dp, val bottomStart: Dp = 12.dp, val bottomEnd: Dp = 10.dp)

/**
 * Translucent rounded panel floating over the full-bleed 3D viewport, matching `dittoCAD`'s
 * `FloatingSurface` + `FloatingPanel` (`12.dp` corners, `0.80` alpha surface, hairline border,
 * lavender accent title with subtle hover glow, collapse toggle, and resizable inner edge).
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
                    .clickable(titleHover.source, indication = null, onClick = onToggleCollapsed)
                    .pointerHoverIcon(PointerIcon.Hand)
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
private val RESIZE_HANDLE_WIDTH = 6.dp
private const val PANEL_ALPHA = 0.80f
private const val PANEL_BORDER_ALPHA = 0.65f
private const val TOP_PILL_ALPHA = 0.84f
private const val TOP_PILL_BORDER_ALPHA = 0.72f
private const val TITLE_GLOW_ALPHA = 0.06f
private const val GLOW_STOP = 0.55f
private val NO_GLOW = SolidColor(Color.Transparent)
