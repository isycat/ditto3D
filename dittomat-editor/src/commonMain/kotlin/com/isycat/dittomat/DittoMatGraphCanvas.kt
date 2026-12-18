package com.isycat.dittomat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.DittoSliderField
import com.isycat.ditto3d.viewport.canvasPointerDrag
import com.isycat.dittomat.i18n.DittoMatStrings
import toolkit.ui.Button
import toolkit.ui.EmptyMessage
import toolkit.ui.FieldRow
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LabelColumn
import toolkit.ui.LocalColors
import toolkit.ui.LocalLabelColumn
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.ScrollColumn
import toolkit.ui.Section
import toolkit.ui.Separator
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAT_NODE_W = 156f
private const val MAT_OUT_W = 164f
private const val MAT_HEADER_H = 24f
private const val MAT_ROW_H = 19f
private const val MAT_PAD = 6f
private const val MAT_SOCKET_Y0 = MAT_HEADER_H + MAT_PAD + MAT_ROW_H * 0.5f
private const val MAT_GRID_STEP = 24f
private const val MAT_MIN_GRID_PX = 6f
private const val MAT_WIRE_STROKE = 2.2f
private const val MAT_WIRE_TENSION = 0.5f
private const val MAT_MIN_CURVE_PX = 40f
private const val MAT_MIN_ZOOM = 0.45f
private const val MAT_MAX_ZOOM = 2.0f
private const val MAT_ZOOM_IN = 1.12f
private const val MAT_ZOOM_OUT = 1f / MAT_ZOOM_IN
private const val MAT_DASH_ON = 10f
private const val MAT_DASH_OFF = 6f
private const val MAT_ZOOM_PCT = 100

private val COL_GEN = Color(0xFF1F8A70)
private val COL_FLOOD = Color(0xFF2B7CB8)
private val COL_ADJ = Color(0xFFC47A1C)
private val COL_BLUR = Color(0xFF8B47B8)
private val COL_SURF = Color(0xFF4F5FD8)
private val COL_OUT = Color(0xFF2E8B57)
private val COL_SOCK = Color(0xFF39D98A)
private val COL_SOCK_ACTIVE = Color(0xFFF5B041)

private fun matCategoryColor(cat: MatGraphCategory): Color = when (cat) {
    MatGraphCategory.Generators -> COL_GEN
    MatGraphCategory.FloodFill -> COL_FLOOD
    MatGraphCategory.Adjustments -> COL_ADJ
    MatGraphCategory.BlursAndWarps -> COL_BLUR
    MatGraphCategory.Surface -> COL_SURF
}

private fun matOutSocketPos(node: MatGraphNode): Offset = Offset(node.x + MAT_NODE_W, node.y + MAT_SOCKET_Y0)

private fun matInSocketPos(node: MatGraphNode, slot: Int): Offset = Offset(node.x, node.y + MAT_SOCKET_Y0 + slot * MAT_ROW_H)

private fun matPbrOutSocketPos(graph: DittoMatGraphData, slot: Int): Offset = Offset(
    graph.outputX,
    graph.outputY + MAT_SOCKET_Y0 + slot * MAT_ROW_H,
)

@Composable
internal fun DittoMatGraphPanel(doc: DittoMatDocument, modifier: Modifier = Modifier) {
    var zoom by remember { mutableFloatStateOf(1f) }
    Column(modifier.fillMaxSize().background(LocalColors.current.window)) {
        MatGraphToolbar(doc, zoom, onResetZoom = { zoom = 1f })
        Separator()
        MatGraphCanvas(doc, zoom, onZoomChange = { zoom = it }, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun MatGraphToolbar(doc: DittoMatDocument, zoom: Float, onResetZoom: () -> Unit) {
    val colors = LocalColors.current
    var addMenuOpen by remember { mutableStateOf(false) }
    var presetMenuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().background(colors.panel).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Button("+ ${DittoMatStrings.matGraphAddNode()}") { addMenuOpen = true }
            if (addMenuOpen) {
                ActionBarPopupMenu(
                    onDismiss = { addMenuOpen = false },
                    preferAbove = false,
                    items = MatGraphCategory.entries.map { cat ->
                        MenuItem(
                            label = cat.title,
                            children = MatGraphNodeKind.entries
                                .filter { it.category == cat }
                                .map { kind -> MenuItem(kind.label) { doc.addGraphNode(kind) } },
                        )
                    },
                )
            }
        }
        Box {
            Button(DittoMatStrings.matGraphPreset()) { presetMenuOpen = true }
            if (presetMenuOpen) {
                ActionBarPopupMenu(
                    onDismiss = { presetMenuOpen = false },
                    preferAbove = false,
                    items = MatGraphPreset.entries.map { preset ->
                        MenuItem(preset.label) { doc.loadGraphPreset(preset) }
                    },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Label(
            "${(zoom * MAT_ZOOM_PCT).roundToInt()}%",
            style = LocalType.current.small,
            color = colors.textMuted,
            modifier = Modifier.clickable(onClick = onResetZoom).pointerHoverIcon(PointerIcon.Hand),
        )
        IconButton(Icons.Reset, DittoMatStrings.matGraphZoomReset(), size = 22.dp, iconSize = 12.dp, onClick = onResetZoom)
    }
}

@Composable
private fun MatGraphCanvas(doc: DittoMatDocument, zoom: Float, onZoomChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val density = LocalDensity.current.density
    val graph = doc.activeGraph()
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var panStartX by remember { mutableFloatStateOf(0f) }
    var panStartY by remember { mutableFloatStateOf(0f) }
    var pressX by remember { mutableFloatStateOf(0f) }
    var pressY by remember { mutableFloatStateOf(0f) }
    var pendingSourceId by remember { mutableStateOf<Int?>(null) }
    var hoverScreen by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier = modifier
            .clipToBounds()
            .background(colors.window)
            .canvasPointerDrag(
                onPress = { s ->
                    pressX = s.x
                    pressY = s.y
                    panStartX = panX
                    panStartY = panY
                    pendingSourceId = null
                },
                onDrag = { s ->
                    val scale = density * zoom
                    panX = panStartX + (s.x - pressX) / scale
                    panY = panStartY + (s.y - pressY) / scale
                },
                onRelease = { Unit },
                onHover = { hx, hy -> hoverScreen = Offset(hx, hy) },
                onWheel = { wx, wy, notches ->
                    val nextZoom = (zoom * if (notches < 0f) MAT_ZOOM_IN else MAT_ZOOM_OUT).coerceIn(MAT_MIN_ZOOM, MAT_MAX_ZOOM)
                    if (nextZoom != zoom) {
                        val oldScale = density * zoom
                        val newScale = density * nextZoom
                        panX = wx / newScale - (wx / oldScale - panX)
                        panY = wy / newScale - (wy / oldScale - panY)
                        onZoomChange(nextZoom)
                    }
                },
            ),
    ) {
        val byId = remember(graph.nodes) { graph.nodes.associateBy { it.id } }
        Canvas(Modifier.fillMaxSize()) {
            val scale = density * zoom
            drawMatGrid(panX, panY, scale, colors.border.copy(alpha = 0.28f))
            drawMatWires(graph, byId, panX, panY, scale)
            pendingSourceId?.let { srcId ->
                val src = byId[srcId]
                val hover = hoverScreen
                if (src != null && hover != null) {
                    val p0 = matOutSocketPos(src)
                    val s0 = Offset((p0.x + panX) * scale, (p0.y + panY) * scale)
                    drawMatBezier(s0, hover, COL_SOCK_ACTIVE, dashed = true)
                }
            }
        }
        MatGraphNodesLayer(
            doc = doc,
            graph = graph,
            view = CanvasViewState(zoom, panX, panY),
            pendingSourceId = pendingSourceId,
            onPendingSource = { pendingSourceId = it },
        )
    }
}

private class CanvasViewState(val zoom: Float, val panX: Float, val panY: Float)

@Composable
private fun MatGraphNodesLayer(
    doc: DittoMatDocument,
    graph: DittoMatGraphData,
    view: CanvasViewState,
    pendingSourceId: Int?,
    onPendingSource: (Int?) -> Unit,
) {
    val density = LocalDensity.current.density
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = view.zoom
                scaleY = view.zoom
                translationX = view.panX * density * view.zoom
                translationY = view.panY * density * view.zoom
                transformOrigin = TransformOrigin(0f, 0f)
            },
    ) {
        for (node in graph.nodes) {
            val callbacks = NodeCardCallbacks(
                onSelect = { doc.selectedGraphNodeId = node.id },
                onMove = { nx, ny -> doc.moveGraphNode(node.id, nx, ny) },
                onStartWire = { onPendingSource(node.id) },
                onCompleteWire = { slot ->
                    pendingSourceId?.let { src -> doc.connectGraphInput(node.id, slot, src) }
                    onPendingSource(null)
                },
            )
            MatGraphNodeCard(
                node = node,
                selected = doc.selectedGraphNodeId == node.id,
                pendingSourceId = pendingSourceId,
                zoom = view.zoom,
                callbacks = callbacks,
            )
        }
        MatGraphOutputCard(
            graph = graph,
            pendingSourceId = pendingSourceId,
            zoom = view.zoom,
            onMove = doc::moveGraphOutput,
            onCompleteWire = { slot ->
                pendingSourceId?.let { src -> doc.connectGraphOutput(slot, src) }
                onPendingSource(null)
            },
        )
    }
}

private fun DrawScope.drawMatGrid(panX: Float, panY: Float, scale: Float, color: Color) {
    val step = MAT_GRID_STEP * scale
    if (step < MAT_MIN_GRID_PX) return
    val ox = ((panX * scale) % step + step) % step
    val oy = ((panY * scale) % step + step) % step
    var x = ox
    while (x < size.width) {
        drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
        x += step
    }
    var y = oy
    while (y < size.height) {
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        y += step
    }
}

private fun DrawScope.drawMatWires(graph: DittoMatGraphData, byId: Map<Int, MatGraphNode>, panX: Float, panY: Float, scale: Float) {
    for (node in graph.nodes) {
        for (slot in node.kind.inputs.indices) {
            val src = byId[node.inputs.getOrElse(slot) { -1 }] ?: continue
            val p0 = matOutSocketPos(src)
            val p1 = matInSocketPos(node, slot)
            drawMatBezier(
                Offset((p0.x + panX) * scale, (p0.y + panY) * scale),
                Offset((p1.x + panX) * scale, (p1.y + panY) * scale),
                matCategoryColor(src.kind.category),
            )
        }
    }
    for (slot in MAT_GRAPH_OUTPUT_LABELS.indices) {
        val src = byId[graph.outputs.getOrElse(slot) { -1 }] ?: continue
        val p0 = matOutSocketPos(src)
        val p1 = matPbrOutSocketPos(graph, slot)
        drawMatBezier(
            Offset((p0.x + panX) * scale, (p0.y + panY) * scale),
            Offset((p1.x + panX) * scale, (p1.y + panY) * scale),
            COL_OUT,
        )
    }
}

private fun DrawScope.drawMatBezier(p0: Offset, p1: Offset, color: Color, dashed: Boolean = false) {
    val dx = (abs(p1.x - p0.x) * MAT_WIRE_TENSION).coerceAtLeast(MAT_MIN_CURVE_PX)
    val path = Path().apply {
        moveTo(p0.x, p0.y)
        cubicTo(p0.x + dx, p0.y, p1.x - dx, p1.y, p1.x, p1.y)
    }
    val stroke = if (dashed) {
        Stroke(
            width = MAT_WIRE_STROKE,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(MAT_DASH_ON, MAT_DASH_OFF), 0f),
        )
    } else {
        Stroke(width = MAT_WIRE_STROKE, cap = StrokeCap.Round)
    }
    drawPath(path, color, style = stroke)
}

private class NodeCardCallbacks(
    val onSelect: () -> Unit,
    val onMove: (Float, Float) -> Unit,
    val onStartWire: () -> Unit,
    val onCompleteWire: (Int) -> Unit,
)

@Composable
private fun MatGraphNodeCard(node: MatGraphNode, selected: Boolean, pendingSourceId: Int?, zoom: Float, callbacks: NodeCardCallbacks) {
    val colors = LocalColors.current
    val density = LocalDensity.current.density
    val shape = RoundedCornerShape(6.dp)
    val headerBg = matCategoryColor(node.kind.category)
    var dragStartX by remember(node.id) { mutableFloatStateOf(0f) }
    var dragStartY by remember(node.id) { mutableFloatStateOf(0f) }
    var pressX by remember(node.id) { mutableFloatStateOf(0f) }
    var pressY by remember(node.id) { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .offset { IntOffset((node.x * density).roundToInt(), (node.y * density).roundToInt()) }
            .width(MAT_NODE_W.dp)
            .clip(shape)
            .background(colors.panel)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) colors.accent else colors.border, shape)
            .clickable(onClick = callbacks.onSelect),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(MAT_HEADER_H.dp)
                .background(headerBg)
                .canvasPointerDrag(
                    onPress = { s ->
                        callbacks.onSelect()
                        pressX = s.x
                        pressY = s.y
                        dragStartX = node.x
                        dragStartY = node.y
                    },
                    onDrag = { s ->
                        val inv = 1f / (density * zoom)
                        callbacks.onMove(dragStartX + (s.x - pressX) * inv, dragStartY + (s.y - pressY) * inv)
                    },
                    onRelease = { Unit },
                )
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(node.kind.label, style = LocalType.current.small, color = Color.White, modifier = Modifier.weight(1f))
            MatSocketDot(active = pendingSourceId == node.id, onClick = callbacks.onStartWire)
        }
        if (node.kind.inputs.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = MAT_PAD.dp)) {
                node.kind.inputs.forEachIndexed { slot, name ->
                    val linked = node.inputs.getOrElse(slot) { -1 } >= 0
                    Row(
                        modifier = Modifier.fillMaxWidth().height(MAT_ROW_H.dp).padding(horizontal = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        MatSocketDot(active = linked || pendingSourceId != null, onClick = { callbacks.onCompleteWire(slot) })
                        Label(name, style = LocalType.current.small, color = if (linked) colors.text else colors.textMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun MatGraphOutputCard(
    graph: DittoMatGraphData,
    pendingSourceId: Int?,
    zoom: Float,
    onMove: (Float, Float) -> Unit,
    onCompleteWire: (Int) -> Unit,
) {
    val colors = LocalColors.current
    val density = LocalDensity.current.density
    val shape = RoundedCornerShape(6.dp)
    var dragStartX by remember { mutableFloatStateOf(0f) }
    var dragStartY by remember { mutableFloatStateOf(0f) }
    var pressX by remember { mutableFloatStateOf(0f) }
    var pressY by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .offset { IntOffset((graph.outputX * density).roundToInt(), (graph.outputY * density).roundToInt()) }
            .width(MAT_OUT_W.dp)
            .clip(shape)
            .background(colors.panel)
            .border(1.dp, COL_OUT, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(MAT_HEADER_H.dp)
                .background(COL_OUT)
                .canvasPointerDrag(
                    onPress = { s ->
                        pressX = s.x
                        pressY = s.y
                        dragStartX = graph.outputX
                        dragStartY = graph.outputY
                    },
                    onDrag = { s ->
                        val inv = 1f / (density * zoom)
                        onMove(dragStartX + (s.x - pressX) * inv, dragStartY + (s.y - pressY) * inv)
                    },
                    onRelease = { Unit },
                )
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(DittoMatStrings.matGraphOutput(), style = LocalType.current.small, color = Color.White)
        }
        Column(Modifier.fillMaxWidth().padding(vertical = MAT_PAD.dp)) {
            MAT_GRAPH_OUTPUT_LABELS.forEachIndexed { slot, name ->
                val linked = graph.outputs.getOrElse(slot) { -1 } >= 0
                Row(
                    modifier = Modifier.fillMaxWidth().height(MAT_ROW_H.dp).padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    MatSocketDot(active = linked || pendingSourceId != null, onClick = { onCompleteWire(slot) })
                    Label(name, style = LocalType.current.small, color = if (linked) colors.text else colors.textMuted)
                }
            }
        }
    }
}

@Composable
private fun MatSocketDot(active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(if (active) COL_SOCK else COL_SOCK_ACTIVE.copy(alpha = 0.45f))
            .border(1.dp, Color.White.copy(alpha = 0.8f), CircleShape)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick),
    )
}

@Composable
internal fun MaterialGraphInspectorBody(doc: DittoMatDocument, modifier: Modifier) {
    val graph = doc.activeGraph()
    val node = graph.nodes.firstOrNull { it.id == doc.selectedGraphNodeId }
    if (node == null) {
        EmptyMessage(DittoMatStrings.matGraphSelectNode(), modifier.padding(16.dp))
        return
    }
    var labelW by remember { mutableStateOf(102.dp) }
    val labelCol = remember(labelW) { LabelColumn(labelW, 84.0..150.0) { labelW = it } }
    val byId = remember(graph.nodes) { graph.nodes.associateBy { it.id } }

    CompositionLocalProvider(LocalLabelColumn provides labelCol) {
        ScrollColumn(modifier, Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label(
                    node.kind.label,
                    style = LocalType.current.heading,
                    color = LocalColors.current.accent,
                    modifier = Modifier.weight(1f),
                )
                IconButton(Icons.Trash, DittoMatStrings.matGraphDeleteNode(), size = 22.dp, iconSize = 12.dp) {
                    doc.removeGraphNode(node.id)
                }
            }
            var inputsCollapsed by remember { mutableStateOf(false) }
            var paramsCollapsed by remember { mutableStateOf(false) }
            if (node.kind.inputs.isNotEmpty()) {
                Section(
                    title = DittoMatStrings.matGraphInputs(),
                    icon = Icons.Link,
                    collapsed = inputsCollapsed,
                    onToggle = { inputsCollapsed = !inputsCollapsed },
                ) {
                    node.kind.inputs.forEachIndexed { slot, inputName ->
                        val srcId = node.inputs.getOrElse(slot) { -1 }
                        val srcLabel = byId[srcId]?.let { "${it.kind.label} #${it.id}" } ?: DittoMatStrings.matGraphUnconnected()
                        FieldRow(inputName) {
                            Label(
                                srcLabel,
                                style = LocalType.current.small,
                                color = LocalColors.current.text,
                                modifier = Modifier.weight(1f),
                            )
                            if (srcId >= 0) {
                                IconButton(Icons.Close, DittoMatStrings.matGraphDisconnect(), size = 18.dp, iconSize = 10.dp) {
                                    doc.connectGraphInput(node.id, slot, -1)
                                }
                            }
                        }
                    }
                }
            }
            if (node.kind.params.isNotEmpty()) {
                Section(
                    title = DittoMatStrings.matGraphParams(),
                    icon = Icons.Tools,
                    collapsed = paramsCollapsed,
                    onToggle = { paramsCollapsed = !paramsCollapsed },
                ) {
                    for (pd in node.kind.params) {
                        FieldRow(pd.label) {
                            DittoSliderField(
                                value = node.paramValue(pd.index, pd.defaultVal),
                                range = pd.min..pd.max,
                                onChange = { v -> doc.updateGraphParam(node.id, pd.index, v) },
                                decimals = pd.decimals,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}
