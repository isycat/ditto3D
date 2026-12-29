package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.Tool
import com.isycat.compose.ditto.ToolStock
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.MultiresInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.menuEntries
import toolkit.ui.Icons

internal fun sculptBrushLabel(kind: BrushKind): String = when (kind) {
    BrushKind.Draw -> Ditto3dStrings.brushDraw()
    BrushKind.DrawSharp -> Ditto3dStrings.brushDrawSharp()
    BrushKind.Clay -> Ditto3dStrings.brushClay()
    BrushKind.ClayStrips -> Ditto3dStrings.brushClayStrips()
    BrushKind.Layer -> Ditto3dStrings.brushLayer()
    BrushKind.Inflate -> Ditto3dStrings.brushInflate()
    BrushKind.Blob -> Ditto3dStrings.brushBlob()
    BrushKind.Smooth -> Ditto3dStrings.brushSmooth()
    BrushKind.Flatten -> Ditto3dStrings.brushFlatten()
    BrushKind.Scrape -> Ditto3dStrings.brushScrape()
    BrushKind.Fill -> Ditto3dStrings.brushFill()
    BrushKind.Pinch -> Ditto3dStrings.brushPinch()
    BrushKind.Crease -> Ditto3dStrings.brushCrease()
    BrushKind.Grab -> Ditto3dStrings.brushGrab()
    BrushKind.Elastic -> Ditto3dStrings.brushElastic()
    BrushKind.SnakeHook -> Ditto3dStrings.brushSnakeHook()
    BrushKind.Thumb -> Ditto3dStrings.brushThumb()
    BrushKind.Nudge -> Ditto3dStrings.brushNudge()
    BrushKind.Twist -> Ditto3dStrings.brushTwist()
    BrushKind.Pose -> Ditto3dStrings.brushPose()
    BrushKind.Cloth -> Ditto3dStrings.brushCloth()
    BrushKind.SlideRelax -> Ditto3dStrings.brushSlideRelax()
    BrushKind.Remesh -> Ditto3dStrings.brushRemesh()
    BrushKind.Mask -> Ditto3dStrings.brushMask()
    BrushKind.Boundary -> "Boundary"
    BrushKind.MultiPlaneScrape -> "Multi-plane scrape"
    BrushKind.FaceSet -> "Face set"
    BrushKind.SceneProject -> "Scene project"
    BrushKind.Simplify -> "Simplify"
    BrushKind.WeightPaint -> "Weight paint"
    BrushKind.VertexPaint -> "Vertex paint"
    BrushKind.PaintSmear -> "Smear"
}

/**
 * The brushes that are on the bar, More with the others, and the filter and mesh menus. Brushes are dragged along the
 * bar, onto More to take them off it, and out of More onto it.
 */
@Composable
internal fun SculptActionBar(doc: Ditto3dDocument, place: BarPlace, hudInsets: ViewportHudInsets) {
    MultiresInfoSync(doc)
    val hasMesh = doc.state.activeObject()?.let { it.isMesh && !it.locked } == true
    ModeActionBar(listOf(pinnedBrushes(doc)), place, hudInsets, brushStock(doc)) {
        BarMenuButton(Icons.Filter, Ditto3dStrings.sculptActionFilters(), place, hasMesh) { Ditto3dSculptMenus.sculptFilterMenuItems(doc) }
        BarMenuButton(Icons.Layers, Ditto3dStrings.actionMenuMesh(), place, hasMesh) { Ditto3dSculptMenus.sculptMeshMenuItems(doc) }
    }
}

/** Keeps what the menus say of the levels of the active mesh as it is. */
@Composable
private fun MultiresInfoSync(doc: Ditto3dDocument) {
    val meshId = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked }?.id
    LaunchedEffect(meshId, doc.state.revision) {
        doc.activeMultiresInfo = if (meshId != null) doc.primitives.multires.info(meshId) else MultiresInfo()
    }
}

private fun pinnedBrushes(doc: Ditto3dDocument): List<Tool> = Ditto3dPreferencesPages.pinnedSculptBrushes.mapIndexed { slot, kind ->
    val menu = { Ditto3dSculptMenus.sculptMaskMenuItems(doc).menuEntries() + MenuLine + brushBarMenu(kind) }
    brushTool(doc, kind, Ditto3dKeys.sculptBrushSlots.getOrNull(slot)?.let(doc::toolKeys).orEmpty(), menu.takeIf { kind == BrushKind.Mask })
}

private fun brushTool(doc: Ditto3dDocument, kind: BrushKind, keys: List<String> = emptyList(), menu: (() -> List<MenuEntry>)? = null) =
    Tool(sculptBrushLabel(kind), Ditto3dSculptBrushIcons.forBrush(kind), menu, keys, on = doc.activeBrush == kind) {
        doc.studio.selectBrush(kind)
    }

private fun brushStock(doc: Ditto3dDocument): ToolStock {
    val kinds = BrushKind.entries.associateBy(::sculptBrushLabel)
    return ToolStock(
        name = Ditto3dStrings.brushMore(),
        rest = Ditto3dPreferencesPages.overflowSculptBrushes().map { brushTool(doc, it) },
        drop = Ditto3dStrings.brushMoreDrop(),
        none = Ditto3dStrings.brushBarHasAll(),
        toolMenu = { brushBarMenu(kinds.getValue(it.name)) },
        menu = { if (isFirstBrushBar()) emptyList() else listOf(resetBrushBar(DittoIcons.Undo)) },
        onPlace = { tool, before -> placeSculptBrush(kinds.getValue(tool.name), before) },
    )
}

/** Puts [kind] on the bar with [before] other brushes before it, or under More where that is null. */
internal fun placeSculptBrush(kind: BrushKind, before: Int?) {
    val pages = Ditto3dPreferencesPages
    val from = pages.pinnedSculptBrushes.indexOf(kind)
    when {
        before == null -> pages.unpinSculptBrush(kind)
        from < 0 -> pages.pinSculptBrush(kind, before)
        else -> pages.movePinnedSculptBrush(from, before)
    }
}

private fun brushBarMenu(kind: BrushKind): List<MenuEntry> {
    val pages = Ditto3dPreferencesPages
    return listOf(
        MenuItem(Ditto3dStrings.brushMoveToMore(), enabled = pages.pinnedSculptBrushes.size > 1) { pages.unpinSculptBrush(kind) },
        resetBrushBar(),
    )
}

private fun resetBrushBar(icon: ImageVector? = null) = MenuItem(Ditto3dStrings.brushBarReset(), icon, enabled = !isFirstBrushBar()) {
    Ditto3dPreferencesPages.resetPinnedSculptBrushes()
}

private fun isFirstBrushBar() = Ditto3dPreferencesPages.pinnedSculptBrushes == Ditto3dPreferencesPages.DEFAULT_PINNED_SCULPT_BRUSHES
