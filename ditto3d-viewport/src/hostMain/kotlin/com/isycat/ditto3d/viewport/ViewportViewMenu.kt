package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.ShadingMode

data class ViewMenuLabels(
    val orthographic: String = "Orthographic",
    val perspective: String = "Perspective",
    val perspWithOrthoFaces: String = "Perspective with ortho faces",
    val orthoWhenFaceOn: String = "Ortho when orbited face-on",
    val projectionTitle: String = "Projection",
    val orbitTitle: String = "Orbit around",
    val orbitSelection: String = "Selection",
    val orbitCursor: String = "Cursor",
    val orbitView: String = "View",
    val shadingTitle: String = "Shading",
    val shadingStudio: String = "Studio PBR",
    val shadingSculptClay: String = "Sculpt clay",
    val shadingSolidSimple: String = "Simple solid",
    val shadingMatCap: String = "MatCap",
    val shadingWireframe: String = "Wireframe",
    val shadingXRay: String = "X-Ray",
    val paint: String = "Paint",
    val grid: String = "Grid",
    val background: String = "Background",
    val bloom: String = "Bloom",
    val heightDisplacement: String = "Height displacement",
    val texture2dView: String = "2D texture view",
    val channelTitle: String = "Channel",
    val channelLabels: Map<PbrChannelSolo, String> = emptyMap(),
    val resetLayout: String = "Reset panel layout",
    val resetView: String = "Reset view",
    val resetShortcut: String? = "F",
)

data class ViewMenuActions(
    val projection: ProjectionMode,
    val orthoWhenFaceOn: Boolean,
    val orbitAbout: OrbitAbout,
    val shading: ShadingMode,
    val channelSolo: PbrChannelSolo = PbrChannelSolo.Lit,
    val customChannelSolo: String? = null,
    val customChannels: List<String> = emptyList(),
    /** Whether the meshes show their paint, or null where they always do. */
    val showPaint: Boolean? = null,
    val showGrid: Boolean,
    val showBackground: Boolean = false,
    /** How strong the wireframe over the model is. */
    val wireframe: MenuEntry? = null,
    /** How strong the bones over the model are. */
    val bones: MenuEntry? = null,
    val bloom: Boolean = true,
    val heightDisplacement: Boolean = true,
    val show2dTextureView: Boolean? = null,
    val labels: ViewMenuLabels = ViewMenuLabels(),
    val onSetProjection: (ProjectionMode) -> Unit,
    val onToggleOrthoWhenFaceOn: () -> Unit,
    val onSetOrbitAbout: (OrbitAbout) -> Unit,
    val onSetShading: (ShadingMode) -> Unit,
    val onSetChannelSolo: ((PbrChannelSolo) -> Unit)? = null,
    val onSetCustomChannelSolo: ((String?) -> Unit)? = null,
    val onTogglePaint: () -> Unit = {},
    val onToggleGrid: () -> Unit,
    val onToggleBackground: () -> Unit = {},
    val onToggleBloom: () -> Unit = {},
    val onToggleHeightDisplacement: () -> Unit = {},
    /** How far the height map moves the surface, or null while it moves nothing. */
    val depth: MenuEntry? = null,
    val onToggle2dTextureView: (() -> Unit)? = null,
    val secondView: SecondViewEntry? = null,
    val onResetLayout: (() -> Unit)? = null,
    val onResetView: () -> Unit,
)

/** Where a view's eye stands from its bottom right corner: in the corner of a [small] view, and clear of the panels in a large one. */
fun eyePadding(insets: ViewportHudInsets, small: Boolean = false): PaddingValues =
    if (small) PaddingValues(FLOATING_GAP) else PaddingValues(end = insets.eyeEnd, bottom = FLOATING_PANEL_GAP)

/** The bare eye at a view's bottom right with the menu of how the view looks. */
@Composable
fun ViewportViewMenu(actions: ViewMenuActions, modifier: Modifier = Modifier, small: Boolean = false) =
    ViewEye(modifier, small) { viewMenuEntries(actions) }

/** A submenu of [choices] of which one holds. Its row has the name of the set, never that of the choice. */
fun choiceMenu(title: String, choices: List<MenuEntry>) = MenuItem(title, submenu = { choices })

/** What the view menu lists. Only the resets close it: everything else is ticked, and tried out on the view behind it. */
internal fun viewMenuEntries(actions: ViewMenuActions): List<MenuEntry> = buildList {
    add(projection(actions))
    add(orbit(actions))
    add(shading(actions))
    channels(actions)?.let { add(it) }
    add(MenuLine)
    addAll(overlays(actions))
    addAll(shownViews(actions))
    add(MenuLine)
    addAll(resets(actions))
}

private fun projection(actions: ViewMenuActions): MenuItem {
    val l = actions.labels
    fun item(name: String, mode: ProjectionMode) = MenuItem(name, checked = actions.projection == mode) { actions.onSetProjection(mode) }
    val modes = listOf(
        item(l.orthographic, ProjectionMode.Orthographic),
        item(l.perspective, ProjectionMode.Perspective),
        item(l.perspWithOrthoFaces, ProjectionMode.PerspectiveWithOrthoFaces),
    )
    if (actions.projection != ProjectionMode.PerspectiveWithOrthoFaces) return choiceMenu(l.projectionTitle, modes)
    val faceOn = MenuItem(l.orthoWhenFaceOn, checked = actions.orthoWhenFaceOn, onClick = actions.onToggleOrthoWhenFaceOn)
    return choiceMenu(l.projectionTitle, modes + faceOn)
}

private fun orbit(actions: ViewMenuActions): MenuItem {
    val l = actions.labels
    fun item(name: String, about: OrbitAbout) = MenuItem(name, checked = actions.orbitAbout == about) { actions.onSetOrbitAbout(about) }
    return choiceMenu(
        l.orbitTitle,
        listOf(
            item(l.orbitSelection, OrbitAbout.Selection),
            item(l.orbitCursor, OrbitAbout.Cursor),
            item(l.orbitView, OrbitAbout.View),
        ),
    )
}

private fun shading(actions: ViewMenuActions): MenuItem {
    val l = actions.labels
    fun item(name: String, mode: ShadingMode) = MenuItem(name, checked = actions.shading == mode) { actions.onSetShading(mode) }
    return choiceMenu(
        l.shadingTitle,
        listOf(
            item(l.shadingStudio, ShadingMode.StudioPbr),
            item(l.shadingSculptClay, ShadingMode.SculptClay),
            item(l.shadingSolidSimple, ShadingMode.SolidSimple),
            item(l.shadingMatCap, ShadingMode.MatCap),
            item(l.shadingWireframe, ShadingMode.Wireframe),
            item(l.shadingXRay, ShadingMode.XRay),
        ),
    )
}

/** The channels that can be shown alone, or null where the view shows none. */
private fun channels(actions: ViewMenuActions): MenuItem? {
    val show = actions.onSetChannelSolo ?: return null
    val title = actions.labels.channelTitle
    val standard = PbrChannelSolo.entries.map { channel ->
        val shown = actions.customChannelSolo == null && actions.channelSolo == channel
        MenuItem(actions.labels.channelLabels[channel] ?: channel.name, checked = shown) { show(channel) }
    }
    val showCustom = actions.onSetCustomChannelSolo
    if (actions.customChannels.isEmpty() || showCustom == null) return choiceMenu(title, standard)
    val custom = actions.customChannels.map { name -> MenuItem(name, checked = actions.customChannelSolo == name) { showCustom(name) } }
    return choiceMenu(title, standard + MenuLine + custom)
}

private fun overlays(actions: ViewMenuActions): List<MenuEntry> {
    val l = actions.labels
    return listOfNotNull(
        actions.showPaint?.let { shown -> MenuItem(l.paint, checked = shown, onClick = actions.onTogglePaint) },
        MenuItem(l.grid, checked = actions.showGrid, onClick = actions.onToggleGrid),
        MenuItem(l.background, checked = actions.showBackground, onClick = actions.onToggleBackground),
        actions.wireframe,
        actions.bones,
        MenuItem(l.bloom, checked = actions.bloom, onClick = actions.onToggleBloom),
        MenuItem(l.heightDisplacement, checked = actions.heightDisplacement, onClick = actions.onToggleHeightDisplacement),
        actions.depth,
    )
}

private fun shownViews(actions: ViewMenuActions): List<MenuItem> = listOfNotNull(
    actions.onToggle2dTextureView?.let { toggle ->
        MenuItem(actions.labels.texture2dView, checked = actions.show2dTextureView == true, onClick = toggle)
    },
    actions.secondView?.let { MenuItem(it.name, checked = it.shown, onClick = it.onToggle) },
)

private fun resets(actions: ViewMenuActions): List<MenuItem> {
    val l = actions.labels
    return listOfNotNull(
        actions.onResetLayout?.let { MenuItem(l.resetLayout, onClick = it) },
        MenuItem(l.resetView, keys = l.resetShortcut.orEmpty(), onClick = actions.onResetView),
    )
}
