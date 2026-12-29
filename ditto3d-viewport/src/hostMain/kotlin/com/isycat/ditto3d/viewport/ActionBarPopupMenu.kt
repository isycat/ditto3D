package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Along
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.Side
import toolkit.ui.MenuItem
import com.isycat.compose.ditto.MenuItem as SharedMenuItem

/** How far a menu stands from the button of a bar that opens it. */
internal val MENU_GAP = 6.dp

/** Commands of the menu bar and the shortcuts, as the entries of a shared menu. [why] says why one that is off can't run now. */
fun List<MenuItem>.menuEntries(why: (MenuItem) -> String = { "" }): List<MenuEntry> = map { item ->
    if (item === MenuItem.SEPARATOR) return@map MenuLine
    val children = item.children.orEmpty()
    SharedMenuItem(
        text = item.label.orEmpty(),
        icon = item.icon,
        keys = item.shortcut.orEmpty(),
        checked = item.checked == true,
        enabled = item.enabled,
        why = if (item.enabled) "" else why(item),
        submenu = if (children.isEmpty()) null else ({ children.menuEntries(why) }),
        onClick = item.action,
    )
}

/** The shared [Menu] with the commands [items], under or over the box that it stands in. */
@Composable
fun ActionBarPopupMenu(items: List<MenuItem>, onDismiss: () -> Unit, alignEnd: Boolean = false, preferAbove: Boolean = true) {
    Menu(
        onClose = onDismiss,
        side = if (preferAbove) Side.Above else Side.Below,
        along = if (alignEnd) Along.End else Along.Start,
        gap = MENU_GAP,
    ) { items.menuEntries() }
}
