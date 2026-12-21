package com.isycat.ditto3d.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.PointerSteps
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.canvasPointerDrag
import com.isycat.ditto3d.viewport.channelPreviewBitmap
import com.isycat.ditto3d.viewport.previewBitmap
import com.isycat.ditto3d.viewport.viewportPointerSteps
import kotlinx.coroutines.delay
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.rememberHover
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.time.TimeSource

private enum class Texture2dChannelKind { BaseColor, Roughness, Metallic, Height, Ao, Opacity, Normal, Emissive, Custom }

private data class Texture2dChannel(val kind: Texture2dChannelKind, val label: String, val customName: String? = null)

private const val DEFAULT_FIT_FRACTION = 0.88f
private const val MIN_ZOOM_SCALE = 60f
private const val MAX_ZOOM_SCALE = 6000f
private const val ZOOM_BASE = 1.12f
private const val MESH_RADIUS_TO_UV_SPAN = 3.2f
private const val MIN_RADIUS_UV = 0.002f
private const val MAX_RADIUS_UV = 0.45f
private const val MIN_2D_SPACING = 0.15f
private const val MAX_2D_SUBSTEPS = 32
private const val BYTE_MASK = 0xFF
private const val SHIFT_A = 24
private const val SHIFT_R = 16
private const val SHIFT_G = 8
private const val CHANNEL_PICKER_WIDTH = 132
private const val UV_EDGE_STRIDE = 4
private const val UV_WIRE_STROKE_PX = 0.8f
private const val MIN_WIRE_STROKE = 1e-5f
private val HEADER_HEIGHT = 32.dp
private val PANE_CORNER = 10.dp
private val RESIZE_CORNER_SIZE = 14.dp
private val UV_WIRE_COLOR = Color(0x88DCD6FF)
private val TILE_BORDER_COLOR = Color(0xFF6B6592)
private val CURSOR_OUTER_COLOR = Color(0xEEFFFFFF)
private val CURSOR_INNER_COLOR = Color(0xAA000000)
private val CURSOR_HARDNESS_COLOR = Color(0xAAFFFFFF)
private const val CURSOR_HARDNESS_EPS = 0.01f
private const val DRAG_PREVIEW_INTERVAL_MS = 150L
private const val DRAG_PREVIEW_EDGE = 256
private const val IDLE_PREVIEW_EDGE = 512

private fun builtInChannels(): List<Texture2dChannel> = listOf(
    Texture2dChannel(Texture2dChannelKind.BaseColor, Ditto3dStrings.channelBaseColor()),
    Texture2dChannel(Texture2dChannelKind.Roughness, Ditto3dStrings.channelRoughness()),
    Texture2dChannel(Texture2dChannelKind.Metallic, Ditto3dStrings.channelMetallic()),
    Texture2dChannel(Texture2dChannelKind.Height, Ditto3dStrings.channelHeight()),
    Texture2dChannel(Texture2dChannelKind.Ao, "AO"),
    Texture2dChannel(Texture2dChannelKind.Opacity, Ditto3dStrings.paintOpacity()),
    Texture2dChannel(Texture2dChannelKind.Normal, "Normal"),
    Texture2dChannel(Texture2dChannelKind.Emissive, Ditto3dStrings.channelEmissive()),
)

/**
 * Movable, resizable 2D texture pane: every PBR channel and every project custom channel,
 * UV wireframe overlay, and direct 2D painting synced to the 3D viewport.
 */
@Composable
internal fun Texture2dFloatingPane(
    doc: Ditto3dDocument,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onMoveDelta: ((dxPx: Float, dyPx: Float) -> Unit)? = null,
    onResizeDelta: ((dwPx: Float, dhPx: Float) -> Unit)? = null,
) {
    val colors = LocalColors.current
    val customNames = doc.state.projectSettings.customChannels().map { it.name }
    val channels = builtInChannels() + customNames.map { Texture2dChannel(Texture2dChannelKind.Custom, it, it) }
    var channel by remember { mutableStateOf(channels.first()) }
    if (channel !in channels) channel = channels.first()
    var showUvWire by remember { mutableStateOf(true) }
    val activeId = doc.state.activeObjectId
    val texSet = activeId?.let { doc.texturesByMesh[it]?.firstOrNull() }
    val cols = (texSet?.udimCols ?: 1).coerceAtLeast(1)
    val rows = (texSet?.udimRows ?: 1).coerceAtLeast(1)
    var bmp by remember { mutableStateOf<ImageBitmap?>(null) }
    var lastPreviewMark by remember { mutableStateOf<TimeSource.Monotonic.ValueTimeMark?>(null) }
    var lastPreviewKey by remember { mutableStateOf<Pair<Texture2dChannel, Long?>?>(null) }
    LaunchedEffect(activeId, showUvWire) {
        if (showUvWire && activeId != null && doc.uvOverlaySnapshot == null) {
            doc.refreshUvPreview()
        }
    }
    LaunchedEffect(channel, activeId, texSet, doc.textureRevision) {
        val currentKey = channel to activeId
        val mark = lastPreviewMark
        val throttleDrag = bmp != null && doc.interaction.isInteractiveDragActive
        val sameTarget = lastPreviewKey == currentKey && mark != null
        if (throttleDrag && sameTarget) {
            val elapsed = mark.elapsedNow().inWholeMilliseconds
            if (elapsed < DRAG_PREVIEW_INTERVAL_MS) delay(DRAG_PREVIEW_INTERVAL_MS - elapsed)
        }
        withFrameNanos { }
        val previewEdge = if (doc.interaction.isInteractiveDragActive) DRAG_PREVIEW_EDGE else IDLE_PREVIEW_EDGE
        val name = channel.customName
        val refreshedCustom = if (name != null && activeId != null) doc.paint.customChannelPreview(activeId, name) else null
        bmp = when (channel.kind) {
            Texture2dChannelKind.BaseColor -> texSet?.baseColor?.previewBitmap(previewEdge)
            Texture2dChannelKind.Roughness -> texSet?.aorm?.channelPreviewBitmap(previewEdge) { (it ushr SHIFT_G) and BYTE_MASK }
            Texture2dChannelKind.Metallic -> texSet?.aorm?.channelPreviewBitmap(previewEdge) { it and BYTE_MASK }
            Texture2dChannelKind.Height -> texSet?.aorm?.channelPreviewBitmap(previewEdge) { it ushr SHIFT_A }
            Texture2dChannelKind.Ao -> texSet?.aorm?.channelPreviewBitmap(previewEdge) { (it ushr SHIFT_R) and BYTE_MASK }
            Texture2dChannelKind.Opacity -> texSet?.baseColor?.channelPreviewBitmap(previewEdge) { it ushr SHIFT_A }
            Texture2dChannelKind.Normal -> texSet?.normal?.previewBitmap(previewEdge)
            Texture2dChannelKind.Emissive -> texSet?.emissive?.previewBitmap(previewEdge)
            Texture2dChannelKind.Custom -> refreshedCustom?.channelPreviewBitmap(previewEdge) { (it ushr SHIFT_R) and BYTE_MASK }
        }
        lastPreviewMark = TimeSource.Monotonic.markNow()
        lastPreviewKey = currentKey
    }
    val tileSummary = if (cols * rows > 1) "${cols}x$rows UDIM" else null

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(PANE_CORNER))
            .background(colors.panel)
            .border(1.dp, colors.borderStrong, RoundedCornerShape(PANE_CORNER)),
    ) {
        Column(Modifier.fillMaxSize()) {
            Texture2dPaneHeader(
                doc = doc,
                channel = channel,
                channels = channels,
                onChannel = { channel = it },
                showUvWire = showUvWire,
                onToggleUvWire = { showUvWire = !showUvWire },
                expanded = expanded,
                tileSummary = tileSummary,
                onMoveDelta = if (!expanded) onMoveDelta else null,
            )
            Texture2dInteractiveCanvas(
                doc = doc,
                bitmap = bmp,
                uvSnapshot = if (showUvWire) doc.uvOverlaySnapshot else null,
                udimCols = cols,
                udimRows = rows,
                modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
            )
        }
        if (!expanded && onResizeDelta != null) {
            Texture2dResizeCorner(
                onResizeDelta = onResizeDelta,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/** Drag delta in root coordinates, so the moving handle never feeds its own motion back into the delta. */
@Composable
private fun rootDragModifier(onDelta: (Float, Float) -> Unit): Modifier {
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var last by remember { mutableStateOf(Offset.Zero) }
    return Modifier
        .onGloballyPositioned { coords = it }
        .canvasPointerDrag(
            onPress = { s -> last = coords?.localToRoot(Offset(s.x, s.y)) ?: Offset(s.x, s.y) },
            onDrag = { s ->
                val root = coords?.localToRoot(Offset(s.x, s.y)) ?: Offset(s.x, s.y)
                val d = root - last
                last = root
                if (d.x != 0f || d.y != 0f) onDelta(d.x, d.y)
            },
        )
}

@Composable
private fun Texture2dResizeCorner(onResizeDelta: (Float, Float) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val hover = rememberHover()
    val gripColor = if (hover.hovered) colors.accent else colors.textMuted.copy(alpha = 0.55f)
    Box(
        modifier = modifier
            .size(RESIZE_CORNER_SIZE)
            .hoverable(hover.source)
            .pointerHoverIcon(textureResizeCursor)
            .then(rootDragModifier(onResizeDelta)),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawLine(gripColor, Offset(size.width * 0.35f, size.height - 2f), Offset(size.width - 2f, size.height * 0.35f), 1.4f)
            drawLine(gripColor, Offset(size.width * 0.65f, size.height - 2f), Offset(size.width - 2f, size.height * 0.65f), 1.4f)
        }
    }
}

@Composable
private fun Texture2dPaneHeader(
    doc: Ditto3dDocument,
    channel: Texture2dChannel,
    channels: List<Texture2dChannel>,
    onChannel: (Texture2dChannel) -> Unit,
    showUvWire: Boolean,
    onToggleUvWire: () -> Unit,
    expanded: Boolean,
    tileSummary: String?,
    onMoveDelta: ((Float, Float) -> Unit)?,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val dragMod = if (onMoveDelta != null) Modifier.pointerHoverIcon(textureMoveCursor).then(rootDragModifier(onMoveDelta)) else Modifier
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = HEADER_HEIGHT)
            .then(dragMod)
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Label("2D View", style = type.heading, color = colors.accent, modifier = Modifier.weight(1f))
        if (tileSummary != null) {
            Label(tileSummary, style = type.small, color = colors.textMuted)
        }
        val firstCustom = channels.firstOrNull { it.kind == Texture2dChannelKind.Custom }
        DittoDropdown(
            selected = channel,
            options = channels,
            label = { it.label },
            onSelect = onChannel,
            separatorBefore = {
                it.kind == Texture2dChannelKind.Normal || (firstCustom != null && it == firstCustom)
            },
            modifier = Modifier.width(CHANNEL_PICKER_WIDTH.dp),
        )
        IconButton(
            icon = Icons.Grid,
            tooltip = "UV Overlay",
            selected = showUvWire,
            size = 22.dp,
            iconSize = 12.dp,
            onClick = onToggleUvWire,
        )
        IconButton(
            icon = Icons.ChevronDown,
            tooltip = if (expanded) "Restore Floating Size" else "Expand",
            size = 22.dp,
            iconSize = 12.dp,
            modifier = Modifier.rotate(if (expanded) 0f else 180f),
            onClick = { doc.texture2dViewMode = if (expanded) Texture2dViewMode.Docked else Texture2dViewMode.Expanded },
        )
        IconButton(
            icon = Icons.Close,
            tooltip = "Close",
            size = 22.dp,
            iconSize = 12.dp,
            onClick = { doc.texture2dViewMode = Texture2dViewMode.Hidden },
        )
    }
}

@Composable
private fun Texture2dInteractiveCanvas(
    doc: Ditto3dDocument,
    bitmap: ImageBitmap?,
    uvSnapshot: UvOverlaySnapshot?,
    udimCols: Int,
    udimRows: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LocalColors.current
    var widthPx by remember { mutableFloatStateOf(1f) }
    var heightPx by remember { mutableFloatStateOf(1f) }
    var scalePx by remember { mutableFloatStateOf(0f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var hoverX by remember { mutableFloatStateOf(-1f) }
    var hoverY by remember { mutableFloatStateOf(-1f) }
    var lastPaintU by remember { mutableFloatStateOf(-1f) }
    var lastPaintV by remember { mutableFloatStateOf(-1f) }
    var adjustingBrush by remember { mutableStateOf(false) }
    var strokeMeshId by remember { mutableStateOf<Long?>(null) }
    val uvWirePath = remember(uvSnapshot) {
        uvSnapshot?.takeIf { it.edgeCount > 0 }?.let(::build2dUvWirePath)
    }

    fun effectiveScale(): Float {
        if (scalePx > 1f) return scalePx
        val perCol = widthPx / udimCols.coerceAtLeast(1)
        val perRow = heightPx / udimRows.coerceAtLeast(1)
        return (min(perCol, perRow) * DEFAULT_FIT_FRACTION).coerceAtLeast(MIN_ZOOM_SCALE)
    }

    fun originX(sc: Float): Float = (widthPx - sc * udimCols) * 0.5f + panX
    fun originY(sc: Float): Float = (heightPx - sc * udimRows) * 0.5f + panY

    fun brushRadiusUv(): Float {
        val meshRadius = (doc.state.activeObject()?.bounds?.radius ?: 1f).coerceAtLeast(0.1f)
        return (doc.state.paintBrush.radius / (meshRadius * MESH_RADIUS_TO_UV_SPAN)).coerceIn(MIN_RADIUS_UV, MAX_RADIUS_UV)
    }

    fun screenToUv(sx: Float, sy: Float): Pair<Float, Float> {
        val sc = effectiveScale()
        val u = (sx - originX(sc)) / sc
        val v = udimRows.toFloat() - (sy - originY(sc)) / sc
        return u to v
    }

    fun paintSegmentTo(sx: Float, sy: Float, isPress: Boolean, pen: PaintPen) {
        val (u, v) = screenToUv(sx, sy)
        if (u !in 0f..udimCols.toFloat() || v !in 0f..udimRows.toFloat()) {
            if (isPress) {
                lastPaintU = -1f
                lastPaintV = -1f
            }
            return
        }
        val radiusUv = brushRadiusUv() * Ditto3dPreferencesPages.penPrefs.radiusMultiplier(pen.pressure, pen.isStylus)
        if (isPress || lastPaintU < 0f) {
            lastPaintU = u
            lastPaintV = v
            paint2dDabsOnActiveMesh(doc, listOf(u to v), radiusUv, pen)
            return
        }
        val du = u - lastPaintU
        val dv = v - lastPaintV
        val dist = kotlin.math.hypot(du.toDouble(), dv.toDouble()).toFloat()
        val step = (radiusUv * doc.state.paintBrush.spacing.coerceAtLeast(MIN_2D_SPACING)).coerceAtLeast(MIN_RADIUS_UV * 0.5f)
        if (dist < step) return
        val count = (dist / step).toInt().coerceIn(1, MAX_2D_SUBSTEPS)
        val pts = (1..count).map { i ->
            val t = i.toFloat() / count.toFloat()
            (lastPaintU + du * t) to (lastPaintV + dv * t)
        }
        lastPaintU = u
        lastPaintV = v
        paint2dDabsOnActiveMesh(doc, pts, radiusUv, pen)
    }

    fun endStroke() {
        lastPaintU = -1f
        lastPaintV = -1f
        val meshId = strokeMeshId ?: return
        strokeMeshId = null
        doc.paint.stroke2d.end(meshId, Ditto3dStrings.paintToolBrush())
    }

    Box(
        modifier = modifier
            .background(colors.window)
            .onSizeChanged { sz ->
                widthPx = sz.width.toFloat().coerceAtLeast(1f)
                heightPx = sz.height.toFloat().coerceAtLeast(1f)
            }
            .viewportPointerSteps(
                onPrimaryClick = { _, _, _, _ -> },
                onPrimaryPress = { info ->
                    hoverX = info.x
                    hoverY = info.y
                    if (Ditto3dBrushGesture.matches(doc, BrushGestureInput(true, false, info.ctrl, info.alt, info.shift))) {
                        adjustingBrush = true
                        return@viewportPointerSteps
                    }
                    val meshId = doc.state.activeObjectId ?: return@viewportPointerSteps
                    strokeMeshId = meshId
                    doc.paint.stroke2d.begin(meshId)
                    paintSegmentTo(info.x, info.y, isPress = true, PaintPen(info.pressure, info.isStylus, info.isEraser))
                },
                onPrimaryRelease = { _, _, _, _ ->
                    if (adjustingBrush) {
                        adjustingBrush = false
                        Ditto3dBrushGesture.endDrag(doc)
                    } else {
                        endStroke()
                    }
                },
                onButtonPress = { info ->
                    val secondary = (info.buttons and PointerSteps.SECONDARY) != 0
                    if (secondary && Ditto3dBrushGesture.matches(doc, BrushGestureInput(false, true, info.ctrl, info.alt, info.shift))) {
                        hoverX = info.x
                        hoverY = info.y
                        adjustingBrush = true
                    }
                },
                onButtonRelease = { _, _, button, _, _, _ ->
                    if (adjustingBrush && button == PointerSteps.SECONDARY) {
                        adjustingBrush = false
                        Ditto3dBrushGesture.endDrag(doc)
                    }
                },
                onExit = {
                    hoverX = -1f
                    hoverY = -1f
                },
                onStep = { step ->
                    if (!adjustingBrush) {
                        hoverX = step.x
                        hoverY = step.y
                    }
                    if (step.wheelDeltaY != 0f) {
                        val oldSc = effectiveScale()
                        val newSc = (oldSc * ZOOM_BASE.pow(-step.wheelDeltaY)).coerceIn(MIN_ZOOM_SCALE, MAX_ZOOM_SCALE)
                        val uAt = (step.x - originX(oldSc)) / oldSc
                        val vTopAt = (step.y - originY(oldSc)) / oldSc
                        scalePx = newSc
                        panX = step.x - uAt * newSc - (widthPx - newSc * udimCols) * 0.5f
                        panY = step.y - vTopAt * newSc - (heightPx - newSc * udimRows) * 0.5f
                    }
                    val moved = step.deltaX != 0f || step.deltaY != 0f
                    val panButtons = (step.buttons and (PointerSteps.MIDDLE or PointerSteps.SECONDARY)) != 0
                    val primary = (step.buttons and PointerSteps.PRIMARY) != 0
                    val secondary = (step.buttons and PointerSteps.SECONDARY) != 0
                    when {
                        adjustingBrush && moved && (primary || secondary) ->
                            Ditto3dBrushGesture.applyDrag(doc, step.deltaX, step.deltaY)
                        panButtons && moved -> {
                            panX += step.deltaX
                            panY += step.deltaY
                        }
                        primary && moved -> paintSegmentTo(
                            step.x,
                            step.y,
                            isPress = false,
                            pen = PaintPen(step.pressure, step.isStylus, step.isEraser),
                        )
                    }
                },
            ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val sc = effectiveScale()
            val ox = originX(sc)
            val oy = originY(sc)
            val totalW = (sc * udimCols).roundToInt().coerceAtLeast(1)
            val totalH = (sc * udimRows).roundToInt().coerceAtLeast(1)
            if (bitmap != null) {
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(ox.roundToInt(), oy.roundToInt()),
                    dstSize = IntSize(totalW, totalH),
                    filterQuality = FilterQuality.Medium,
                )
            }
            for (r in 0 until udimRows) {
                for (c in 0 until udimCols) {
                    drawRect(
                        color = TILE_BORDER_COLOR,
                        topLeft = Offset(ox + c * sc, oy + r * sc),
                        size = Size(sc, sc),
                        style = Stroke(width = 1f),
                    )
                }
            }
            if (uvWirePath != null) {
                val strokeW = (UV_WIRE_STROKE_PX / sc.coerceAtLeast(1f)).coerceAtLeast(MIN_WIRE_STROKE)
                withTransform({
                    translate(left = ox, top = oy + udimRows * sc)
                    scale(scaleX = sc, scaleY = sc, pivot = Offset.Zero)
                }) {
                    drawPath(uvWirePath, UV_WIRE_COLOR, style = Stroke(width = strokeW))
                }
            }
            if (hoverX >= 0f && hoverY >= 0f) {
                val cursorR = (brushRadiusUv() * sc).coerceAtLeast(2f)
                val center = Offset(hoverX, hoverY)
                drawCircle(CURSOR_INNER_COLOR, radius = cursorR + 1f, center = center, style = Stroke(width = 1.5f))
                drawCircle(CURSOR_OUTER_COLOR, radius = cursorR, center = center, style = Stroke(width = 1.2f))
                val hardness = doc.state.paintBrush.falloffHardness.coerceIn(0f, 1f)
                if (hardness > CURSOR_HARDNESS_EPS || adjustingBrush) {
                    drawCircle(
                        CURSOR_HARDNESS_COLOR,
                        radius = (cursorR * hardness).coerceAtLeast(1f),
                        center = center,
                        style = Stroke(width = 1f),
                    )
                }
            }
        }
    }
}

private const val UV_EDGE_V1_OFF = 3

private fun build2dUvWirePath(snapshot: UvOverlaySnapshot): Path = Path().apply {
    val pairs = snapshot.edgePairs
    val count = minOf(snapshot.edgeCount, pairs.size / UV_EDGE_STRIDE)
    for (e in 0 until count) {
        val o = e * UV_EDGE_STRIDE
        moveTo(pairs[o], -pairs[o + 1])
        lineTo(pairs[o + 2], -pairs[o + UV_EDGE_V1_OFF])
    }
}

private fun paint2dDabsOnActiveMesh(doc: Ditto3dDocument, uvPoints: List<Pair<Float, Float>>, radiusUv: Float, pen: PaintPen) {
    val meshId = doc.state.activeObjectId ?: return
    val brush = doc.state.paintBrush
    doc.paint.stroke2d.queueDabs(meshId, LayerEdit.Dabs2d(uvPoints, radiusUv, brush, doc.activePaintLayerId, pen))
}

internal expect val textureMoveCursor: PointerIcon
internal expect val textureResizeCursor: PointerIcon
