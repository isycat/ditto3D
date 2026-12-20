package com.isycat.ditto3d.viewport

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.rememberHover

private val MENU_CORNER = 10.dp
private val ROW_CORNER = 6.dp
private val ROW_HEIGHT = 30.dp
private val MENU_GAP = 6.dp
private val MENU_MIN_W = 192.dp
private val MENU_MAX_W = 320.dp
private val ICON_SLOT = 18.dp
private val ICON_SIZE = 15.dp
private val SUBMENU_GAP = 4.dp

/**
 * Floating viewport action-bar / hold-menu popup matching `dittoCAD`'s `HoldMenu` 1:1:
 * opens directly ABOVE its anchor button in the shared `#1D1C28` / `#322E63` lavender palette,
 * with `10.dp` rounded corners, `4.dp` inner inset, leading icons, and rounded `6.dp` hover pills.
 */
@Composable
fun ActionBarPopupMenu(
    items: List<MenuItem>,
    onDismiss: () -> Unit,
    alignEnd: Boolean = false,
    preferAbove: Boolean = true,
    footer: (@Composable () -> Unit)? = null,
) {
    val gapPx = with(LocalDensity.current) { MENU_GAP.roundToPx() }
    val provider = remember(gapPx, alignEnd, preferAbove) { AboveAnchorPositionProvider(gapPx, alignEnd, preferAbove) }
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
        onPreviewKeyEvent = { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                onDismiss()
                true
            } else {
                false
            }
        },
    ) {
        Ditto3dTheme {
            ActionMenuSurface(items = items, onDismiss = onDismiss, footer = footer)
        }
    }
}

@Composable
private fun ActionMenuSurface(items: List<MenuItem>, onDismiss: () -> Unit, footer: (@Composable () -> Unit)? = null) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(MENU_CORNER)
    var openSubmenuIndex by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier
            .shadow(10.dp, shape)
            .clip(shape)
            .background(colors.panelRaised)
            .border(1.dp, colors.borderStrong, shape)
            .padding(4.dp)
            .width(IntrinsicSize.Max)
            .widthIn(min = MENU_MIN_W, max = MENU_MAX_W),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        items.forEachIndexed { index, item ->
            if (item === MenuItem.SEPARATOR) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .height(1.dp)
                        .background(colors.borderStrong.copy(alpha = 0.72f)),
                )
            } else {
                ActionMenuRow(
                    item = item,
                    submenuOpen = openSubmenuIndex == index,
                    onHoverEnter = { openSubmenuIndex = if (item.enabled && !item.children.isNullOrEmpty()) index else null },
                    onDismiss = onDismiss,
                )
            }
        }
        if (footer != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .height(1.dp)
                    .background(colors.borderStrong.copy(alpha = 0.72f)),
            )
            footer()
        }
    }
}

@Composable
private fun ActionMenuRow(item: MenuItem, submenuOpen: Boolean, onHoverEnter: () -> Unit, onDismiss: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val hovered = hover.hovered
    val children = item.children.orEmpty()
    val hasChildren = children.isNotEmpty()
    val isChecked = item.checked == true
    val rowShape = RoundedCornerShape(ROW_CORNER)

    LaunchedEffect(hovered) {
        if (hovered) onHoverEnter()
    }

    val bg = when {
        !item.enabled -> Color.Transparent
        submenuOpen || isChecked -> colors.selection
        hovered -> colors.hover
        else -> Color.Transparent
    }
    val textCol = if (!item.enabled) colors.textDisabled else colors.text
    val iconTint = when {
        !item.enabled -> colors.textDisabled
        isChecked -> colors.accent
        else -> colors.textSecondary
    }

    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(ROW_HEIGHT)
                .clip(rowShape)
                .background(bg)
                .hoverable(hover.source)
                .clickable(
                    interactionSource = hover.source,
                    indication = null,
                    enabled = item.enabled,
                ) {
                    if (hasChildren) {
                        onHoverEnter()
                    } else {
                        onDismiss()
                        item.action()
                    }
                }
                .pointerHoverIcon(if (item.enabled) PointerIcon.Hand else PointerIcon.Default)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.width(ICON_SLOT), contentAlignment = Alignment.Center) {
                val leadIcon = item.icon ?: if (isChecked) Icons.Check else null
                if (leadIcon != null) {
                    Icon(leadIcon, size = ICON_SIZE, tint = iconTint)
                }
            }
            Label(item.label.orEmpty(), style = type.body, color = textCol, modifier = Modifier.weight(1f))
            if (!item.shortcut.isNullOrBlank()) {
                Spacer(Modifier.width(12.dp))
                Label(item.shortcut.orEmpty(), style = type.small, color = colors.textMuted)
            }
            if (hasChildren) {
                Icon(Icons.ChevronRight, size = 12.dp, tint = colors.textMuted)
            }
        }
        if (hasChildren && submenuOpen) {
            val subGapPx = with(LocalDensity.current) { SUBMENU_GAP.roundToPx() }
            Popup(
                popupPositionProvider = remember(subGapPx) { BesideRowPositionProvider(subGapPx) },
                onDismissRequest = {},
                properties = PopupProperties(focusable = false),
            ) {
                Ditto3dTheme {
                    ActionMenuSurface(items = children, onDismiss = onDismiss)
                }
            }
        }
    }
}

private class AboveAnchorPositionProvider(private val gapPx: Int, private val alignEnd: Boolean, private val preferAbove: Boolean) :
    PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val rawX = if (alignEnd) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val maxX = (windowSize.width - popupContentSize.width - gapPx).coerceAtLeast(0)
        val x = rawX.coerceIn(gapPx.coerceAtMost(maxX), maxX)
        val aboveY = anchorBounds.top - popupContentSize.height - gapPx
        val belowY = anchorBounds.bottom + gapPx
        val maxY = (windowSize.height - popupContentSize.height - gapPx).coerceAtLeast(0)
        val y = if (preferAbove) {
            if (aboveY >= gapPx) aboveY else belowY.coerceIn(0, maxY)
        } else {
            if (belowY + popupContentSize.height <= windowSize.height) belowY else aboveY.coerceIn(0, maxY)
        }
        return IntOffset(x, y)
    }
}

private class BesideRowPositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val rightX = anchorBounds.right + gapPx
        val leftX = anchorBounds.left - popupContentSize.width - gapPx
        val maxX = (windowSize.width - popupContentSize.width - gapPx).coerceAtLeast(0)
        val x = if (rightX + popupContentSize.width <= windowSize.width) rightX else leftX.coerceIn(0, maxX)
        val maxY = (windowSize.height - popupContentSize.height - gapPx).coerceAtLeast(0)
        val y = anchorBounds.top.coerceIn(gapPx.coerceAtMost(maxY), maxY)
        return IntOffset(x, y)
    }
}
