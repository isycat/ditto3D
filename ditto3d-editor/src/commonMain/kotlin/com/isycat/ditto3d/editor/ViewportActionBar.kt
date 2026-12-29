package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ActionBar
import com.isycat.compose.ditto.Along
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.Side
import com.isycat.compose.ditto.Tool
import com.isycat.compose.ditto.ToolStock
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.menuEntries
import toolkit.appshell.keys.KeyDeclaration
import toolkit.ui.MenuItem

private val BAR_GAP = 2.dp
private val MENU_GAP = 10.dp

/** What the longest bar needs, with the brushes that are on it at first. */
private val BAR_ROOM = 520.dp

private val AT_FOOT = setOf(BarPlace.At.Bottom, BarPlace.At.BottomLeft, BarPlace.At.BottomRight)

/**
 * The tools of the mode in use, on the shared bar, whose grip docks it at any edge or leaves it anywhere. It stands in
 * the middle between the panels, and is the only home of a tool. With a [stock] a person arranges the first group, and
 * [end] has the buttons after the last one.
 */
@Composable
internal fun ModeActionBar(
    groups: List<List<Tool>>,
    place: BarPlace,
    hudInsets: ViewportHudInsets,
    stock: ToolStock? = null,
    end: (@Composable () -> Unit)? = null,
) {
    val ending: (@Composable () -> Unit)? = end?.let { { BarEnd(place, it) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val margins = barMargins(maxWidth, hudInsets, atFoot = place.at in AT_FOOT)
        if (stock == null) {
            ActionBar(groups, place, Modifier.fillMaxSize(), margins, ending)
        } else {
            ActionBar(groups, place, stock, Modifier.fillMaxSize(), margins, ending)
        }
    }
}

/**
 * What the bar keeps clear of in a window [width] wide. It stands in the middle of the window. At the foot of a narrow
 * one it moves to the left, clear of the panels at the right and the eye beside them: the panels at the left end above it.
 */
internal fun barMargins(width: Dp, insets: ViewportHudInsets, atFoot: Boolean): PaddingValues {
    val end = if (atFoot) insets.footEnd else insets.end
    val side = maxOf(insets.start, end)
    val narrow = atFoot && width - side * 2 < BAR_ROOM
    return PaddingValues(
        start = if (narrow) (width - end - BAR_ROOM).coerceAtLeast(FLOATING_PANEL_GAP) else side,
        top = insets.headsUpTop,
        end = if (narrow) end else side,
        bottom = FLOATING_PANEL_GAP,
    )
}

@Composable
private fun BarEnd(place: BarPlace, buttons: @Composable () -> Unit) {
    val gap = Arrangement.spacedBy(BAR_GAP)
    if (place.at == BarPlace.At.Left || place.at == BarPlace.At.Right) {
        Column(verticalArrangement = gap) { buttons() }
    } else {
        Row(horizontalArrangement = gap) { buttons() }
    }
}

/** The keys of [action] as a tool's tooltip shows them, one mark each. */
internal fun Ditto3dDocument.toolKeys(action: KeyDeclaration): List<String> = keyMarks(shortcutHint(action))

private fun keyMarks(hint: String?): List<String> = hint.orEmpty().split('+').filter { it.isNotEmpty() }

/** A button at a bar's end that opens a menu, on the side of it that is away from the edge the bar stands at. */
@Composable
internal fun BarMenuButton(icon: ImageVector, name: String, place: BarPlace, enabled: Boolean = true, items: () -> List<MenuItem>) {
    var open by remember { mutableStateOf(false) }
    val side = when (place.at) {
        in AT_FOOT -> Side.Above
        BarPlace.At.Left -> Side.Right
        BarPlace.At.Right -> Side.Left
        else -> Side.Below
    }
    Box {
        IconButton(icon, name, { open = true }, size = IconSize.Tool, on = open, enabled = enabled, opensMenu = true, tipSide = side)
        if (open) Menu({ open = false }, side, Along.Middle, MENU_GAP) { items().menuEntries() }
    }
}
