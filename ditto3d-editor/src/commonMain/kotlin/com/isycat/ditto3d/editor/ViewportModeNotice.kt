package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.floating
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.viewport.pointerGoesThrough

internal data class ViewportModeNotice(val title: String, val subtitle: String)

internal fun sculptPaintViewportWarning(state: SceneDocumentState): ViewportModeNotice? {
    if (state.macroMode != MacroMode.Model) return null
    val verb: String
    val gerund: String
    when (state.toolMode) {
        ModelToolMode.Sculpt -> {
            verb = "sculpt"
            gerund = "sculpting"
        }
        ModelToolMode.Paint -> {
            verb = "paint"
            gerund = "painting"
        }
        ModelToolMode.MeshEdit -> return null
    }
    val selected = state.selectedIds.mapNotNull(state::objectById)
    if (selected.any { it.isMesh && it.visible && !it.locked }) return null
    return when {
        state.objectsById.values.none { it.isMesh } -> ViewportModeNotice(
            title = "No mesh in scene",
            subtitle = "Add or import a mesh to begin $gerund.",
        )
        selected.isEmpty() -> ViewportModeNotice(
            title = "No mesh selected",
            subtitle = "Select a mesh in the Hierarchy or click one in the viewport to $verb.",
        )
        selected.none { it.isMesh } -> ViewportModeNotice(
            title = "Selection is not a mesh",
            subtitle = "Select a mesh in the Hierarchy or viewport to $verb.",
        )
        selected.any { it.isMesh && !it.visible } -> ViewportModeNotice(
            title = "Selected mesh is hidden",
            subtitle = "Unhide the mesh in the Hierarchy to $verb.",
        )
        else -> ViewportModeNotice(
            title = "Selected mesh is locked",
            subtitle = "Unlock the mesh in the Hierarchy to $verb.",
        )
    }
}

/**
 * Says over the middle of the view why Sculpt or Paint can't start. It takes no pointer input, so that clicks and camera
 * drags pass through, and leaves by itself once a mesh is chosen.
 */
@Composable
internal fun CenteredViewportWarning(notice: ViewportModeNotice, modifier: Modifier = Modifier) {
    Row(
        modifier.pointerGoesThrough().floating(Floating.Panel).padding(horizontal = 18.dp, vertical = 10.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Icon(DittoIcons.Warning, null, size = 16.dp, tint = Ditto.colors.primary)
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(notice.title, color = Ditto.colors.onSurface)
            Text(notice.subtitle, style = Ditto.type.small, color = Ditto.colors.onSurfaceVariant, lines = 2)
        }
    }
}
