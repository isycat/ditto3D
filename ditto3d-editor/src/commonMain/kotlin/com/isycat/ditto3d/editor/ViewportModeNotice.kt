package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneDocumentState
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

private val NOTICE_CORNER = 12.dp
private val NOTICE_SHADOW = 10.dp
private val NOTICE_ICON_SIZE = 18.dp
private const val NOTICE_BG_ALPHA = 0.88f
private const val NOTICE_BORDER_ALPHA = 0.55f

private val warningTriangleIcon: ImageVector = Icons.line(
    "M12.0,4.2 L20.4,19.0 L3.6,19.0 Z",
    "M12.0,9.5 L12.0,14.2",
    "M12.0,16.6 m-0.6,0 a0.6,0.6 0 1,0 1.2,0 a0.6,0.6 0 1,0 -1.2,0",
)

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
 * Centered non-blocking viewport warning shown when Sculpt or Paint mode has no editable mesh
 * selected; carries zero pointer modifiers so viewport clicks and camera drags pass right through.
 */
@Composable
internal fun CenteredViewportWarning(notice: ViewportModeNotice, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(NOTICE_CORNER)
    Row(
        modifier = modifier
            .shadow(NOTICE_SHADOW, shape)
            .clip(shape)
            .background(colors.panelRaised.copy(alpha = NOTICE_BG_ALPHA))
            .border(1.dp, colors.warning.copy(alpha = NOTICE_BORDER_ALPHA), shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(warningTriangleIcon, size = NOTICE_ICON_SIZE, tint = colors.warning)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(notice.title, style = type.heading, color = colors.text, maxLines = 1)
            Label(notice.subtitle, style = type.small, color = colors.textSecondary, maxLines = 2)
        }
    }
}
