package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.isycat.ditto3d.core.MultiresInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.canvasPointerDrag
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LabelColumn
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.rememberHover
import kotlin.math.hypot
import kotlin.math.roundToInt

private val SCULPT_BTN_SIZE = 34.dp
private val SCULPT_ICON_SIZE = 18.dp
private val SCULPT_BTN_CORNER = 6.dp
private val SCULPT_BTN_GAP = 2.dp
private val SCULPT_INSERT_BAR_W = 2.dp
private val SCULPT_INSERT_BAR_H = 24.dp
private val MORE_MENU_CORNER = 10.dp
private val MORE_MENU_MIN_W = 216.dp
private val MORE_MENU_MAX_W = 280.dp
private val MORE_MENU_MAX_H = 440.dp
private val MORE_ROW_H = 30.dp
private val MORE_ROW_ICON = 16.dp
private val MORE_GAP = 6.dp
private val TIP_GAP = 8.dp
private val FILTER_POPUP_W = 286.dp
private val FILTER_POPUP_PAD = 10.dp
private val FILTER_TAB_CORNER = 6.dp
private val FILTER_LABEL_W = 84.dp
private const val FILTER_LABEL_MIN_W = 72.0
private const val FILTER_LABEL_MAX_W = 120.0
private const val BAR_DRAG_SLOP_PX = 6f
private const val POPUP_DRAG_OUT_PX = 20f
private const val MORE_DROP_INFLATE_PX = 10f
private const val DRAG_ALPHA = 0.84f
private const val DRAG_Z = 10f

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
    BrushKind.Simplify -> Ditto3dStrings.brushSimplify()
    BrushKind.Mask -> Ditto3dStrings.brushMask()
    BrushKind.Boundary -> "Boundary"
    BrushKind.MultiPlaneScrape -> "Multi-plane Scrape"
    BrushKind.FaceSet -> "Face Set"
    BrushKind.SceneProject -> "Scene Project"
    BrushKind.WeightPaint -> "Weight Paint"
    BrushKind.VertexPaint -> "Vertex Paint"
    BrushKind.PaintSmear -> "Smear"
}

private class SculptBrushBarDrag(
    val isDragging: Boolean,
    val translationX: Float,
    val onStart: () -> Unit,
    val onMove: (totalDx: Float, rootPos: Offset) -> Unit,
    val onEnd: () -> Unit,
)

@Composable
internal fun SculptActionButtons(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val pinned = Ditto3dPreferencesPages.pinnedSculptBrushes
    val overflow = Ditto3dPreferencesPages.overflowSculptBrushes()
    val pitchPx = with(LocalDensity.current) { (SCULPT_BTN_SIZE + SCULPT_BTN_GAP).toPx() }

    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragTarget by remember { mutableIntStateOf(-1) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dropOnMore by remember { mutableStateOf(false) }
    var moreBounds by remember { mutableStateOf<Rect?>(null) }
    var moreOpen by remember { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(false) }
    var activeFilterTab by remember { mutableStateOf(SculptFilterTab.Mesh) }

    val activeMesh = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked }
    val activeMeshId = activeMesh?.id
    LaunchedEffect(activeMeshId, doc.state.revision) {
        doc.activeMultiresInfo = if (activeMeshId != null) {
            doc.primitives.multires.info(activeMeshId)
        } else {
            MultiresInfo()
        }
    }

    for (idx in pinned.indices) {
        val kind = pinned[idx]
        val isDragging = dragFrom == idx
        val showBefore = dragFrom >= 0 && !dropOnMore && dragTarget == idx && dragFrom > idx
        val showAfter = dragFrom >= 0 && !dropOnMore && dragTarget == idx && dragFrom < idx
        if (showBefore) {
            Box(Modifier.size(SCULPT_INSERT_BAR_W, SCULPT_INSERT_BAR_H).background(colors.accent, RoundedCornerShape(1.dp)))
        }
        DraggableSculptBrushButton(
            doc = doc,
            kind = kind,
            canUnpin = pinned.size > 1,
            drag = SculptBrushBarDrag(
                isDragging = isDragging,
                translationX = if (isDragging) dragOffsetX else 0f,
                onStart = {
                    dragFrom = idx
                    dragTarget = idx
                    dragOffsetX = 0f
                    dropOnMore = false
                },
                onMove = { totalDx, rootPos ->
                    dragOffsetX = totalDx
                    val overMore = moreBounds?.inflate(MORE_DROP_INFLATE_PX)?.contains(rootPos) == true && pinned.size > 1
                    dropOnMore = overMore
                    if (!overMore) {
                        val shift = (totalDx / pitchPx).roundToInt()
                        dragTarget = (idx + shift).coerceIn(0, pinned.lastIndex)
                    }
                },
                onEnd = {
                    val from = dragFrom
                    val to = dragTarget
                    val sendToMore = dropOnMore
                    dragFrom = -1
                    dragTarget = -1
                    dragOffsetX = 0f
                    dropOnMore = false
                    when {
                        sendToMore && from in pinned.indices -> Ditto3dPreferencesPages.unpinSculptBrush(pinned[from])
                        from in pinned.indices && to in pinned.indices && from != to ->
                            Ditto3dPreferencesPages.movePinnedSculptBrush(from, to)
                    }
                },
            ),
        )
        if (showAfter) {
            Box(Modifier.size(SCULPT_INSERT_BAR_W, SCULPT_INSERT_BAR_H).background(colors.accent, RoundedCornerShape(1.dp)))
        }
    }

    val activeInOverflow = doc.activeBrush in overflow
    val moreShape = RoundedCornerShape(SCULPT_BTN_CORNER)
    Box(
        modifier = Modifier
            .onGloballyPositioned { moreBounds = it.boundsInRoot() }
            .then(
                if (dropOnMore) {
                    Modifier.border(1.5.dp, colors.accent, moreShape).background(colors.accent.copy(alpha = 0.22f), moreShape)
                } else {
                    Modifier
                },
            ),
    ) {
        BarIcon(
            icon = Ditto3dSculptBrushIcons.moreEllipsis,
            tooltip = if (dropOnMore) "Drop to move to More Brushes" else Ditto3dStrings.brushMore(),
            selected = moreOpen || activeInOverflow || dropOnMore,
        ) {
            moreOpen = !moreOpen
        }
        if (moreOpen) {
            MoreSculptBrushesPopup(
                doc = doc,
                overflow = overflow,
                isDefaultBar = pinned == Ditto3dPreferencesPages.DEFAULT_PINNED_SCULPT_BRUSHES,
                onDismiss = { moreOpen = false },
            )
        }
    }

    BarDivider()

    Box {
        BarIcon(
            icon = Icons.Filter,
            tooltip = Ditto3dStrings.sculptActionFilters(),
            selected = filtersOpen,
            enabled = activeMeshId != null,
        ) {
            filtersOpen = !filtersOpen
        }
        if (filtersOpen && activeMeshId != null) {
            SculptFiltersPopup(
                doc = doc,
                meshId = activeMeshId,
                activeTab = activeFilterTab,
                onSelectTab = { activeFilterTab = it },
                onDismiss = { filtersOpen = false },
            )
        }
    }

    BarMenuButton(
        icon = Icons.Layers,
        tooltip = Ditto3dStrings.multiresSection(),
        enabled = activeMeshId != null,
        items = { Ditto3dModeMenus.sculptMultiresMenuItems(doc) },
    )
}

@Composable
private fun DraggableSculptBrushButton(doc: Ditto3dDocument, kind: BrushKind, canUnpin: Boolean, drag: SculptBrushBarDrag) {
    val colors = LocalColors.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(SCULPT_BTN_CORNER)
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var pressRoot by remember { mutableStateOf(Offset.Zero) }
    var dragging by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    val selected = doc.activeBrush == kind
    val label = sculptBrushLabel(kind)
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    val tint = if (selected) colors.accent else colors.text

    Box(
        modifier = Modifier
            .zIndex(if (drag.isDragging) DRAG_Z else 0f)
            .graphicsLayer {
                translationX = drag.translationX
                alpha = if (drag.isDragging) DRAG_ALPHA else 1f
            },
    ) {
        Box(
            modifier = Modifier
                .size(SCULPT_BTN_SIZE)
                .onGloballyPositioned { coords = it }
                .clip(shape)
                .background(bg)
                .hoverable(hover.source)
                .pointerHoverIcon(PointerIcon.Hand)
                .canvasPointerDrag(
                    onPress = { s ->
                        if (s.secondary) {
                            menuOpen = true
                            dragging = false
                        } else {
                            pressRoot = coords?.localToRoot(Offset(s.x, s.y)) ?: Offset(s.x, s.y)
                            dragging = false
                        }
                    },
                    onDrag = { s ->
                        if (s.secondary) return@canvasPointerDrag
                        val rootPos = coords?.localToRoot(Offset(s.x, s.y)) ?: Offset(s.x, s.y)
                        val totalDx = rootPos.x - pressRoot.x
                        val totalDy = rootPos.y - pressRoot.y
                        if (!dragging && hypot(totalDx, totalDy) > BAR_DRAG_SLOP_PX) {
                            dragging = true
                            drag.onStart()
                        }
                        if (dragging) drag.onMove(totalDx, rootPos)
                    },
                    onRelease = {
                        if (dragging) {
                            dragging = false
                            drag.onEnd()
                        } else if (!menuOpen) {
                            doc.studio.selectBrush(kind)
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Ditto3dSculptBrushIcons.forBrush(kind), size = SCULPT_ICON_SIZE, tint = tint)
        }

        if (hover.hovered && !drag.isDragging && !menuOpen) {
            BrushHoverTooltip(label)
        }

        if (menuOpen) {
            ActionBarPopupMenu(
                onDismiss = { menuOpen = false },
                items = buildList {
                    if (canUnpin) {
                        add(
                            MenuItem(label = "Move to More Brushes", icon = Ditto3dSculptBrushIcons.moreEllipsis) {
                                Ditto3dPreferencesPages.unpinSculptBrush(kind)
                            },
                        )
                    }
                    if (Ditto3dPreferencesPages.pinnedSculptBrushes != Ditto3dPreferencesPages.DEFAULT_PINNED_SCULPT_BRUSHES) {
                        add(
                            MenuItem(label = "Reset Brush Bar") {
                                Ditto3dPreferencesPages.resetPinnedSculptBrushes()
                            },
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun BrushHoverTooltip(text: String) {
    val colors = LocalColors.current
    val type = LocalType.current
    val gapPx = with(LocalDensity.current) { TIP_GAP.roundToPx() }
    val provider = remember(gapPx) { CenteredAbovePositionProvider(gapPx) }
    Popup(
        popupPositionProvider = provider,
        properties = PopupProperties(focusable = false),
    ) {
        Ditto3dTheme {
            val shape = RoundedCornerShape(6.dp)
            Box(
                modifier = Modifier
                    .shadow(6.dp, shape)
                    .clip(shape)
                    .background(colors.panelRaised)
                    .border(1.dp, colors.borderStrong, shape)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Label(text, style = type.small, color = colors.text, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MoreSculptBrushesPopup(doc: Ditto3dDocument, overflow: List<BrushKind>, isDefaultBar: Boolean, onDismiss: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val gapPx = with(LocalDensity.current) { MORE_GAP.roundToPx() }
    val provider = remember(gapPx) { EndAbovePositionProvider(gapPx) }
    val shape = RoundedCornerShape(MORE_MENU_CORNER)

    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
        onPreviewKeyEvent = { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                onDismiss()
                true
            } else {
                false
            }
        },
    ) {
        Ditto3dTheme {
            Column(
                modifier = Modifier
                    .shadow(10.dp, shape)
                    .clip(shape)
                    .background(colors.panelRaised)
                    .border(1.dp, colors.borderStrong, shape)
                    .padding(4.dp)
                    .width(IntrinsicSize.Max)
                    .widthIn(min = MORE_MENU_MIN_W, max = MORE_MENU_MAX_W),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (overflow.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Label("All brushes are on the bar", style = type.small, color = colors.textMuted)
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = MORE_MENU_MAX_H)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        for (kind in overflow) {
                            MoreBrushRow(
                                kind = kind,
                                selected = doc.activeBrush == kind,
                                onSelect = {
                                    doc.studio.selectBrush(kind)
                                    onDismiss()
                                },
                                onPinToBar = {
                                    Ditto3dPreferencesPages.pinSculptBrush(kind)
                                    doc.studio.selectBrush(kind)
                                    onDismiss()
                                },
                            )
                        }
                    }
                }
                if (!isDefaultBar) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .height(1.dp)
                            .background(colors.borderStrong.copy(alpha = 0.72f)),
                    )
                    ResetBrushBarRow(
                        onClick = {
                            Ditto3dPreferencesPages.resetPinnedSculptBrushes()
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreBrushRow(kind: BrushKind, selected: Boolean, onSelect: () -> Unit, onPinToBar: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(SCULPT_BTN_CORNER)
    var pressPos by remember { mutableStateOf(Offset.Zero) }
    var draggedOut by remember { mutableStateOf(false) }

    val bg = when {
        draggedOut -> colors.accent.copy(alpha = 0.22f)
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }
    val iconTint = if (selected || draggedOut) colors.accent else colors.textSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(MORE_ROW_H)
            .clip(shape)
            .background(bg)
            .hoverable(hover.source)
            .padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(MORE_ROW_H)
                .pointerHoverIcon(PointerIcon.Hand)
                .canvasPointerDrag(
                    onPress = { s ->
                        pressPos = Offset(s.x, s.y)
                        draggedOut = false
                    },
                    onDrag = { s ->
                        if (!draggedOut && hypot(s.x - pressPos.x, s.y - pressPos.y) > POPUP_DRAG_OUT_PX) {
                            draggedOut = true
                        }
                    },
                    onRelease = {
                        if (draggedOut) {
                            draggedOut = false
                            onPinToBar()
                        } else {
                            onSelect()
                        }
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Ditto3dSculptBrushIcons.forBrush(kind), size = MORE_ROW_ICON, tint = iconTint)
            Label(sculptBrushLabel(kind), style = type.body, color = colors.text, maxLines = 1)
        }
        IconButton(
            icon = Icons.Plus,
            tooltip = "Move to Brush Bar",
            size = 22.dp,
            iconSize = 12.dp,
            tint = if (hover.hovered) colors.text else colors.textMuted,
            onClick = onPinToBar,
        )
    }
}

@Composable
private fun ResetBrushBarRow(onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(SCULPT_BTN_CORNER)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(MORE_ROW_H)
            .clip(shape)
            .background(if (hover.hovered) colors.hover else Color.Transparent)
            .hoverable(hover.source)
            .pointerHoverIcon(PointerIcon.Hand)
            .canvasPointerDrag(onRelease = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Label("Reset Brush Bar", style = type.small, color = colors.textSecondary, maxLines = 1)
    }
}

private enum class SculptFilterTab {
    Mesh,
    Cloth,
    Color,
    ;

    fun localizedLabel(): String = when (this) {
        Mesh -> Ditto3dStrings.sculptFilterTabMesh()
        Cloth -> Ditto3dStrings.sculptFilterTabCloth()
        Color -> Ditto3dStrings.sculptFilterTabColor()
    }
}

@Composable
private fun SculptFiltersPopup(
    doc: Ditto3dDocument,
    meshId: Long,
    activeTab: SculptFilterTab,
    onSelectTab: (SculptFilterTab) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalColors.current
    val gapPx = with(LocalDensity.current) { MORE_GAP.roundToPx() }
    val provider = remember(gapPx) { EndAbovePositionProvider(gapPx) }
    val shape = RoundedCornerShape(MORE_MENU_CORNER)
    val labelColumn = remember { LabelColumn(FILTER_LABEL_W, FILTER_LABEL_MIN_W..FILTER_LABEL_MAX_W) {} }

    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
        onPreviewKeyEvent = { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                onDismiss()
                true
            } else {
                false
            }
        },
    ) {
        Ditto3dTheme {
            CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
                Column(
                    modifier = Modifier
                        .shadow(10.dp, shape)
                        .clip(shape)
                        .background(colors.panelRaised)
                        .border(1.dp, colors.borderStrong, shape)
                        .width(FILTER_POPUP_W)
                        .padding(FILTER_POPUP_PAD),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (tab in SculptFilterTab.entries) {
                            SculptFilterTabPill(
                                label = tab.localizedLabel(),
                                selected = tab == activeTab,
                                onClick = { onSelectTab(tab) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    when (activeTab) {
                        SculptFilterTab.Mesh -> SculptMeshFilterContent(doc, meshId)
                        SculptFilterTab.Cloth -> SculptClothFilterContent(doc, meshId)
                        SculptFilterTab.Color -> SculptColorFilterContent(doc, meshId)
                    }
                }
            }
        }
    }
}

@Composable
private fun SculptFilterTabPill(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(FILTER_TAB_CORNER)
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> colors.field
    }
    Box(
        modifier = modifier
            .height(26.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, if (selected) colors.accent else colors.border, shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center,
    ) {
        Label(
            text = label,
            style = type.small,
            color = if (selected) colors.accent else colors.text,
            maxLines = 1,
        )
    }
}

private class CenteredAbovePositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val rawX = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
        val maxX = (windowSize.width - popupContentSize.width - gapPx).coerceAtLeast(0)
        val x = rawX.coerceIn(gapPx.coerceAtMost(maxX), maxX)
        val y = (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(gapPx)
        return IntOffset(x, y)
    }
}

private class EndAbovePositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val rawX = anchorBounds.right - popupContentSize.width
        val maxX = (windowSize.width - popupContentSize.width - gapPx).coerceAtLeast(0)
        val x = rawX.coerceIn(gapPx.coerceAtMost(maxX), maxX)
        val aboveY = anchorBounds.top - popupContentSize.height - gapPx
        val maxY = (windowSize.height - popupContentSize.height - gapPx).coerceAtLeast(0)
        val y = if (aboveY >= gapPx) aboveY else (anchorBounds.bottom + gapPx).coerceIn(0, maxY)
        return IntOffset(x, y)
    }
}
