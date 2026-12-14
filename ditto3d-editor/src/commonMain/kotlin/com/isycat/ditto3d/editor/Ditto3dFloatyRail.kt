package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SymmetryLinkMode
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.ViewMenuDefaults
import com.isycat.ditto3d.viewport.canvasPointerDrag
import com.isycat.ditto3d.viewport.horizontalResizeCursor
import com.isycat.ditto3d.viewport.verticalResizeCursor
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LabelColumn
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.LocalType
import toolkit.ui.rememberHover

internal const val FLOATY_PANE_SYMMETRY = "symmetry"

private val VIEWCUBE_CLEARANCE_TOP = 134.dp
private val RAIL_BUTTON_GAP = 6.dp
private val POPUP_GAP_FROM_RAIL = 8.dp
private val DEFAULT_POPUP_WIDTH = 284.dp
private val MIN_POPUP_WIDTH = 220.dp
private val MAX_POPUP_WIDTH = 440.dp
private val MIN_POPUP_HEIGHT = 120.dp
private val MAX_POPUP_HEIGHT = 520.dp
private val POPUP_CORNER = 12.dp
private val POPUP_HEADER_HEIGHT = 34.dp
private val POPUP_BODY_VPAD = 8.dp
private val EDGE_HANDLE_SIZE = 7.dp
private const val FLOATY_Z = 3f
private const val POPUP_ALPHA = 0.80f
private const val POPUP_BORDER_ALPHA = 0.65f

private data class FloatyToolSpec(
    val id: String,
    val icon: ImageVector,
    val tooltip: String,
    val title: String,
    val content: @Composable ColumnScope.() -> Unit,
)

/**
 * Shared-mode floaty icon rail anchored cleanly below the Orientation Cube (matching the View
 * Settings icon style & placement), opening translucent pane-styled popups in a vertical stack
 * to the left of the rail so multiple popups can stay open at once with shared resizable width
 * and per-popup resizable height (non-fill layout).
 */
@Composable
internal fun BoxScope.Ditto3dFloatyRail(doc: Ditto3dDocument, rightInset: Dp) {
    if (doc.state.macroMode != MacroMode.Model) return
    val specs = listOf(
        FloatyToolSpec(
            id = FLOATY_PANE_SYMMETRY,
            icon = Ditto3dActionIcons.symmetry,
            tooltip = "Symmetry Settings",
            title = "Symmetry",
            content = { SymmetryFloatyBody(doc) },
        ),
    )

    var sharedWidth by remember { mutableStateOf(DEFAULT_POPUP_WIDTH) }
    val customHeights = remember { mutableStateMapOf<String, Dp>() }
    val openSpecs = specs.filter { it.id in doc.openFloatyPanes }

    Row(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .zIndex(FLOATY_Z)
            .padding(top = VIEWCUBE_CLEARANCE_TOP, end = rightInset + 2.dp),
        horizontalArrangement = Arrangement.spacedBy(POPUP_GAP_FROM_RAIL),
        verticalAlignment = Alignment.Top,
    ) {
        if (openSpecs.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(FLOATING_PANEL_GAP)) {
                for (spec in openSpecs) {
                    FloatyPopupPane(
                        title = spec.title,
                        width = sharedWidth,
                        explicitHeight = customHeights[spec.id],
                        onResizeWidth = { sharedWidth = it.coerceIn(MIN_POPUP_WIDTH, MAX_POPUP_WIDTH) },
                        onResizeHeight = { next ->
                            if (next == null) {
                                customHeights.remove(spec.id)
                            } else {
                                customHeights[spec.id] = next.coerceIn(MIN_POPUP_HEIGHT, MAX_POPUP_HEIGHT)
                            }
                        },
                        onClose = { doc.openFloatyPanes.remove(spec.id) },
                        content = spec.content,
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(RAIL_BUTTON_GAP)) {
            for (spec in specs) {
                val active = spec.id in doc.openFloatyPanes
                IconButton(
                    icon = spec.icon,
                    tooltip = spec.tooltip,
                    selected = active,
                    size = ViewMenuDefaults.BUTTON_SIZE,
                    iconSize = ViewMenuDefaults.ICON_SIZE,
                    onClick = {
                        if (active) doc.openFloatyPanes.remove(spec.id) else doc.openFloatyPanes.add(spec.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun FloatyPopupPane(
    title: String,
    width: Dp,
    explicitHeight: Dp?,
    onResizeWidth: (Dp) -> Unit,
    onResizeHeight: (Dp?) -> Unit,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val density = LocalDensity.current
    val shape = RoundedCornerShape(POPUP_CORNER)
    var headerHeightDp by remember { mutableStateOf(POPUP_HEADER_HEIGHT) }
    var bodyHeightDp by remember { mutableStateOf(0.dp) }
    val naturalContentHeight = (headerHeightDp + bodyHeightDp).coerceAtMost(MAX_POPUP_HEIGHT)
    val clampedExplicit = explicitHeight?.let { h ->
        if (bodyHeightDp > 0.dp && h >= naturalContentHeight) null else h.coerceIn(MIN_POPUP_HEIGHT, MAX_POPUP_HEIGHT)
    }
    val heightMod = if (clampedExplicit != null) Modifier.height(clampedExplicit) else Modifier.heightIn(max = MAX_POPUP_HEIGHT)

    Box(
        modifier = Modifier
            .width(width)
            .then(heightMod)
            .graphicsLayer()
            .clip(shape)
            .background(colors.panel.copy(alpha = POPUP_ALPHA), shape)
            .border(1.dp, colors.borderStrong.copy(alpha = POPUP_BORDER_ALPHA), shape),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = POPUP_HEADER_HEIGHT)
                    .onSizeChanged { headerHeightDp = with(density) { it.height.toDp() } }
                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(title, style = type.heading, color = colors.accent, modifier = Modifier.weight(1f))
                IconButton(Icons.Close, "Close $title", size = 20.dp, iconSize = 11.dp, onClick = onClose)
            }
            FloatyPopupBody(clampedExplicit != null, content) { measured ->
                if (measured > 0.dp) bodyHeightDp = measured
            }
        }
        FloatyResizeHandles(width, clampedExplicit, naturalContentHeight, onResizeWidth, onResizeHeight)
    }
}

@Composable
private fun ColumnScope.FloatyPopupBody(scrollable: Boolean, content: @Composable ColumnScope.() -> Unit, onBodyHeight: (Dp) -> Unit) {
    val density = LocalDensity.current
    var labelWidth by remember { mutableStateOf(96.dp) }
    val labelColumn = remember(labelWidth) { LabelColumn(labelWidth, 84.0..156.0) { labelWidth = it } }
    CompositionLocalProvider(LocalLabelColumn provides labelColumn) {
        val measureMod = Modifier
            .fillMaxWidth()
            .onSizeChanged { onBodyHeight(with(density) { it.height.toDp() } + POPUP_BODY_VPAD) }
        if (scrollable) {
            HintedScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                Column(modifier = measureMod, content = content)
            }
        } else {
            Column(modifier = measureMod.padding(horizontal = 10.dp, vertical = 4.dp), content = content)
        }
    }
}

@Composable
private fun BoxScope.FloatyResizeHandles(
    width: Dp,
    clampedExplicit: Dp?,
    naturalContentHeight: Dp,
    onResizeWidth: (Dp) -> Unit,
    onResizeHeight: (Dp?) -> Unit,
) {
    val colors = LocalColors.current
    val density = LocalDensity.current
    var pressX by remember { mutableFloatStateOf(0f) }
    var pressY by remember { mutableFloatStateOf(0f) }
    var dragStartHeightDp by remember { mutableStateOf(0.dp) }
    val bottomHover = rememberHover()
    val leftHover = rememberHover()
    Box(Modifier.matchParentSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(EDGE_HANDLE_SIZE)
                .fillMaxHeight()
                .hoverable(leftHover.source)
                .background(if (leftHover.hovered) colors.accent.copy(alpha = 0.45f) else Color.Transparent)
                .pointerHoverIcon(horizontalResizeCursor)
                .canvasPointerDrag(
                    onPress = { s -> pressX = s.x },
                    onDrag = { s -> onResizeWidth(width + with(density) { (pressX - s.x).toDp() }) },
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(EDGE_HANDLE_SIZE)
                .hoverable(bottomHover.source)
                .background(if (bottomHover.hovered) colors.accent.copy(alpha = 0.45f) else Color.Transparent)
                .pointerHoverIcon(verticalResizeCursor)
                .canvasPointerDrag(
                    onPress = { s ->
                        pressY = s.y
                        dragStartHeightDp = clampedExplicit ?: naturalContentHeight
                    },
                    onDrag = { s ->
                        val maxAllowed = naturalContentHeight.coerceAtLeast(MIN_POPUP_HEIGHT)
                        val candidate = (dragStartHeightDp + with(density) { (s.y - pressY).toDp() })
                            .coerceIn(MIN_POPUP_HEIGHT, maxAllowed)
                        onResizeHeight(if (candidate >= maxAllowed) null else candidate)
                    },
                ),
        )
    }
}

@Composable
private fun SymmetryFloatyBody(doc: Ditto3dDocument) {
    when (doc.state.toolMode) {
        ModelToolMode.MeshEdit -> SymmetryControlsBody(
            doc = doc,
            linkMode = null,
            onChangeLinkMode = null,
            activeSettings = doc.state.sceneSymmetry,
            onUpdateSettings = { t ->
                doc.state = doc.state.copy(sceneSymmetry = t(doc.state.sceneSymmetry))
                doc.requestFastRender()
            },
        )
        ModelToolMode.Sculpt -> {
            val prefs = doc.state.brushPrefs
            SymmetryControlsBody(
                doc = doc,
                linkMode = prefs.symmetryLink,
                onChangeLinkMode = { mode -> doc.updateBrushPrefs { it.copy(symmetryLink = mode) } },
                activeSettings = prefs.effectiveSymmetry(doc.state.sceneSymmetry),
                onUpdateSettings = { t ->
                    if (prefs.symmetryLink == SymmetryLinkMode.Linked) {
                        doc.state = doc.state.copy(sceneSymmetry = t(doc.state.sceneSymmetry))
                    } else {
                        doc.updateBrushPrefs { it.copy(customSymmetry = t(it.customSymmetry)) }
                    }
                    doc.requestFastRender()
                },
            )
        }
        ModelToolMode.Paint -> {
            val brush = doc.state.paintBrush
            SymmetryControlsBody(
                doc = doc,
                linkMode = brush.symmetryLink,
                onChangeLinkMode = { mode -> doc.paint.updateBrush { it.copy(symmetryLink = mode) } },
                activeSettings = brush.effectiveSymmetry(doc.state.sceneSymmetry),
                onUpdateSettings = { t ->
                    if (brush.symmetryLink == SymmetryLinkMode.Linked) {
                        doc.state = doc.state.copy(sceneSymmetry = t(doc.state.sceneSymmetry))
                    } else {
                        doc.paint.updateBrush { it.copy(customSymmetry = t(it.customSymmetry)) }
                    }
                    doc.requestFastRender()
                },
            )
        }
    }
}
