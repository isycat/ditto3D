package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.FloatingMenu
import com.isycat.compose.ditto.FloatingMenus
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Mode
import com.isycat.compose.ditto.ModeSelector
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.TopMenuPlacement
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.FLOATING_GAP
import com.isycat.ditto3d.viewport.UnderBar
import com.isycat.ditto3d.viewport.keepsPointer
import com.isycat.ditto3d.viewport.menuEntries
import toolkit.ui.Icons
import toolkit.ui.MenuItem as ToolkitMenuItem

/**
 * The modes in the middle of the view's top, and the menus of the mode in a bar of their own beside them. As room runs
 * out the menus lose their names, then the modes give way to the side, then the last menus go into one more at the end,
 * then the view cube goes under the bar ([onUnderBar]), and at last the modes go into one button too. The first menu
 * always stands for itself. The modes stand in the same place in every mode. Neither bar ever lies over the other or over the cube.
 */
@Composable
internal fun FloatingTopBarCluster(
    doc: Ditto3dDocument,
    menus: List<ToolkitMenuItem>,
    nodesMenu: () -> List<MenuEntry>,
    setToolMode: (ModelToolMode) -> Unit,
    setMacroMode: (MacroMode) -> Unit,
    leftInset: Dp,
    rightInset: Dp,
    cubeRoom: Dp,
    cubeAt: CubePlace,
    buttonRoom: Dp,
    placement: TopMenuPlacement,
    modifier: Modifier = Modifier,
    onUnderBar: (UnderBar) -> Unit = {},
) {
    val state = doc.state
    val visibleMenus = if (state.macroMode == MacroMode.Nodes) {
        listOf(FloatingMenu(Ditto3dStrings.macroNodes(), Icons.Grid, entries = nodesMenu))
    } else {
        visibleTopBarMenus(doc, menus)
    }
    SubcomposeLayout(modifier = modifier) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val room = BarRoom(
            start = leftInset.roundToPx(),
            end = (constraints.maxWidth - rightInset.roundToPx()).coerceAtLeast(0),
            middle = constraints.maxWidth / 2,
            gap = FLOATING_GAP.roundToPx(),
            menusFirst = placement == TopMenuPlacement.TopLeftAfterHierarchy,
        )

        val cubeWide = cubeRoom.roundToPx()

        // Only measured, so that the bar that shows is alone in having a menu open and in being found.
        fun menusWidth(slot: String, menus: List<FloatingMenu>, room: Int = Constraints.Infinity): Int {
            if (menus.isEmpty()) return 0
            return subcompose(slot) { FloatingMenus(menus, UNSEEN) }.first().measure(Constraints(maxWidth = room)).width
        }

        // The shared bar says how wide it is only in the room it gets, and a pixel too little is where it folds.
        val names = menusWidth("names", visibleMenus)
        val icons = menusWidth("icons", visibleMenus, names - 1)
        val ofMost = menusWidth("most icons", MOST_MENUS, menusWidth("most names", MOST_MENUS) - 1)
        val two = MOST_MENUS.take(2)
        val firstAndMore = menusWidth("first and more", MOST_MENUS, menusWidth("two icons", two, menusWidth("two names", two) - 1) - 1)
        val allModes = subcompose("mode-width") { WorkModeSelector(state, setToolMode, setMacroMode, UNSEEN) }.first().measure(loose).width

        val buttonWide = buttonRoom.roundToPx()
        fun besideCubeAt(place: CubePlace) = when (place) {
            CubePlace.TopLeft -> room.copy(start = room.start + cubeWide, end = room.end - buttonWide)
            CubePlace.TopRight -> room.copy(end = room.end - cubeWide)
            else -> room.copy(end = room.end - buttonWide)
        }
        val besideCube = besideCubeAt(cubeAt)

        // Also while it stands elsewhere, for where it would stand if it were let go in a corner.
        fun leavesNoRoom(place: CubePlace) = !besideCubeAt(place).fits(allModes, firstAndMore)
        onUnderBar(UnderBar(leavesNoRoom(CubePlace.TopLeft), leavesNoRoom(CubePlace.TopRight), leavesNoRoom(cubeAt)))

        val below = if (leavesNoRoom(cubeAt)) room else besideCube
        val oneMode = !below.fits(allModes, firstAndMore)
        val modePlaceable = subcompose("modes") {
            if (oneMode) WorkModeMenu(state, setToolMode, setMacroMode) else WorkModeSelector(state, setToolMode, setMacroMode)
        }.first().measure(loose)

        val withNames = !oneMode && below.fitsBeside(allModes, names, ofMost)
        val menusRoom = if (withNames) names else below.besideModes(modePlaceable.width).coerceAtLeast(firstAndMore).coerceAtMost(icons)
        val menuPlaceable = if (visibleMenus.isEmpty()) {
            null
        } else {
            subcompose("menus") { FloatingMenus(visibleMenus, Modifier.keepsPointer()) }.first().measure(loose.copy(maxWidth = menusRoom))
        }

        val kept = ofMost.coerceAtMost(below.besideModes(modePlaceable.width)).coerceAtLeast(menuPlaceable?.width ?: 0)
        val modeX = below.modesAt(modePlaceable.width, kept)
        val menuX = if (below.menusFirst) below.start else modeX + modePlaceable.width + below.gap
        val height = maxOf(modePlaceable.height, menuPlaceable?.height ?: 0)
        layout(constraints.maxWidth, height) {
            modePlaceable.placeRelative(modeX, (height - modePlaceable.height) / 2)
            menuPlaceable?.placeRelative(menuX, (height - menuPlaceable.height) / 2)
        }
    }
}

/** The bar's room between the panels, from [start] to [end], in pixels, without that of a cube beside it, and with the menus before or after the modes. */
private data class BarRoom(val start: Int, val end: Int, val middle: Int, val gap: Int, val menusFirst: Boolean) {
    private fun beside(menus: Int) = if (menus > 0) menus + gap else 0

    fun fits(modes: Int, menus: Int) = start + modes + beside(menus) <= end

    /** What [modes] leave for the menus. */
    fun besideModes(modes: Int) = end - start - modes - gap

    /** Whether [menus] fit without moving the modes from where they stand beside the [most] that any mode has. */
    fun fitsBeside(modes: Int, menus: Int, most: Int) = fits(modes, menus) && modesAt(modes, maxOf(menus, most)) == modesAt(modes, most)

    /** In the middle of the window, or as near to it as the panels, the menus and the cube allow. */
    fun modesAt(modes: Int, menus: Int): Int {
        val first = start + if (menusFirst) beside(menus) else 0
        val last = end - modes - if (menusFirst) 0 else beside(menus)
        return (middle - modes / 2).coerceAtMost(last).coerceAtLeast(first)
    }
}

/**
 * As many menus as the mode with the most of them has, only to be measured. Every mode keeps the room of these free, so that
 * the modes stay under the pointer when one of them is chosen.
 */
private val MOST_MENUS = List(4) { FloatingMenu("Menu", Icons.Grid, entries = { emptyList() }) }

/** Of what is only measured, and is not there for anyone. */
private val UNSEEN = Modifier.clearAndSetSemantics {}.focusProperties { canFocus = false }

/** The six ways of working, of which three are tool modes of the model. */
private enum class WorkMode(val icon: ImageVector, val macro: MacroMode, val tool: ModelToolMode? = null) {
    Edit(Ditto3dActionIcons.meshCube, MacroMode.Model, ModelToolMode.MeshEdit),
    Sculpt(Ditto3dActionIcons.brushClay, MacroMode.Model, ModelToolMode.Sculpt),
    Paint(Icons.Paint, MacroMode.Model, ModelToolMode.Paint),
    Uv(Icons.Grid, MacroMode.Uv),
    Rig(Ditto3dActionIcons.bone, MacroMode.Rig),
    Nodes(DittoIcons.AccountTree, MacroMode.Nodes),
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
    val on = state.workMode()
    val menu = FloatingMenu(on.label(), on.icon) {
        WorkMode.entries.map { mode ->
            MenuItem(mode.label(), checked = mode == on) {
                if (mode.tool == null) setMacroMode(mode.macro) else setToolMode(mode.tool)
            }
        }
    }
    FloatingMenus(listOf(menu), Modifier.keepsPointer())
}

private fun visibleTopBarMenus(doc: Ditto3dDocument, menus: List<ToolkitMenuItem>): List<FloatingMenu> {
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
        val icon = requireNotNull(menu.icon) { "$lbl has no icon to stand for it in a narrow window" }
        FloatingMenu(lbl, icon) { kids.menuEntries { if (isBoolean) state.whyBooleanIsOff(it) else doc.whyMenusAreOff() } }
    }
}
