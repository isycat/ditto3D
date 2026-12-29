package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.PanelSpec
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DragScrolledRows
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.KeptLayout
import com.isycat.ditto3d.viewport.PANELS_CLEAR_OF_FOOT
import com.isycat.ditto3d.viewport.withEyeRoom
import toolkit.ui.LabelColumn
import toolkit.ui.LocalLabelColumn

/** Every panel of the workspace, in the order in which the panels of one side stand at first. */
internal enum class PanelKey(val side: Edge, val foldedAtFirst: Boolean = false) {
    Hierarchy(Edge.Left),
    Bones(Edge.Left),
    Symmetry(Edge.Right),
    Transform(Edge.Right),
    Organic(Edge.Right),
    Modifiers(Edge.Right),
    SculptBrush(Edge.Right),
    SculptLayers(Edge.Right),
    SculptFaceGroups(Edge.Right),
    PaintBrush(Edge.Right),
    PaintLayers(Edge.Right),
    FaceGroups(Edge.Right, foldedAtFirst = true),
    TextureSet(Edge.Right, foldedAtFirst = true),
    UvSettings(Edge.Right),
    NodeSettings(Edge.Right),
    Skeleton(Edge.Right),
    WeightBrush(Edge.Right),
    Bone(Edge.Right),
    Pose(Edge.Right),

    /** Not ShapeKeys, whose place among the panels of Edit a kept layout may still have. */
    RigShapeKeys(Edge.Right),
}

private val LEFT_WIDTH = 264.dp
private val RIGHT_WIDTH = 316.dp
private val RIGHT_WIDTH_NARROW = 240.dp
private val NARROW_WINDOW = 1100.dp

/** How wide the columns of panels are until they are sized by hand: the right one is narrower in a narrow window. */
internal class ColumnWidths {
    private val wide = mutableStateMapOf(Edge.Left to LEFT_WIDTH, Edge.Right to RIGHT_WIDTH)
    val bySide: Map<Edge, Dp> get() = wide

    /** Whether the right one is the narrower one now. */
    var narrow by mutableStateOf(false)
        private set

    fun fitTo(window: Dp) {
        if (narrow == window < NARROW_WINDOW) return
        narrow = !narrow
        wide[Edge.Right] = if (narrow) RIGHT_WIDTH_NARROW else RIGHT_WIDTH
    }
}

internal val PANEL_MARGINS =
    PaddingValues(start = FLOATING_PANEL_GAP, top = FLOATING_PANEL_GAP, end = FLOATING_PANEL_GAP, bottom = PANELS_CLEAR_OF_FOOT)

/**
 * Where the panels stand at first and after Reset layout, or as they were [saved] by a version that kept them itself.
 */
internal fun firstPanelPlaces(saved: String? = null, columns: ColumnWidths = ColumnWidths()): PanelPlaces {
    val (left, right) = PanelKey.entries.partition { it.side == Edge.Left }
    return PanelPlaces(
        left = left.map { it.name },
        right = right.map { it.name },
        folded = PanelKey.entries.filter { it.foldedAtFirst }.mapTo(HashSet()) { it.name },
        wide = columns.bySide,
        saved = saved,
    ).withEyeRoom()
}

internal val sceneColumns = ColumnWidths()

/** The layout of every scene's window. */
internal val sceneLayout = KeptLayout("scene", setOf(Ditto3dStrings.paintDynamics())) { firstPanelPlaces(it, sceneColumns) }

/** A panel of the workspace, for one thing. Rows of the toolkit in it share one label column. [empty] where its list has nothing yet. */
internal fun workspacePanel(
    key: PanelKey,
    title: String,
    icon: ImageVector? = null,
    scrolls: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    menu: () -> List<MenuEntry> = { emptyList() },
    onRename: ((String) -> Unit)? = null,
    empty: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
): PanelSpec = PanelSpec(key.name, title, onRename, icon, actions, menu, scrolls = scrolls, empty = empty) {
    ToolkitLabelColumn(narrow = key.side == Edge.Right && sceneColumns.narrow) { if (scrolls) DragScrolledRows(content) else content() }
}

/** One label column for the toolkit's rows in [content]. */
@Composable
internal fun ToolkitLabelColumn(narrow: Boolean = false, content: @Composable () -> Unit) {
    val column = remember(narrow) { LabelColumn(if (narrow) LABEL_WIDTHS.start else LABEL_WIDTH, range = LABEL_WIDTHS) }
    CompositionLocalProvider(LocalLabelColumn provides column, content = content)
}

private val LABEL_WIDTH = 112.dp
private val LABEL_WIDTHS = 96.dp..180.dp
