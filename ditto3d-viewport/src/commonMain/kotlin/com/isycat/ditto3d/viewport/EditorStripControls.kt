package com.isycat.ditto3d.viewport

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import toolkit.ui.Icon
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.rememberHover

private val STRIP_RADIUS = 5.dp
private val INDICATOR_HEIGHT = 2.dp

/**
 * Calm, frameless flat mode tab matching `dittoCAD` / `moonshine` top bar styling:
 * zero box border, zero solid-fill button block; crisp text with a `2.dp` lavender underline when active.
 */
@Composable
fun FlatModeTab(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val bg = when {
        hover.hovered && !selected -> colors.hover
        else -> Color.Transparent
    }
    val fg = when {
        selected -> colors.text
        hover.hovered -> colors.text
        else -> colors.textMuted
    }

    val accentColor = colors.accent
    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(bg)
            .drawBehind {
                if (selected) {
                    val h = INDICATOR_HEIGHT.toPx()
                    drawRect(color = accentColor, topLeft = Offset(0f, size.height - h), size = Size(size.width, h))
                }
            }
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Reserve the bold selected width invisibly so switching modes never jiggles tab positions.
        Label(label, style = type.heading, color = fg, modifier = Modifier.alpha(0f))
        Label(label, style = if (selected) type.heading else type.body, color = fg)
    }
}

/**
 * Compact borderless dropdown trigger for the right half of the top pill bar (`Add | Mesh | Sculpt | UV | Rig`),
 * visually harmonized with [FlatModeTab] and opening a themed [ActionBarPopupMenu] directly underneath.
 */
@Composable
fun FlatMenuTab(
    label: String,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    showLabel: Boolean = true,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(STRIP_RADIUS)
    val bg = when {
        open -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    val fg = when {
        open -> colors.accent
        hover.hovered -> colors.text
        else -> colors.textSecondary
    }
    DittoHoverTooltip(tooltip = if (showLabel) null else label) {
        Row(
            modifier = modifier
                .height(26.dp)
                .clip(shape)
                .background(bg)
                .hoverable(hover.source)
                .clickable(hover.source, indication = null, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = if (showLabel) 8.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (showLabel) 4.dp else 2.dp),
        ) {
            if (icon != null) {
                Icon(icon, size = 14.dp, tint = fg)
            }
            if (showLabel || icon == null) {
                Label(label, style = type.small, color = fg)
            }
            Icon(toolkit.ui.Icons.ChevronDown, size = 10.dp, tint = fg)
        }
    }
}

/**
 * Borderless segmented control group matching `dittoCAD`'s clean top-pill toggles:
 * sits flat inside [DittoFloatingTopPill] with ZERO nested outer border box, using a crisp
 * `colors.selection` fill + `colors.accent` label on the active segment.
 */
@Composable
fun FlatSegmentedRail(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier.height(26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

@Composable
fun FlatSegmentItem(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(STRIP_RADIUS)
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    val fg = when {
        selected -> colors.accent
        hover.hovered -> colors.text
        else -> colors.textMuted
    }
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .clip(shape)
            .background(bg)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(label, style = if (selected) type.heading else type.small, color = fg)
    }
}

/**
 * Calm borderless action button for the single-row top header bar (no clunky stacked button boxes).
 */
@Composable
fun FlatStripAction(label: String, icon: ImageVector? = null, accent: Boolean = false, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(STRIP_RADIUS)
    val bg = if (hover.hovered) colors.hover else Color.Transparent
    val fg = when {
        accent -> colors.accent
        hover.hovered -> colors.text
        else -> colors.textSecondary
    }
    Row(
        modifier = Modifier
            .height(24.dp)
            .clip(shape)
            .background(bg)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, size = 13.dp, tint = fg)
            Spacer(Modifier.width(5.dp))
        }
        Label(label, style = type.small, color = fg)
    }
}
