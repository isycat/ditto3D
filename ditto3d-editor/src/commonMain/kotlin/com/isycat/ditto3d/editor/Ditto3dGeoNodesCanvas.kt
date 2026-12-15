package com.isycat.ditto3d.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.canvasPointerDrag
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import kotlin.math.abs
import kotlin.math.roundToInt

private const val NODE_WIDTH_DP = 152f
private const val NODE_HEADER_DP = 24f
private const val NODE_ROW_DP = 20f
private const val NODE_PAD_DP = 6f
private const val GRID_STEP_DP = 24f
private const val WIRE_STROKE_DP = 2.2f
private const val WIRE_CURVE_TENSION = 0.5f
private const val MIN_WIRE_CURVE_PX = 40f
private const val SOCKET_DOT_DP = 10
private const val CARD_CORNER_DP = 6
private const val SOCKET_Y_BASE = NODE_HEADER_DP + NODE_PAD_DP + (NODE_ROW_DP * 0.5f)
private const val GROUP_OUT_ID = -1
internal const val GEO_MIN_ZOOM = 0.4f
internal const val GEO_MAX_ZOOM = 2.0f
private const val GEO_ZOOM_IN = 1.12f
private const val GEO_ZOOM_OUT = 1f / GEO_ZOOM_IN
private const val RUBBER_WIRE_ALPHA = 0.85f
private const val DASH_ON_PX = 10f
private const val DASH_OFF_PX = 6f

private val COLOR_PRIMITIVE = Color(0xFF1E8E7E)
private val COLOR_CURVE = Color(0xFFC47A1C)
private val COLOR_MESH_OP = Color(0xFF4F5FD8)
private val COLOR_COMBINE = Color(0xFF9E3FA8)
private val COLOR_OUTPUT = Color(0xFF2E8B57)
private val COLOR_SOCK_MESH = Color(0xFF39D98A)
private val COLOR_SOCK_CURVE = Color(0xFFF5B041)
private val COLOR_SOCK_POINTS = Color(0xFF38BDF8)
private val COLOR_SOCK_ANY = Color(0xFFA78BFA)

private fun categoryColor(cat: GeoNodeCategory): Color = when (cat) {
    GeoNodeCategory.Primitives -> COLOR_PRIMITIVE
    GeoNodeCategory.Curves -> COLOR_CURVE
    GeoNodeCategory.MeshOps -> COLOR_MESH_OP
    GeoNodeCategory.Combine -> COLOR_COMBINE
}

private fun socketColor(type: GeoSocketType): Color = when (type) {
    GeoSocketType.Mesh -> COLOR_SOCK_MESH
    GeoSocketType.Curve -> COLOR_SOCK_CURVE
    GeoSocketType.Points -> COLOR_SOCK_POINTS
    GeoSocketType.Any -> COLOR_SOCK_ANY
}

private fun inputSocketLocalPos(node: GeoNodeItem, slot: Int): Offset = Offset(node.x, node.y + SOCKET_Y_BASE + slot * NODE_ROW_DP)

private fun outputSocketLocalPos(node: GeoNodeItem): Offset = Offset(node.x + NODE_WIDTH_DP, node.y + SOCKET_Y_BASE)

private fun groupOutputSocketLocalPos(graph: GeoNodesGraphState): Offset = Offset(graph.outputX, graph.outputY + SOCKET_Y_BASE)

@Composable
internal fun GeoNodesCanvas(doc: SceneEditorDocument, zoom: Float, onZoomChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val density = LocalDensity.current.density
    val graph = doc.geoGraphState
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
            .fillMaxSize()
            .clipToBounds()
            .background(colors.window)
            .border(1.dp, colors.border)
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
                    val factor = if (notches < 0f) GEO_ZOOM_IN else GEO_ZOOM_OUT
                    val nextZoom = (zoom * factor).coerceIn(GEO_MIN_ZOOM, GEO_MAX_ZOOM)
                    if (nextZoom != zoom) {
                        val oldScale = density * zoom
                        val newScale = density * nextZoom
                        val worldX = wx / oldScale - panX
                        val worldY = wy / oldScale - panY
                        panX = wx / newScale - worldX
                        panY = wy / newScale - worldY
                        onZoomChange(nextZoom)
                    }
                },
            ),
    ) {
        val scale = density * zoom
        Canvas(Modifier.fillMaxSize()) {
            drawNodeGrid(panX * scale, panY * scale, GRID_STEP_DP * scale, colors.border.copy(alpha = 0.35f))
            val strokePx = WIRE_STROKE_DP * scale
            for (node in graph.nodes) {
                node.in0?.let { srcId ->
                    graph.nodeById(srcId)?.let { src ->
                        val p0 = toScreen(outputSocketLocalPos(src), panX, panY, scale)
                        val p1 = toScreen(inputSocketLocalPos(node, 0), panX, panY, scale)
                        drawBezierWire(p0, p1, socketColor(src.kind.output), strokePx)
                    }
                }
                node.in1?.let { srcId ->
                    graph.nodeById(srcId)?.let { src ->
                        val p0 = toScreen(outputSocketLocalPos(src), panX, panY, scale)
                        val p1 = toScreen(inputSocketLocalPos(node, 1), panX, panY, scale)
                        drawBezierWire(p0, p1, socketColor(src.kind.output), strokePx)
                    }
                }
            }
            graph.outputNodeId?.let { outId ->
                graph.nodeById(outId)?.let { src ->
                    val p0 = toScreen(outputSocketLocalPos(src), panX, panY, scale)
                    val p1 = toScreen(groupOutputSocketLocalPos(graph), panX, panY, scale)
                    drawBezierWire(p0, p1, COLOR_SOCK_MESH, strokePx)
                }
            }
            pendingSourceId?.let { srcId ->
                val cursor = hoverScreen
                val src = graph.nodeById(srcId)
                if (cursor != null && src != null) {
                    val p0 = toScreen(outputSocketLocalPos(src), panX, panY, scale)
                    drawBezierWire(p0, cursor, socketColor(src.kind.output).copy(alpha = RUBBER_WIRE_ALPHA), strokePx, dashed = true)
                }
            }
        }

        for (node in graph.nodes) {
            GeoNodeCard(
                doc = doc,
                node = node,
                selected = graph.selectedNodeId == node.id,
                isWireSource = pendingSourceId == node.id,
                panX = panX,
                panY = panY,
                density = density,
                zoom = zoom,
                onStartWire = { pendingSourceId = if (pendingSourceId == node.id) null else node.id },
                onClickInput = { slot ->
                    val src = pendingSourceId
                    if (src != null) {
                        doc.connectGeoNodes(src, node.id, slot)
                        pendingSourceId = null
                    } else {
                        doc.disconnectGeoInput(node.id, slot)
                    }
                },
            )
        }

        GroupOutputCard(
            doc = doc,
            graph = graph,
            panX = panX,
            panY = panY,
            density = density,
            zoom = zoom,
            pendingSourceId = pendingSourceId,
            onWireToOutput = { srcId ->
                doc.setGeoOutputNode(srcId)
                pendingSourceId = null
            },
        )
    }
}

@Composable
private fun GeoNodeCard(
    doc: SceneEditorDocument,
    node: GeoNodeItem,
    selected: Boolean,
    isWireSource: Boolean,
    panX: Float,
    panY: Float,
    density: Float,
    zoom: Float,
    onStartWire: () -> Unit,
    onClickInput: (Int) -> Unit,
) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(CARD_CORNER_DP.dp)
    val borderCol = when {
        isWireSource -> COLOR_SOCK_MESH
        selected -> colors.accent
        else -> colors.border
    }
    var dragOriginX by remember(node.id) { mutableFloatStateOf(0f) }
    var dragOriginY by remember(node.id) { mutableFloatStateOf(0f) }
    var pressLocalX by remember(node.id) { mutableFloatStateOf(0f) }
    var pressLocalY by remember(node.id) { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .offset {
                IntOffset(
                    ((node.x + panX) * density * zoom).roundToInt(),
                    ((node.y + panY) * density * zoom).roundToInt(),
                )
            }
            .graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .width(NODE_WIDTH_DP.dp)
            .clip(shape)
            .background(colors.panelRaised)
            .border(if (selected || isWireSource) 1.5.dp else 1.dp, borderCol, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(NODE_HEADER_DP.dp)
                .background(categoryColor(node.kind.category))
                .pointerHoverIcon(PointerIcon.Hand)
                .canvasPointerDrag(
                    onPress = { s ->
                        doc.geoGraphState = doc.geoGraphState.copy(selectedNodeId = node.id)
                        dragOriginX = node.x
                        dragOriginY = node.y
                        pressLocalX = s.x
                        pressLocalY = s.y
                    },
                    onDrag = { s ->
                        val nx = dragOriginX + (s.x - pressLocalX) / density
                        val ny = dragOriginY + (s.y - pressLocalY) / density
                        doc.moveGeoNode(node.id, nx, ny)
                    },
                    onRelease = { Unit },
                )
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Label(node.kind.localizedLabel(), style = LocalType.current.small, color = Color.White, modifier = Modifier.weight(1f))
            IconButton(Icons.Close, Ditto3dStrings.modRemove(), tint = Color.White, size = 16.dp, iconSize = 9.dp) {
                doc.removeGeoNode(node.id)
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = NODE_PAD_DP.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(NODE_ROW_DP.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val in0Type = node.kind.input0
                if (in0Type != null) {
                    SocketPinRow(
                        label = node.kind.inputLabel(0),
                        color = socketColor(in0Type),
                        connected = node.in0 != null,
                        isOutput = false,
                        onClick = { onClickInput(0) },
                    )
                } else {
                    Box(Modifier.width(4.dp))
                }
                SocketPinRow(
                    label = outputLabel(node.kind.output),
                    color = socketColor(node.kind.output),
                    connected = isWireSource,
                    isOutput = true,
                    onClick = onStartWire,
                )
            }
            val in1Type = node.kind.input1
            if (in1Type != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(NODE_ROW_DP.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SocketPinRow(
                        label = node.kind.inputLabel(1),
                        color = socketColor(in1Type),
                        connected = node.in1 != null,
                        isOutput = false,
                        onClick = { onClickInput(1) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupOutputCard(
    doc: SceneEditorDocument,
    graph: GeoNodesGraphState,
    panX: Float,
    panY: Float,
    density: Float,
    zoom: Float,
    pendingSourceId: Int?,
    onWireToOutput: (Int) -> Unit,
) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(CARD_CORNER_DP.dp)
    var dragOriginX by remember(GROUP_OUT_ID) { mutableFloatStateOf(0f) }
    var dragOriginY by remember(GROUP_OUT_ID) { mutableFloatStateOf(0f) }
    var pressX by remember(GROUP_OUT_ID) { mutableFloatStateOf(0f) }
    var pressY by remember(GROUP_OUT_ID) { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .offset {
                IntOffset(
                    ((graph.outputX + panX) * density * zoom).roundToInt(),
                    ((graph.outputY + panY) * density * zoom).roundToInt(),
                )
            }
            .graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .width(NODE_WIDTH_DP.dp)
            .clip(shape)
            .background(colors.panelRaised)
            .border(1.5.dp, if (pendingSourceId != null) COLOR_SOCK_MESH else COLOR_OUTPUT, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(NODE_HEADER_DP.dp)
                .background(COLOR_OUTPUT)
                .pointerHoverIcon(PointerIcon.Hand)
                .canvasPointerDrag(
                    onPress = { s ->
                        dragOriginX = graph.outputX
                        dragOriginY = graph.outputY
                        pressX = s.x
                        pressY = s.y
                    },
                    onDrag = { s ->
                        doc.geoGraphState = doc.geoGraphState.copy(
                            outputX = dragOriginX + (s.x - pressX) / density,
                            outputY = dragOriginY + (s.y - pressY) / density,
                        )
                        doc.geoGraphDirty = true
                    },
                    onRelease = { Unit },
                )
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(Ditto3dStrings.geoOutput(), style = LocalType.current.small, color = Color.White)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = NODE_PAD_DP.dp, horizontal = 4.dp).height(NODE_ROW_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SocketPinRow(
                label = Ditto3dStrings.geoSockGeometry(),
                color = COLOR_SOCK_MESH,
                connected = graph.outputNodeId != null,
                isOutput = false,
                onClick = {
                    if (pendingSourceId != null) {
                        onWireToOutput(pendingSourceId)
                    } else {
                        doc.geoGraphState = doc.geoGraphState.copy(outputNodeId = null)
                        doc.geoGraphDirty = true
                    }
                },
            )
        }
    }
}

@Composable
private fun SocketPinRow(label: String, color: Color, connected: Boolean, isOutput: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!isOutput) SocketDot(color, connected)
        Label(label, style = LocalType.current.small, color = colors.textSecondary)
        if (isOutput) SocketDot(color, connected)
    }
}

@Composable
private fun SocketDot(color: Color, filled: Boolean) {
    Box(
        modifier = Modifier
            .size(SOCKET_DOT_DP.dp)
            .clip(CircleShape)
            .background(if (filled) color else color.copy(alpha = 0.25f))
            .border(1.5.dp, color, CircleShape),
    )
}

private fun outputLabel(type: GeoSocketType): String = when (type) {
    GeoSocketType.Mesh -> Ditto3dStrings.geoSockMesh()
    GeoSocketType.Curve -> Ditto3dStrings.geoSockCurve()
    GeoSocketType.Points -> Ditto3dStrings.geoSockPoints()
    GeoSocketType.Any -> Ditto3dStrings.geoSockGeometry()
}

private fun toScreen(local: Offset, panX: Float, panY: Float, scale: Float): Offset =
    Offset((local.x + panX) * scale, (local.y + panY) * scale)

private fun DrawScope.drawNodeGrid(offsetX: Float, offsetY: Float, step: Float, color: Color) {
    val sx = ((offsetX % step) + step) % step
    val sy = ((offsetY % step) + step) % step
    var x = sx
    while (x < size.width) {
        drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
        x += step
    }
    var y = sy
    while (y < size.height) {
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        y += step
    }
}

private fun DrawScope.drawBezierWire(start: Offset, end: Offset, color: Color, strokePx: Float, dashed: Boolean = false) {
    val dx = (abs(end.x - start.x) * WIRE_CURVE_TENSION).coerceAtLeast(MIN_WIRE_CURVE_PX)
    val path = Path().apply {
        moveTo(start.x, start.y)
        cubicTo(start.x + dx, start.y, end.x - dx, end.y, end.x, end.y)
    }
    val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(DASH_ON_PX, DASH_OFF_PX)) else null
    drawPath(path, color = color, style = Stroke(width = strokePx, cap = StrokeCap.Round, pathEffect = effect))
}
