package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.Mode
import com.isycat.compose.ditto.ModeSelector
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.TopMenuPlacement
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoFloatingTopPill
import com.isycat.ditto3d.viewport.FLOATING_GAP
import com.isycat.ditto3d.viewport.FlatMenuTab
import com.isycat.ditto3d.viewport.keepsPointer
import com.isycat.ditto3d.viewport.menuEntries
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import com.isycat.compose.ditto.MenuItem as SharedMenuItem

private val MENU_GAP = 6.dp

private class TopDomainMenu(val label: String, val icon: ImageVector?, val entries: () -> List<MenuEntry>)

/** How the menus of the mode stand in the bar, from the most room to the least. */
private enum class MenuFold { Names, Icons, One }

/**
 * The modes in the middle of the view's top, and the menus of the mode in a strip of their own beside them. As room runs
 * out the menus lose their names, then the modes give way to the side, then the menus go into one button, then the view
 * cube goes under the bar ([onCubeUnderBar]), and at last the modes go into one button too. Neither strip ever lies over
 * the other or over the cube.
 */
@Composable
internal fun FloatingTopBarCluster(
    doc: Ditto3dDocument,
    menus: List<MenuItem>,
    nodesMenu: () -> List<MenuEntry>,
    setToolMode: (ModelToolMode) -> Unit,
    setMacroMode: (MacroMode) -> Unit,
    leftInset: Dp,
    rightInset: Dp,
    cubeRoom: Dp,
    placement: TopMenuPlacement,
    modifier: Modifier = Modifier,
    onCubeUnderBar: (Boolean) -> Unit = {},
) {
    val state = doc.state
    val visibleMenus = if (state.macroMode == MacroMode.Nodes) {
        listOf(TopDomainMenu(Ditto3dStrings.macroNodes(), Icons.Grid, nodesMenu))
    } else {
        visibleTopBarMenus(doc, menus)
    }
    val folds = MenuFold.entries.filter { fold ->
        when (fold) {
            MenuFold.Names -> visibleMenus.isNotEmpty()
            MenuFold.Icons -> visibleMenus.isNotEmpty() && visibleMenus.all { it.icon != null }
            MenuFold.One -> visibleMenus.size > 1
        }
    }
    SubcomposeLayout(modifier = modifier) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val room = BarRoom(
            start = leftInset.roundToPx(),
            end = (constraints.maxWidth - rightInset.roundToPx()).coerceAtLeast(0),
            middle = constraints.maxWidth / 2,
            gap = FLOATING_GAP.roundToPx(),
            cube = cubeRoom.roundToPx(),
            menusFirst = placement == TopMenuPlacement.TopLeftAfterHierarchy,
        )

        // Only measured, so that the one that shows is alone in having a menu open and in being found.
        fun menusWidth(fold: MenuFold) = subcompose(fold) { DomainMenus(visibleMenus, fold, UNSEEN) }.first().measure(loose).width
        val allModes = subcompose("mode-width") { WorkModeSelector(state, setToolMode, setMacroMode, UNSEEN) }.first().measure(loose).width

        val fold = folds.firstOrNull { fold ->
            val menusWide = menusWidth(fold)
            if (fold == MenuFold.Names) room.fitsInMiddle(allModes, menusWide) else room.fits(allModes, menusWide)
        } ?: folds.lastOrNull()
        val menuPlaceable = fold?.let { subcompose("menus") { DomainMenus(visibleMenus, it) }.first().measure(loose) }
        val menusWide = menuPlaceable?.width ?: 0

        val cubeUnderBar = !room.fits(allModes, menusWide)
        onCubeUnderBar(cubeUnderBar)
        val below = if (cubeUnderBar) room.copy(cube = 0) else room
        val oneMode = !below.fits(allModes, menusWide)
        val modePlaceable = subcompose("modes") {
            if (oneMode) WorkModeMenu(state, setToolMode, setMacroMode) else WorkModeSelector(state, setToolMode, setMacroMode)
        }.first().measure(loose)

        val modeX = below.modesAt(modePlaceable.width, menusWide)
        val menuX = if (below.menusFirst) below.start else modeX + modePlaceable.width + below.gap
        val height = maxOf(modePlaceable.height, menuPlaceable?.height ?: 0)
        layout(constraints.maxWidth, height) {
            modePlaceable.placeRelative(modeX, (height - modePlaceable.height) / 2)
            menuPlaceable?.placeRelative(menuX, (height - menuPlaceable.height) / 2)
        }
    }
}

/** The bar's room between the panels, from [start] to [end], in pixels, with the [cube] at its end and the menus before or after the modes. */
private data class BarRoom(val start: Int, val end: Int, val middle: Int, val gap: Int, val cube: Int, val menusFirst: Boolean) {
    private fun beside(menus: Int) = if (menus > 0) menus + gap else 0

    fun fits(modes: Int, menus: Int) = start + modes + beside(menus) + cube <= end

    /** Whether they fit with the modes in the middle of the window. */
    fun fitsInMiddle(modes: Int, menus: Int) = fits(modes, menus) && modesAt(modes, menus) == modesAt(modes, 0)

    /** In the middle of the window, or as near to it as the panels, the menus and the cube allow. */
    fun modesAt(modes: Int, menus: Int): Int {
        val first = start + if (menusFirst) beside(menus) else 0
        val last = end - cube - modes - if (menusFirst) 0 else beside(menus)
        return (middle - modes / 2).coerceAtMost(last).coerceAtLeast(first)
    }
}

/** Of what is only measured, and is not there for anyone. */
private val UNSEEN = Modifier.clearAndSetSemantics {}.focusProperties { canFocus = false }

/** The six ways of working, of which three are tool modes of the model. */
private enum class WorkMode(val macro: MacroMode, val tool: ModelToolMode? = null) {
    Edit(MacroMode.Model, ModelToolMode.MeshEdit),
    Sculpt(MacroMode.Model, ModelToolMode.Sculpt),
    Paint(MacroMode.Model, ModelToolMode.Paint),
    Uv(MacroMode.Uv),
    Rig(MacroMode.Rig),
    Nodes(MacroMode.Nodes),
    ;

    fun label(): String = when (this) {
        Edit -> Ditto3dStrings.toolModeEdit()
        Sculpt -> Ditto3dStrings.toolModeSculpt()
        Paint -> Ditto3dStrings.toolModePaint()
        Uv -> Ditto3dStrings.macroUv()
        Rig -> Ditto3dStrings.macroRig()
        Nodes -> Ditto3dStrings.macroNodes()
    }
}

private fun SceneDocumentState.workMode() = WorkMode.entries.first { it.macro == macroMode && (it.tool == null || it.tool == toolMode) }

@Composable
private fun WorkModeSelector(
    state: SceneDocumentState,
    setToolMode: (ModelToolMode) -> Unit,
    setMacroMode: (MacroMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    ModeSelector(
        modes = WorkMode.entries.map { Mode(it, it.label()) },
        on = state.workMode(),
        onMode = { mode -> if (mode.tool == null) setMacroMode(mode.macro) else setToolMode(mode.tool) },
        modifier = modifier.keepsPointer(),
    )
}

/** The modes in one button with the name of the one that is on, where the panels leave no room for all their names. */
@Composable
private fun WorkModeMenu(state: SceneDocumentState, setToolMode: (ModelToolMode) -> Unit, setMacroMode: (MacroMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val on = state.workMode()
    DittoFloatingTopPill {
        Box {
            FlatMenuTab(on.label(), open, onClick = { open = !open })
            if (open) {
                Menu(onClose = { open = false }, gap = MENU_GAP) {
                    WorkMode.entries.map { mode ->
                        SharedMenuItem(mode.label(), checked = mode == on) {
                            if (mode.tool == null) setMacroMode(mode.macro) else setToolMode(mode.tool)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DomainMenus(menus: List<TopDomainMenu>, fold: MenuFold, modifier: Modifier = Modifier) {
    var openMenu by remember { mutableStateOf<String?>(null) }
    DittoFloatingTopPill(modifier) {
        if (fold == MenuFold.One) {
            val all = { menus.map { SharedMenuItem(it.label, it.icon, submenu = it.entries) } }
            OpensMenu(ALL_MENUS, openMenu, { openMenu = it }, all) { open, onClick ->
                IconButton(DittoIcons.MoreHoriz, Ditto.words.more, onClick, on = open, opensMenu = true)
            }
        } else {
            for (menu in menus) {
                OpensMenu(menu.label, openMenu, { openMenu = it }, menu.entries) { open, onClick ->
                    FlatMenuTab(menu.label, open, onClick, menu.icon, showLabel = fold == MenuFold.Names)
                }
            }
        }
    }
}

/** The menu [name] of a strip in which one at a time is open, under its [button]. */
@Composable
private fun OpensMenu(
    name: String,
    openMenu: String?,
    onOpenChange: (String?) -> Unit,
    entries: () -> List<MenuEntry>,
    button: @Composable (open: Boolean, onClick: () -> Unit) -> Unit,
) {
    val open = openMenu == name
    Box {
        button(open) { onOpenChange(if (open) null else name) }
        if (open) Menu(onClose = { onOpenChange(null) }, gap = MENU_GAP, entries = entries)
    }
}

/** Stands for the one button with all menus, among the names of the menus. */
private const val ALL_MENUS = "*"

private fun visibleTopBarMenus(doc: Ditto3dDocument, menus: List<MenuItem>): List<TopDomainMenu> {
    val state = doc.state
    val macro = state.macroMode
    val inMeshEdit = macro == MacroMode.Model && state.toolMode == ModelToolMode.MeshEdit
    val allowed = when (macro) {
        MacroMode.Model -> if (inMeshEdit) {
            setOf(
                Ditto3dStrings.actionMenuAdd(),
                Ditto3dStrings.toolSelect(),
                Ditto3dStrings.actionMenuMesh(),
                Ditto3dStrings.meshBoolean(),
            )
        } else {
            emptySet()
        }
        MacroMode.Uv -> setOf(Ditto3dStrings.toolSelect(), Ditto3dStrings.macroUv())
        MacroMode.Rig -> setOf(Ditto3dStrings.macroRig())
        MacroMode.Nodes -> emptySet()
    }
    return menus.mapNotNull { menu ->
        val lbl = menu.label
        val kids = menu.children
        if (lbl == null || lbl !in allowed || kids.isNullOrEmpty()) return@mapNotNull null
        val isBoolean = lbl == Ditto3dStrings.meshBoolean()
        TopDomainMenu(lbl, menu.icon) { kids.menuEntries { if (isBoolean) state.whyBooleanIsOff(it) else doc.whyMenusAreOff() } }
    }
}
