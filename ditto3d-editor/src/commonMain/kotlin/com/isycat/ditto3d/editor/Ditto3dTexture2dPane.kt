package com.isycat.ditto3d.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.SecondView
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PenPoint
import com.isycat.ditto3d.viewport.PointerFrameStep
import com.isycat.ditto3d.viewport.PointerSteps
import com.isycat.ditto3d.viewport.UvLineStyle
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.UvWire
import com.isycat.ditto3d.viewport.UvWireView
import com.isycat.ditto3d.viewport.channelPreviewBitmap
import com.isycat.ditto3d.viewport.choiceMenu
import com.isycat.ditto3d.viewport.previewBitmap
import com.isycat.ditto3d.viewport.rememberUvWireImage
import com.isycat.ditto3d.viewport.viewportPointerSteps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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

/** A quarter of a texel at 4K. The kernel makes every dab at least a texel wide. */
private const val MIN_RADIUS_UV = 0.00006f
private const val LEAST_MESH_RADIUS = 1e-4f
private const val MAX_RADIUS_UV = 0.45f
private const val MIN_2D_SPACING = 0.15f
private const val SHIFT_A = 24
private const val SHIFT_R = 16
private const val SHIFT_G = 8
private const val SHIFT_B = 0
private const val UV_EDGE_STRIDE = 4
private const val UV_WIRE_STROKE_PX = 0.8f
private const val MIN_WIRE_STROKE = 1e-5f
private val UV_WIRE_COLOR = Color(0x88DCD6FF)
private val TILE_BORDER_COLOR = Color(0xFF6B6592)
private val CURSOR_OUTER_COLOR = Color(0xEEFFFFFF)
private val CURSOR_INNER_COLOR = Color(0xAA000000)
private val CURSOR_HARDNESS_COLOR = Color(0xAAFFFFFF)
private val TILE_BORDER_STROKE = Stroke(width = 1f)
private val CURSOR_INNER_STROKE = Stroke(width = 1.5f)
private val CURSOR_OUTER_STROKE = Stroke(width = 1.2f)
private val CURSOR_HARDNESS_STROKE = Stroke(width = 1f)
private const val CURSOR_HARDNESS_EPS = 0.01f
private const val DRAG_PREVIEW_INTERVAL_MS = 150L
private const val DRAG_PREVIEW_EDGE = 256
private const val IDLE_PREVIEW_EDGE = 512

private fun builtInChannels(): List<Texture2dChannel> = listOf(
    Texture2dChannel(Texture2dChannelKind.BaseColor, Ditto3dStrings.channelBaseColor()),
    Texture2dChannel(Texture2dChannelKind.Roughness, Ditto3dStrings.channelRoughness()),
    Texture2dChannel(Texture2dChannelKind.Metallic, Ditto3dStrings.channelMetallic()),
    Texture2dChannel(Texture2dChannelKind.Height, Ditto3dStrings.channelHeight()),
    Texture2dChannel(Texture2dChannelKind.Ao, Ditto3dStrings.channelAo()),
    Texture2dChannel(Texture2dChannelKind.Opacity, Ditto3dStrings.paintOpacity()),
    Texture2dChannel(Texture2dChannelKind.Normal, Ditto3dStrings.channelNormal()),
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
    onDrag: (DpOffset) -> Unit = {},
    onSize: (DpOffset) -> Unit = {},
) {
    val customNames = doc.state.projectSettings.customChannels().map { it.name }
    val channels = builtInChannels() + customNames.map { Texture2dChannel(Texture2dChannelKind.Custom, it, it) }
    var channel by remember { mutableStateOf(channels.first()) }
    if (channel !in channels) channel = channels.first()
    var showUvWire by remember { mutableStateOf(true) }
    val shownSet = doc.activePaintSet
    val texSet = shownSet?.let(doc.paint::texturesOf)
    val cols = (texSet?.udimCols ?: 1).coerceAtLeast(1)
    val rows = (texSet?.udimRows ?: 1).coerceAtLeast(1)
    var bmp by remember { mutableStateOf<ImageBitmap?>(null) }
    var lastPreviewMark by remember { mutableStateOf<TimeSource.Monotonic.ValueTimeMark?>(null) }
    var lastPreviewKey by remember { mutableStateOf<Pair<Texture2dChannel, PaintSet?>?>(null) }
    LaunchedEffect(shownSet?.mesh, showUvWire) {
        if (showUvWire && shownSet != null && doc.uvOverlaySnapshot == null) {
            doc.refreshUvPreview()
        }
    }
    LaunchedEffect(channel, shownSet, texSet, doc.textureRevision) {
        val currentKey = channel to shownSet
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
        val refreshedCustom = if (name != null && shownSet != null) doc.paint.customChannelPreview(shownSet, name) else null
        bmp = withContext(Dispatchers.Default) {
            when (channel.kind) {
                Texture2dChannelKind.BaseColor -> texSet?.baseColor?.previewBitmap(previewEdge)
                Texture2dChannelKind.Roughness -> texSet?.aorm?.channelPreviewBitmap(previewEdge, SHIFT_G)
                Texture2dChannelKind.Metallic -> texSet?.aorm?.channelPreviewBitmap(previewEdge, SHIFT_B)
                Texture2dChannelKind.Height -> texSet?.aorm?.channelPreviewBitmap(previewEdge, SHIFT_A)
                Texture2dChannelKind.Ao -> texSet?.aorm?.channelPreviewBitmap(previewEdge, SHIFT_R)
                Texture2dChannelKind.Opacity -> texSet?.baseColor?.channelPreviewBitmap(previewEdge, SHIFT_A)
                Texture2dChannelKind.Normal -> texSet?.normal?.previewBitmap(previewEdge)
                Texture2dChannelKind.Emissive -> texSet?.emissive?.previewBitmap(previewEdge, opaque = true)
                Texture2dChannelKind.Custom -> refreshedCustom?.channelPreviewBitmap(previewEdge, SHIFT_R)
            }
        }
        lastPreviewMark = TimeSource.Monotonic.markNow()
        lastPreviewKey = currentKey
    }
    SecondView(
        name = Ditto3dStrings.paint2dView(),
        onClose = { doc.texture2dViewMode = Texture2dViewMode.Hidden },
        modifier = modifier,
        remark = if (cols * rows > 1) "$cols × $rows UDIM" else "",
        onExpand = { doc.texture2dViewMode = if (expanded) Texture2dViewMode.Docked else Texture2dViewMode.Expanded },
        onDrag = onDrag,
        onSize = onSize,
    ) {
        Texture2dInteractiveCanvas(
            doc = doc,
            bitmap = bmp,
            uvSnapshot = if (showUvWire) doc.uvOverlaySnapshot else null,
            udimCols = cols,
            udimRows = rows,
            modifier = Modifier.fillMaxSize().clipToBounds(),
        )
        ViewEye(Modifier.align(Alignment.BottomEnd).padding(4.dp), small = true) {
            val choices = buildList {
                channels.forEachIndexed { index, shown ->
                    val isFirstCustom = shown.kind == Texture2dChannelKind.Custom && channels[index - 1].kind != Texture2dChannelKind.Custom
                    if (shown.kind == Texture2dChannelKind.Normal || isFirstCustom) add(MenuLine)
                    add(MenuItem(shown.label, checked = shown == channel) { channel = shown })
                }
            }
            listOf(
                MenuItem(Ditto3dStrings.paintUvOverlay(), checked = showUvWire) { showUvWire = !showUvWire },
                choiceMenu(Ditto3dStrings.viewChannel(), choices),
            )
        }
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
    var widthPx by remember { mutableFloatStateOf(1f) }
    var heightPx by remember { mutableFloatStateOf(1f) }
    var scalePx by remember { mutableFloatStateOf(0f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var hoverX by remember { mutableFloatStateOf(-1f) }
    var hoverY by remember { mutableFloatStateOf(-1f) }
    val path = remember { Paint2dPath() }
    val smoother = remember { StrokeSmoother() }
    var strokeEnd by remember { mutableStateOf<PointerFrameStep?>(null) }
    var adjustingBrush by remember { mutableStateOf(false) }
    var strokeSet by remember { mutableStateOf<PaintSet?>(null) }
    val uvWirePath = remember(uvSnapshot) {
        uvSnapshot?.takeIf { it.edgeCount in 1..UvWire.DENSE_EDGES }?.let(::build2dUvWirePath)
    }
    val denseWire by produceState<UvWire?>(null, uvSnapshot) {
        value = uvSnapshot?.takeIf { it.edgeCount > UvWire.DENSE_EDGES }?.let { dense ->
            withContext(Dispatchers.Default) { UvWire.of(dense, kinds = 1) { 0 } }
        }
    }

    fun effectiveScale(): Float {
        if (scalePx > 1f) return scalePx
        val perCol = widthPx / udimCols.coerceAtLeast(1)
        val perRow = heightPx / udimRows.coerceAtLeast(1)
        return (min(perCol, perRow) * DEFAULT_FIT_FRACTION).coerceAtLeast(MIN_ZOOM_SCALE)
    }

    fun originX(sc: Float): Float = (widthPx - sc * udimCols) * 0.5f + panX
    fun originY(sc: Float): Float = (heightPx - sc * udimRows) * 0.5f + panY

    fun panBy(moved: Offset) {
        panX += moved.x
        panY += moved.y
    }

    fun zoomAt(at: Offset, factor: Float) {
        val oldSc = effectiveScale()
        val newSc = (oldSc * factor).coerceIn(MIN_ZOOM_SCALE, MAX_ZOOM_SCALE)
        val uAt = (at.x - originX(oldSc)) / oldSc
        val vTopAt = (at.y - originY(oldSc)) / oldSc
        scalePx = newSc
        panX = at.x - uAt * newSc - (widthPx - newSc * udimCols) * 0.5f
        panY = at.y - vTopAt * newSc - (heightPx - newSc * udimRows) * 0.5f
    }

    val wireImage = rememberUvWireImage(denseWire, UV_WIRE_STYLES) {
        val sc = effectiveScale()
        UvWireView(originX(sc), originY(sc) + (udimRows - 1) * sc, sc, widthPx.roundToInt(), heightPx.roundToInt())
    }

    fun brushRadiusUv(): Float {
        val meshRadius = (doc.state.activeObject()?.bounds?.radius ?: 1f).coerceAtLeast(LEAST_MESH_RADIUS)
        return (doc.state.paintBrush.radius / (meshRadius * MESH_RADIUS_TO_UV_SPAN)).coerceIn(MIN_RADIUS_UV, MAX_RADIUS_UV)
    }

    fun paintTo(points: List<PenPoint>, isStylus: Boolean, isEraser: Boolean) {
        val set = strokeSet ?: return
        val brush = doc.state.paintBrush
        val sc = effectiveScale()
        val invSc = 1f / sc
        val ox = originX(sc)
        val oy = originY(sc)
        val rowsF = udimRows.toFloat()
        val baseRadiusUv = brushRadiusUv()
        val minSpacing = brush.spacing.coerceAtLeast(MIN_2D_SPACING)
        val layerId = doc.activePaintLayerId
        val edits = ArrayList<LayerEdit.Dabs2d>(points.size)
        for (point in points) {
            val pen = PaintPen(point.pressure, isStylus, isEraser)
            val u = (point.x - ox) * invSc
            val v = rowsF - (point.y - oy) * invSc
            val radiusUv = baseRadiusUv * Ditto3dPreferencesPages.penPrefs.radiusMultiplier(pen.pressure, pen.isStylus)
            val spacing = (radiusUv * minSpacing).coerceAtLeast(MIN_RADIUS_UV * 0.5f)
            val dabs = path.lineTo(u, v, Brush2d(radiusUv, spacing), udimCols, udimRows)
            if (dabs.isNotEmpty()) edits += LayerEdit.Dabs2d(dabs, radiusUv, brush, layerId, pen)
        }
        if (edits.isNotEmpty()) doc.paint.stroke2d.queueDabs(set, edits)
    }

    fun continueStroke(step: PointerFrameStep) {
        val brush = doc.state.paintBrush
        val lazy = if (brush.lazyMouse) brush.lazySmoothing else 0f
        val smoothing = maxOf(Ditto3dPreferencesPages.penPrefs.strokeSmoothing, lazy)
            .coerceIn(0f, Ditto3dInteractionController.MAX_STROKE_SMOOTH)
        val passed = step.path + PenPoint(step.x, step.y, step.pressure)
        paintTo(smoother.follow(passed, smoothing, doc.interaction.nowNanos()), step.isStylus, step.isEraser)
        strokeEnd = step
    }

    fun endStroke() {
        val set = strokeSet ?: return
        strokeEnd?.takeIf { !doc.state.paintBrush.lazyMouse }?.let { last ->
            smoother.catchUp()?.let { paintTo(listOf(it), last.isStylus, last.isEraser) }
        }
        strokeEnd = null
        path.end()
        strokeSet = null
        doc.paint.stroke2d.end(set, Ditto3dStrings.paintToolBrush())
    }

    fun giveUpStroke() {
        val set = strokeSet ?: return
        strokeEnd = null
        path.end()
        strokeSet = null
        doc.paint.stroke2d.cancel(set, Ditto3dStrings.paintToolBrush())
    }

    Box(
        modifier = modifier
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
                    val meshId = doc.state.activeObject()?.takeUnless(doc::refusesEdits)?.id ?: return@viewportPointerSteps
                    val set = doc.paintSet(meshId)
                    strokeSet = set
                    doc.paint.stroke2d.begin(set)
                    val start = PenPoint(info.x, info.y, info.pressure)
                    path.end()
                    strokeEnd = null
                    smoother.begin(start, doc.interaction.nowNanos())
                    paintTo(listOf(start), info.isStylus, info.isEraser)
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
                onGiveUp = {
                    if (adjustingBrush) Ditto3dBrushGesture.endDrag(doc)
                    adjustingBrush = false
                    giveUpStroke()
                    hoverX = -1f
                    hoverY = -1f
                },
                onPinch = { pinch ->
                    panBy(pinch.moved)
                    zoomAt(pinch.at, pinch.zoom)
                },
                onStep = { step ->
                    if (!adjustingBrush) {
                        hoverX = step.x
                        hoverY = step.y
                    }
                    if (step.wheelDeltaY != 0f) zoomAt(Offset(step.x, step.y), ZOOM_BASE.pow(-step.wheelDeltaY))
                    val moved = step.deltaX != 0f || step.deltaY != 0f
                    val panButtons = (step.buttons and (PointerSteps.MIDDLE or PointerSteps.SECONDARY)) != 0
                    val primary = (step.buttons and PointerSteps.PRIMARY) != 0
                    val secondary = (step.buttons and PointerSteps.SECONDARY) != 0
                    when {
                        adjustingBrush && moved && (primary || secondary) ->
                            Ditto3dBrushGesture.applyDrag(doc, step.deltaX, step.deltaY)
                        panButtons && moved -> panBy(Offset(step.deltaX, step.deltaY))
                        primary && moved -> continueStroke(step)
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
            val viewW = size.width
            val viewH = size.height
            for (r in 0 until udimRows) {
                val ty = oy + r * sc
                if (ty + sc < 0f || ty > viewH) continue
                for (c in 0 until udimCols) {
                    val tx = ox + c * sc
                    if (tx + sc < 0f || tx > viewW) continue
                    drawRect(
                        color = TILE_BORDER_COLOR,
                        topLeft = Offset(tx, ty),
                        size = Size(sc, sc),
                        style = TILE_BORDER_STROKE,
                    )
                }
            }
            if (denseWire != null) with(wireImage) { drawWire(ox, oy + (udimRows - 1) * sc, sc) }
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
                drawCircle(CURSOR_INNER_COLOR, radius = cursorR + 1f, center = center, style = CURSOR_INNER_STROKE)
                drawCircle(CURSOR_OUTER_COLOR, radius = cursorR, center = center, style = CURSOR_OUTER_STROKE)
                val hardness = doc.state.paintBrush.falloffHardness.coerceIn(0f, 1f)
                if (hardness > CURSOR_HARDNESS_EPS || adjustingBrush) {
                    drawCircle(
                        CURSOR_HARDNESS_COLOR,
                        radius = (cursorR * hardness).coerceAtLeast(1f),
                        center = center,
                        style = CURSOR_HARDNESS_STROKE,
                    )
                }
            }
        }
    }
}

private const val UV_EDGE_V1_OFF = 3
private val UV_WIRE_STYLES = listOf(UvLineStyle(UV_WIRE_COLOR.toArgb(), UV_WIRE_STROKE_PX, fades = true))

private fun build2dUvWirePath(snapshot: UvOverlaySnapshot): Path = Path().apply {
    val pairs = snapshot.edgePairs
    val count = minOf(snapshot.edgeCount, pairs.size / UV_EDGE_STRIDE)
    for (e in 0 until count) {
        val o = e * UV_EDGE_STRIDE
        moveTo(pairs[o], -pairs[o + 1])
        lineTo(pairs[o + 2], -pairs[o + UV_EDGE_V1_OFF])
    }
}
