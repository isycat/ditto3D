package com.isycat.ditto3d.viewport

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.LocalType
import toolkit.ui.Metrics
import toolkit.ui.rememberHover

private const val TOOLTIP_DELAY_MS = 320L
private const val TOOLTIP_MAX_LIFETIME_MS = 8_000L
private val DEFAULT_LABEL_WIDTH = 112.dp
private val TOOLTIP_CORNER = 6.dp
private val TOOLTIP_MAX_WIDTH = 248.dp
private val TOOLTIP_GAP = 8.dp
private val TOOLTIP_EDGE_MARGIN = 6.dp

/** Shared counter incremented on any pointer press or scroll so tooltips never stick on screen. */
class TooltipDismissBus {
    var epoch by mutableIntStateOf(0)
        private set

    fun dismissAll() {
        epoch++
    }
}

val LocalTooltipDismissBus = compositionLocalOf<TooltipDismissBus?> { null }

/**
 * Places a tooltip strictly OUTSIDE [anchorBounds] (above when space permits, otherwise below)
 * so the popup NEVER spawns under the cursor and can NEVER trigger an enter/exit flicker loop.
 */
private class NonOverlappingTooltipPositionProvider(private val gapPx: Int, private val edgeMarginPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val aboveY = anchorBounds.top - popupContentSize.height - gapPx
        val belowY = anchorBounds.bottom + gapPx
        val y = when {
            aboveY >= edgeMarginPx -> aboveY
            belowY + popupContentSize.height <= windowSize.height - edgeMarginPx -> belowY
            else -> aboveY.coerceIn(edgeMarginPx, (windowSize.height - popupContentSize.height - edgeMarginPx).coerceAtLeast(edgeMarginPx))
        }
        val maxX = (windowSize.width - popupContentSize.width - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val x = anchorBounds.left.coerceIn(edgeMarginPx, maxX)
        return IntOffset(x, y)
    }
}

/**
 * Wraps any label or control in a themed hover tooltip popup (`Ditto3dTheme`, non-focusable)
 * positioned strictly clear of the anchor so it never flickers under the pointer or sticks open.
 */
@Composable
fun DittoHoverTooltip(tooltip: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (tooltip.isNullOrBlank()) {
        Box(modifier) { content() }
        return
    }
    val hover = rememberHover()
    val isHovered = hover.hovered
    val dismissBus = LocalTooltipDismissBus.current
    val dismissEpoch = dismissBus?.epoch ?: 0
    var visible by remember { mutableStateOf(false) }
    var dismissedAtEpoch by remember { mutableIntStateOf(-1) }
    val density = LocalDensity.current
    val posProvider = remember(density) {
        with(density) {
            NonOverlappingTooltipPositionProvider(TOOLTIP_GAP.roundToPx(), TOOLTIP_EDGE_MARGIN.roundToPx())
        }
    }

    LaunchedEffect(dismissEpoch) {
        if (visible) {
            visible = false
            dismissedAtEpoch = dismissEpoch
        }
    }

    LaunchedEffect(isHovered, dismissEpoch) {
        if (isHovered && dismissedAtEpoch != dismissEpoch) {
            delay(TOOLTIP_DELAY_MS)
            visible = true
            delay(TOOLTIP_MAX_LIFETIME_MS)
            visible = false
        } else {
            visible = false
            if (!isHovered) dismissedAtEpoch = -1
        }
    }

    DisposableEffect(Unit) {
        onDispose { visible = false }
    }

    Box(modifier.hoverable(hover.source)) {
        content()
        if (visible) {
            Popup(
                popupPositionProvider = posProvider,
                onDismissRequest = { visible = false },
                properties = PopupProperties(focusable = false),
            ) {
                Ditto3dTheme {
                    val colors = LocalColors.current
                    val type = LocalType.current
                    val shape = RoundedCornerShape(TOOLTIP_CORNER)
                    Box(
                        modifier = Modifier
                            .shadow(6.dp, shape)
                            .background(colors.panelRaised, shape)
                            .border(1.dp, colors.borderStrong, shape)
                            .widthIn(max = TOOLTIP_MAX_WIDTH)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Label(
                            text = tooltip,
                            style = type.small,
                            color = colors.text,
                            maxLines = 4,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Inspector property row matching `toolkit.ui.FieldRow`'s label column width while displaying
 * a crisp themed explanation tooltip whenever the user hovers the property name.
 */
@Composable
fun TippedFieldRow(label: String, tooltip: String?, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val labelWidth = LocalLabelColumn.current?.width ?: DEFAULT_LABEL_WIDTH
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = Metrics.rowHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DittoHoverTooltip(
            tooltip = tooltip,
            modifier = Modifier.width(labelWidth).padding(end = 8.dp),
        ) {
            Label(
                text = label,
                style = type.body,
                color = colors.textSecondary,
                maxLines = 1,
            )
        }
        content()
    }
}
