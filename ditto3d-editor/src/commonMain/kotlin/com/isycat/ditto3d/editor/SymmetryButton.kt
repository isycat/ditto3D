package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.IconButton
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.viewport.CubePlace
import com.isycat.ditto3d.viewport.withCube

private val BELOW_VIEW_CUBE = 100.dp

/** Puts the button, 32 wide, in the middle under the cube. */
private val UNDER_CUBE = 21.dp

/** The button under the orientation cube that opens and closes the symmetry panel. [onOpen] unfolds it where it stands. */
@Composable
internal fun BoxScope.SymmetryButton(doc: Ditto3dDocument, rightInset: Dp, cube: CubePlace, onOpen: () -> Unit) {
    if (doc.state.macroMode != MacroMode.Model) return
    IconButton(
        icon = Ditto3dActionIcons.symmetry,
        name = "Symmetry settings",
        onClick = {
            doc.symmetryPanelOpen = !doc.symmetryPanelOpen
            if (doc.symmetryPanelOpen) onOpen()
        },
        modifier = Modifier.align(Alignment.TopEnd).withCube(cube).padding(top = BELOW_VIEW_CUBE, end = rightInset + UNDER_CUBE),
        on = doc.symmetryPanelOpen,
        bare = true,
    )
}
