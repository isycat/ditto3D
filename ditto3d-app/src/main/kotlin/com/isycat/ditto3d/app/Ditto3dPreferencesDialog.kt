package com.isycat.ditto3d.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.rememberDialogState
import com.isycat.ditto3d.viewport.Ditto3dTheme
import toolkit.appshell.PreferencesPage
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.Icon
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.OffScreen
import toolkit.ui.Separator
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.host.AppDialog
import toolkit.ui.rememberHover
import toolkit.ui.scaled

private val PREFS_W = 680.dp
private val PREFS_H = 580.dp
private val TAB_RADIUS = 7.dp
private val TAB_HEIGHT = 28.dp

/**
 * Fully [Ditto3dTheme]-styled Settings / Preferences window replacing `toolkit.appshell.PreferencesWindow`,
 * whose internal `EditorTheme` call otherwise paints the window chrome, header bar, borders, and active
 * tab indicators in moonshine's blue palette instead of dittoCAD/ditto3D's indigo-obsidian + lavender theme.
 */
@Composable
internal fun Ditto3dPreferencesWindow(pages: List<PreferencesPage>, icon: Painter?, focusable: Boolean, onClose: () -> Unit) {
    var selectedId by remember(pages) { mutableStateOf(pages.firstOrNull()?.id.orEmpty()) }
    val activePage = pages.firstOrNull { it.id == selectedId } ?: pages.firstOrNull()

    AppDialog(
        onCloseRequest = onClose,
        title = "Preferences".loc,
        state = rememberDialogState(position = OffScreen.dialogPosition, size = scaled(DpSize(PREFS_W, PREFS_H))),
        icon = icon,
        resizable = true,
        focusable = focusable,
        onPreviewKeyEvent = { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                onClose()
                true
            } else {
                false
            }
        },
    ) {
        EditorTheme {
            Ditto3dTheme {
                TitleBar(Theme.colors.header)
                Column(Modifier.fillMaxSize().background(Theme.colors.window)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Theme.colors.header)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (page in pages) {
                            PreferencesTabChip(
                                page = page,
                                selected = activePage?.id == page.id,
                                onClick = { selectedId = page.id },
                            )
                        }
                    }
                    Separator()
                    if (activePage != null) {
                        Column(Modifier.weight(1f).fillMaxWidth().background(Theme.colors.panel)) {
                            activePage.content(Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                    Separator()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Theme.colors.header)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label(
                            text = "Saved for you on this computer, not in any project.".loc,
                            style = LocalType.current.small,
                            color = LocalColors.current.textMuted,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreferencesTabChip(page: PreferencesPage, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(TAB_RADIUS)
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .height(TAB_HEIGHT)
            .clip(shape)
            .background(bg)
            .then(if (selected) Modifier.border(1.dp, colors.accent.copy(alpha = 0.5f), shape) else Modifier)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            icon = page.icon,
            size = 14.dp,
            tint = if (selected) colors.accent else colors.textSecondary,
        )
        Label(
            text = page.title,
            style = if (selected) type.label.copy(fontWeight = FontWeight.SemiBold) else type.label,
            color = if (selected) colors.text else colors.textSecondary,
        )
    }
}
