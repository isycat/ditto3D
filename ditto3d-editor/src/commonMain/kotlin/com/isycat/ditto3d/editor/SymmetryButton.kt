package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.IconButton
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.buttonAt
import com.isycat.ditto3d.viewport.standsAt

internal val SYMMETRY_BUTTON = 32.dp

/** The button at the top right, under the view cube while that is there, that opens and closes the symmetry panel. [onOpen] unfolds it where it stands. */
@Composable
internal fun SymmetryButton(doc: Ditto3dDocument, insets: ViewportHudInsets, onOpen: () -> Unit) {
    if (doc.state.macroMode != MacroMode.Model) return
    IconButton(
        icon = Ditto3dActionIcons.symmetry,
        name = "Symmetry settings",
        onClick = {
            doc.symmetryPanelOpen = !doc.symmetryPanelOpen
            if (doc.symmetryPanelOpen) onOpen()
        },
        modifier = Modifier.standsAt { insets.buttonAt(it) },
        on = doc.symmetryPanelOpen,
        bare = true,
    )
}
