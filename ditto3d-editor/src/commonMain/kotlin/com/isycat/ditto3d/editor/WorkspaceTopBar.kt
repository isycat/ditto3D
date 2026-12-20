package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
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

// Two-pill top bar: centered 6-tab mode pill that never shifts + separate mode menus pill.
@Composable
internal fun FloatingTopBarCluster(
    state: SceneDocumentState,
    menus: List<MenuItem>,
    setToolMode: (ModelToolMode) -> Unit,
    setMacroMode: (MacroMode) -> Unit,
    leftInset: androidx.compose.ui.unit.Dp,
    placement: TopMenuPlacement,
    modifier: Modifier = Modifier,
) {
    val visibleMenus = visibleTopBarMenus(state, menus)
    Layout(
        modifier = modifier,
        content = {
            FloatingModeTabsPill(state, setToolMode, setMacroMode)
            if (visibleMenus.isNotEmpty()) {
                FloatingDomainMenusPill(visibleMenus)
            }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val modePlaceable = measurables[0].measure(loose)
        val menuPlaceable = measurables.getOrNull(1)?.measure(loose)
        val height = maxOf(modePlaceable.height, menuPlaceable?.height ?: 0)
        val modeX = ((constraints.maxWidth - modePlaceable.width) / 2).coerceAtLeast(0)
        val gapPx = FLOATING_PANEL_GAP.roundToPx()
        val leftStartPx = (leftInset + FLOATING_PANEL_GAP).roundToPx()
        layout(constraints.maxWidth, height) {
            modePlaceable.placeRelative(modeX, (height - modePlaceable.height) / 2)
            if (menuPlaceable != null) {
                val menuX = when (placement) {
                    TopMenuPlacement.NextToModePill -> (modeX + modePlaceable.width + gapPx)
                        .coerceAtMost((constraints.maxWidth - menuPlaceable.width - gapPx).coerceAtLeast(0))
                    TopMenuPlacement.TopLeftAfterHierarchy ->
                        leftStartPx
                            .coerceAtMost((modeX - menuPlaceable.width - gapPx).coerceAtLeast(leftStartPx))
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
private fun FloatingDomainMenusPill(visibleMenus: List<Pair<String, List<MenuItem>>>) {
    var openMenuLabel by remember { mutableStateOf<String?>(null) }
    DittoFloatingTopPill {
        for ((menuLabel, menuChildren) in visibleMenus) {
            val isOpen = openMenuLabel == menuLabel
            Box {
                FlatMenuTab(
                    label = menuLabel,
                    open = isOpen,
                    onClick = { openMenuLabel = if (isOpen) null else menuLabel },
                )
                if (isOpen) {
                    ActionBarPopupMenu(
                        items = menuChildren,
                        onDismiss = { openMenuLabel = null },
                        preferAbove = false,
                    )
                }
            }
        }
    }
}

private fun visibleTopBarMenus(state: SceneDocumentState, menus: List<MenuItem>): List<Pair<String, List<MenuItem>>> {
    val macro = state.macroMode
    val tool = state.toolMode
    val inMeshEdit = macro == MacroMode.Model && tool == ModelToolMode.MeshEdit
    val inSculpt = macro == MacroMode.Model && tool == ModelToolMode.Sculpt
    val allowed = when (macro) {
        MacroMode.Model -> when {
            inMeshEdit -> setOf(Ditto3dStrings.actionMenuAdd(), "Select", Ditto3dStrings.actionMenuMesh(), "Boolean")
            inSculpt -> setOf(Ditto3dStrings.actionMenuMesh(), Ditto3dStrings.brushMask(), Ditto3dStrings.multiresSection())
            else -> setOf(Ditto3dStrings.actionMenuMesh())
        }
        MacroMode.Uv -> setOf("Select", Ditto3dStrings.macroUv())
        MacroMode.Rig -> setOf(Ditto3dStrings.macroRig())
        MacroMode.Nodes -> emptySet()
    }
    return menus.mapNotNull { menu ->
        val lbl = menu.label
        val kids = menu.children
        if (lbl != null && lbl in allowed && !kids.isNullOrEmpty()) lbl to kids else null
    }
}
