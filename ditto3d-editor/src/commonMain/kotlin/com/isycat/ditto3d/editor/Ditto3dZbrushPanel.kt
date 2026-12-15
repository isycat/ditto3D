package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.canvasPointerDrag
import com.isycat.ditto3d.viewport.onSecondaryClick
import kotlinx.coroutines.launch
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.rememberHover
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SCULPT_LAYER_DRAG_SLOP_PX = 4f
private const val SCULPT_LAYER_DRAG_ALPHA = 0.85f
private const val SCULPT_LAYER_DRAG_Z = 10f
private const val SCULPT_STRENGTH_MIN = -1.0
private const val SCULPT_STRENGTH_MAX = 2.0

private class SculptLayerDrag(
    val isDragging: Boolean,
    val translationY: Float,
    val onStart: () -> Unit,
    val onOffsetY: (Float) -> Unit,
    val onEnd: () -> Unit,
)

/**
 * Non-destructive 3D Sculpt Layers inspector section: drag-to-reorder layer stack, active
 * recording selection, mute toggle, overdrive strength `-1..2`, inline delete, right-click menu,
 * and `+` add button at the bottom.
 */
@Composable
internal fun ZbrushSculptLayersSection(doc: Ditto3dDocument) {
    val hasActive = doc.state.activeObject()?.let { !it.locked } == true
    InspectorSection(title = Ditto3dStrings.sculptSectionLayers(), icon = Icons.Layers) {
        SculptLayerList(doc)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(Icons.Plus, Ditto3dStrings.sculptLayerAdd(), enabled = hasActive, size = 24.dp) {
                doc.addSculptLayer()
            }
        }
    }
}

@Composable
private fun SculptLayerList(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val layers = doc.sculptLayers
    if (layers.isEmpty()) return
    val rowPitchPx = with(LocalDensity.current) { (Metrics.rowHeight + 4.dp).toPx() }
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragTarget by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (idx in layers.indices) {
            val layer = layers[idx]
            val isDragging = dragFrom == idx
            val showInsertAbove = dragFrom >= 0 && dragTarget == idx && dragFrom > idx
            val showInsertBelow = dragFrom >= 0 && dragTarget == idx && dragFrom < idx
            if (showInsertAbove) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(colors.accent, RoundedCornerShape(1.dp)))
            }
            SculptLayerRow(
                doc = doc,
                layer = layer,
                layerCount = layers.size,
                drag = SculptLayerDrag(
                    isDragging = isDragging,
                    translationY = if (isDragging) dragOffsetY else 0f,
                    onStart = {
                        dragFrom = idx
                        dragTarget = idx
                        dragOffsetY = 0f
                    },
                    onOffsetY = { totalDy ->
                        dragOffsetY = totalDy
                        val shift = (totalDy / rowPitchPx).roundToInt()
                        dragTarget = (idx + shift).coerceIn(0, layers.lastIndex)
                    },
                    onEnd = {
                        val from = dragFrom
                        val to = dragTarget
                        dragFrom = -1
                        dragTarget = -1
                        dragOffsetY = 0f
                        if (from >= 0 && to >= 0 && from != to) {
                            Ditto3dZbrushActions.moveSculptLayer(doc, from, to)
                        }
                    },
                ),
            )
            if (showInsertBelow) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(colors.accent, RoundedCornerShape(1.dp)))
            }
        }
    }
}

@Composable
private fun SculptLayerRow(doc: Ditto3dDocument, layer: SculptLayerItem, layerCount: Int, drag: SculptLayerDrag) {
    val colors = LocalColors.current
    val hover = rememberHover()
    var menuOpen by remember(layer.index) { mutableStateOf(false) }
    var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var pressRootY by remember { mutableFloatStateOf(0f) }
    var moved by remember { mutableStateOf(false) }
    val selected = doc.activeSculptLayerIndex == layer.index
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> Color.Transparent
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (drag.isDragging) SCULPT_LAYER_DRAG_Z else 0f)
            .graphicsLayer {
                translationY = drag.translationY
                alpha = if (drag.isDragging) SCULPT_LAYER_DRAG_ALPHA else 1f
            }
            .onSecondaryClick {
                Ditto3dZbrushActions.selectSculptLayer(doc, layer.index)
                menuOpen = true
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Metrics.rowHeight + 2.dp)
                .onGloballyPositioned { rowCoords = it }
                .clip(RoundedCornerShape(4.dp))
                .background(bg)
                .hoverable(hover.source)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                icon = if (layer.muted) Icons.EyeOff else Icons.Eye,
                tooltip = if (layer.muted) "Unmute" else "Mute",
                tint = if (layer.muted) colors.textDisabled else colors.textSecondary,
                size = 20.dp,
                iconSize = 12.dp,
                onClick = { Ditto3dZbrushActions.toggleSculptLayerMute(doc, layer.index) },
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(Metrics.rowHeight)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .canvasPointerDrag(
                        onPress = { s ->
                            pressRootY = rowCoords?.localToRoot(Offset(s.x, s.y))?.y ?: s.y
                            moved = false
                        },
                        onDrag = { s ->
                            val rootY = rowCoords?.localToRoot(Offset(s.x, s.y))?.y ?: s.y
                            val totalDy = rootY - pressRootY
                            if (!moved && abs(totalDy) > SCULPT_LAYER_DRAG_SLOP_PX) {
                                moved = true
                                Ditto3dZbrushActions.selectSculptLayer(doc, layer.index)
                                drag.onStart()
                            }
                            if (moved) drag.onOffsetY(totalDy)
                        },
                        onRelease = {
                            if (moved) {
                                moved = false
                                drag.onEnd()
                            } else {
                                Ditto3dZbrushActions.selectSculptLayer(doc, layer.index)
                            }
                        },
                    ),
                contentAlignment = Alignment.CenterStart,
            ) {
                Label(
                    text = layer.name,
                    color = if (layer.muted) colors.textMuted else colors.text,
                    maxLines = 1,
                )
            }
            DpiMatchedSlider(
                value = layer.strength,
                range = SCULPT_STRENGTH_MIN..SCULPT_STRENGTH_MAX,
                onChange = { v -> doc.setSculptLayerStrength(layer.index, v) },
                modifier = Modifier.width(88.dp),
            )
            IconButton(
                icon = Icons.Trash,
                tooltip = "Delete Layer",
                tint = colors.textMuted,
                size = 20.dp,
                iconSize = 12.dp,
                onClick = { Ditto3dZbrushActions.removeSculptLayer(doc, layer.index) },
            )
        }
        if (menuOpen) {
            ActionBarPopupMenu(
                onDismiss = { menuOpen = false },
                preferAbove = false,
                alignEnd = true,
                items = sculptLayerMenuItems(doc, layer, layerCount),
            )
        }
    }
}

private fun sculptLayerMenuItems(doc: Ditto3dDocument, layer: SculptLayerItem, layerCount: Int): List<MenuItem> = buildList {
    add(
        MenuItem(if (layer.muted) Ditto3dStrings.sculptLayerUnmute() else Ditto3dStrings.sculptLayerMute()) {
            Ditto3dZbrushActions.toggleSculptLayerMute(doc, layer.index)
        },
    )
    if (layer.index > 0) {
        add(MenuItem(Ditto3dStrings.sculptLayerMoveUp()) { Ditto3dZbrushActions.moveSculptLayer(doc, layer.index, layer.index - 1) })
    }
    if (layer.index < layerCount - 1) {
        add(MenuItem(Ditto3dStrings.sculptLayerMoveDown()) { Ditto3dZbrushActions.moveSculptLayer(doc, layer.index, layer.index + 1) })
    }
    add(MenuItem(Ditto3dStrings.sculptLayerMergeDown()) { Ditto3dZbrushActions.mergeSculptLayerDown(doc, layer.index) })
    add(
        MenuItem(Ditto3dStrings.sculptLayerDelete(), icon = Icons.Trash) {
            Ditto3dZbrushActions.removeSculptLayer(doc, layer.index)
        },
    )
    add(MenuItem.SEPARATOR)
    add(MenuItem(Ditto3dStrings.sculptLayerBakeAll()) { Ditto3dZbrushActions.bakeAllSculptLayers(doc) })
}

internal object Ditto3dZbrushActions {
    fun selectSculptLayer(doc: Ditto3dDocument, layerIdx: Int) {
        val id = doc.state.activeObjectId ?: return
        if (layerIdx !in doc.sculptLayers.indices) return
        doc.activeSculptLayerIndex = layerIdx
        doc.context.scope.launch {
            doc.primitives.meshTools.setActiveSculptLayer(id, layerIdx)
        }
    }

    fun toggleSculptLayerMute(doc: Ditto3dDocument, layerIdx: Int) {
        val id = doc.state.activeObjectId ?: return
        val cur = doc.sculptLayers.firstOrNull { it.index == layerIdx } ?: return
        val nextMuted = !cur.muted
        doc.sculptLayers = doc.sculptLayers.map { if (it.index == layerIdx) it.copy(muted = nextMuted) else it }
        doc.context.scope.launch {
            doc.primitives.meshTools.setSculptLayerMuted(id, layerIdx, nextMuted)
            doc.refreshGeometryAfterEdit(id)
        }
    }

    fun removeSculptLayer(doc: Ditto3dDocument, layerIdx: Int) {
        val id = doc.state.activeObjectId ?: return
        if (layerIdx !in doc.sculptLayers.indices) return
        val nextList = doc.sculptLayers
            .filter { it.index != layerIdx }
            .mapIndexed { i, item -> item.copy(index = i) }
        val prevActive = doc.activeSculptLayerIndex
        doc.sculptLayers = nextList
        doc.activeSculptLayerIndex = when {
            nextList.isEmpty() -> -1
            prevActive == layerIdx -> layerIdx.coerceAtMost(nextList.lastIndex)
            prevActive > layerIdx -> prevActive - 1
            else -> prevActive
        }
        doc.context.scope.launch {
            if (doc.primitives.meshTools.removeSculptLayer(id, layerIdx)) {
                doc.refreshGeometryAfterEdit(id, Ditto3dStrings.sculptLayerUndoDelete())
            }
        }
    }

    fun moveSculptLayer(doc: Ditto3dDocument, fromIdx: Int, toIdx: Int) {
        val id = doc.state.activeObjectId ?: return
        if (fromIdx !in doc.sculptLayers.indices || toIdx !in doc.sculptLayers.indices || fromIdx == toIdx) return
        val reordered = doc.sculptLayers.toMutableList()
        val moved = reordered.removeAt(fromIdx)
        reordered.add(toIdx, moved)
        doc.sculptLayers = reordered.mapIndexed { i, item -> item.copy(index = i) }
        val prevActive = doc.activeSculptLayerIndex
        doc.activeSculptLayerIndex = when {
            prevActive == fromIdx -> toIdx
            fromIdx < toIdx && prevActive in (fromIdx + 1)..toIdx -> prevActive - 1
            fromIdx > toIdx && prevActive in toIdx until fromIdx -> prevActive + 1
            else -> prevActive
        }
        doc.context.scope.launch {
            if (doc.primitives.meshTools.moveSculptLayer(id, fromIdx, toIdx)) {
                doc.refreshGeometryAfterEdit(id, Ditto3dStrings.sculptLayerUndoReorder())
            }
        }
    }

    fun mergeSculptLayerDown(doc: Ditto3dDocument, layerIdx: Int) {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            if (doc.primitives.meshTools.mergeSculptLayer(id, layerIdx)) {
                val nextList = doc.sculptLayers
                    .filter { it.index != layerIdx }
                    .mapIndexed { i, item -> item.copy(index = i) }
                doc.sculptLayers = nextList
                doc.activeSculptLayerIndex = if (nextList.isEmpty()) -1 else (layerIdx - 1).coerceIn(0, nextList.lastIndex)
                doc.refreshGeometryAfterEdit(id, Ditto3dStrings.sculptLayerUndoMerge())
            }
        }
    }

    fun bakeAllSculptLayers(doc: Ditto3dDocument) {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            if (doc.primitives.meshTools.bakeSculptLayers(id)) {
                doc.sculptLayers = emptyList()
                doc.activeSculptLayerIndex = -1
                doc.refreshGeometryAfterEdit(id, Ditto3dStrings.sculptLayerUndoBake())
            }
        }
    }
}
