package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Dp
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.TopMenuPlacement
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.DittoFloatingTopPill
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.FlatMenuTab
import com.isycat.ditto3d.viewport.FlatModeTab
import toolkit.ui.MenuItem

private data class TopDomainMenu(val label: String, val icon: ImageVector?, val children: List<MenuItem>)

// Two-pill top bar: centered 6-tab mode pill that never shifts + separate mode menus pill
// whose labels automatically collapse to icon-only when space beside the mode pill is tight.
@Composable
internal fun FloatingTopBarCluster(
    state: SceneDocumentState,
    menus: List<MenuItem>,
    setToolMode: (ModelToolMode) -> Unit,
    setMacroMode: (MacroMode) -> Unit,
    leftInset: Dp,
    rightInset: Dp,
    placement: TopMenuPlacement,
    modifier: Modifier = Modifier,
) {
    val visibleMenus = visibleTopBarMenus(state, menus)
    var openMenuLabel by remember { mutableStateOf<String?>(null) }
    SubcomposeLayout(modifier = modifier) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val modePlaceable = subcompose("mode") {
            FloatingModeTabsPill(state, setToolMode, setMacroMode)
        }.first().measure(loose)

        val modeX = ((constraints.maxWidth - modePlaceable.width) / 2).coerceAtLeast(0)
        val gapPx = FLOATING_PANEL_GAP.roundToPx()
        val leftStartPx = (leftInset + FLOATING_PANEL_GAP).roundToPx()
        val rightLimitPx = (constraints.maxWidth - rightInset.roundToPx() - gapPx).coerceAtLeast(0)

        val menuPlaceable = if (visibleMenus.isEmpty()) {
            null
        } else {
            val availPx = when (placement) {
                TopMenuPlacement.NextToModePill -> rightLimitPx - (modeX + modePlaceable.width + gapPx)
                TopMenuPlacement.TopLeftAfterHierarchy -> modeX - leftStartPx - gapPx
            }
            val fullPlaceable = subcompose("menu-full") {
                FloatingDomainMenusPill(visibleMenus, showLabels = true, openMenuLabel = openMenuLabel) { openMenuLabel = it }
            }.first().measure(loose)
            if (fullPlaceable.width <= availPx || visibleMenus.any { it.icon == null }) {
                fullPlaceable
            } else {
                subcompose("menu-compact") {
                    FloatingDomainMenusPill(visibleMenus, showLabels = false, openMenuLabel = openMenuLabel) { openMenuLabel = it }
                }.first().measure(loose)
            }
        }

        val height = maxOf(modePlaceable.height, menuPlaceable?.height ?: 0)
        layout(constraints.maxWidth, height) {
            modePlaceable.placeRelative(modeX, (height - modePlaceable.height) / 2)
            if (menuPlaceable != null) {
                val menuX = when (placement) {
                    TopMenuPlacement.NextToModePill -> (modeX + modePlaceable.width + gapPx)
                        .coerceAtMost((rightLimitPx - menuPlaceable.width).coerceAtLeast(0))
                    TopMenuPlacement.TopLeftAfterHierarchy ->
                        leftStartPx.coerceAtMost((modeX - menuPlaceable.width - gapPx).coerceAtLeast(leftStartPx))
                }
                menuPlaceable.placeRelative(menuX, (height - menuPlaceable.height) / 2)
            }
        }
    }
}

@Composable
private fun FloatingModeTabsPill(state: SceneDocumentState, setToolMode: (ModelToolMode) -> Unit, setMacroMode: (MacroMode) -> Unit) {
    val inModel = state.macroMode == MacroMode.Model
    DittoFloatingTopPill {
        FlatModeTab(
            label = Ditto3dStrings.toolModeEdit(),
            selected = inModel && state.toolMode == ModelToolMode.MeshEdit,
            onClick = { setToolMode(ModelToolMode.MeshEdit) },
        )
        FlatModeTab(
            label = Ditto3dStrings.toolModeSculpt(),
            selected = inModel && state.toolMode == ModelToolMode.Sculpt,
            onClick = { setToolMode(ModelToolMode.Sculpt) },
        )
        FlatModeTab(
            label = Ditto3dStrings.toolModePaint(),
            selected = inModel && state.toolMode == ModelToolMode.Paint,
            onClick = { setToolMode(ModelToolMode.Paint) },
        )
        FlatModeTab(
            label = Ditto3dStrings.macroUv(),
            selected = state.macroMode == MacroMode.Uv,
            onClick = { setMacroMode(MacroMode.Uv) },
        )
        FlatModeTab(
            label = Ditto3dStrings.macroRig(),
            selected = state.macroMode == MacroMode.Rig,
            onClick = { setMacroMode(MacroMode.Rig) },
        )
        FlatModeTab(
            label = Ditto3dStrings.macroNodes(),
            selected = state.macroMode == MacroMode.Nodes,
            onClick = { setMacroMode(MacroMode.Nodes) },
        )
    }
}

@Composable
private fun FloatingDomainMenusPill(
    visibleMenus: List<TopDomainMenu>,
    showLabels: Boolean,
    openMenuLabel: String?,
    onOpenChange: (String?) -> Unit,
) {
    DittoFloatingTopPill {
        for (menu in visibleMenus) {
            val isOpen = openMenuLabel == menu.label
            Box {
                FlatMenuTab(
                    label = menu.label,
                    icon = menu.icon,
                    showLabel = showLabels,
                    open = isOpen,
                    onClick = { onOpenChange(if (isOpen) null else menu.label) },
                )
                if (isOpen) {
                    ActionBarPopupMenu(
                        items = menu.children,
                        onDismiss = { onOpenChange(null) },
                        preferAbove = false,
                    )
                }
            }
        }
    }
}

private fun visibleTopBarMenus(state: SceneDocumentState, menus: List<MenuItem>): List<TopDomainMenu> {
    val macro = state.macroMode
    val inMeshEdit = macro == MacroMode.Model && state.toolMode == ModelToolMode.MeshEdit
    val allowed = when (macro) {
        MacroMode.Model -> if (inMeshEdit) {
            setOf(Ditto3dStrings.actionMenuAdd(), "Select", Ditto3dStrings.actionMenuMesh(), "Boolean")
        } else {
            emptySet()
        }
        MacroMode.Uv -> setOf("Select", Ditto3dStrings.macroUv())
        MacroMode.Rig -> setOf(Ditto3dStrings.macroRig())
        MacroMode.Nodes -> emptySet()
    }
    return menus.mapNotNull { menu ->
        val lbl = menu.label
        val kids = menu.children
        if (lbl != null && lbl in allowed && !kids.isNullOrEmpty()) TopDomainMenu(lbl, menu.icon, kids) else null
    }
}
