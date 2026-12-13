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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.LocalType
import toolkit.ui.Metrics
import toolkit.ui.rememberHover

private const val TOOLTIP_DELAY_MS = 280L
private val DEFAULT_LABEL_WIDTH = 112.dp
private val TOOLTIP_CORNER = 6.dp
private val TOOLTIP_MAX_WIDTH = 248.dp
private val TOOLTIP_OFFSET_Y = 26.dp

/**
 * Wraps any label or control in a themed hover tooltip popup (`Ditto3dTheme`, non-focusable)
 * that appears after hovering briefly and never steals keyboard focus.
 */
@Composable
fun DittoHoverTooltip(tooltip: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (tooltip.isNullOrBlank()) {
        Box(modifier) { content() }
        return
    }
    val hover = rememberHover()
    val isHovered = hover.hovered
    var visible by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val yOffsetPx = with(density) { TOOLTIP_OFFSET_Y.roundToPx() }

    LaunchedEffect(isHovered) {
        if (isHovered) {
            delay(TOOLTIP_DELAY_MS)
            visible = true
        } else {
            visible = false
        }
    }

    Box(modifier.hoverable(hover.source)) {
        content()
        if (visible) {
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, -yOffsetPx),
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
