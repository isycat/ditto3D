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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.Paint2dUdimDabParams
import com.isycat.ditto3d.kernel.paint2dUdimDab
import com.isycat.ditto3d.kernel.setBrushEmissive
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.PointerSteps
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.canvasPointerDrag
import com.isycat.ditto3d.viewport.toViewportImageBitmap
import com.isycat.ditto3d.viewport.viewportPointerSteps
import kotlinx.coroutines.launch
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.rememberHover
import java.awt.Cursor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private enum class Texture2dChannel(val label: String) {
    BaseColor("Base Color"),
    Aorm("AO / Rough / Metal"),
    Normal("Normal"),
    Emissive("Emissive"),
}

private const val DEFAULT_FIT_FRACTION = 0.88f
private const val MIN_ZOOM_SCALE = 60f
private const val MAX_ZOOM_SCALE = 6000f
private const val ZOOM_BASE = 1.12f
private const val MESH_RADIUS_TO_UV_SPAN = 3.2f
private const val MIN_RADIUS_UV = 0.002f
private const val MAX_RADIUS_UV = 0.45f
private const val MIN_2D_SPACING = 0.15f
private const val MAX_2D_SUBSTEPS = 32
private val HEADER_HEIGHT = 28.dp
private val PANE_CORNER = 10.dp
private val RESIZE_CORNER_SIZE = 14.dp
private val UV_WIRE_COLOR = Color(0x88DCD6FF)
private val TILE_BORDER_COLOR = Color(0xFF6B6592)
private val CURSOR_OUTER_COLOR = Color(0xEEFFFFFF)
private val CURSOR_INNER_COLOR = Color(0xAA000000)

/**
 * Substance Painter-style movable & resizable **2D Texture Map Pane** with:
 * - Drag-by-header repositioning + corner resize handle (never stuck over the orientation cube!)
 * - Channel picker (`BaseColor`, `AORM`, `Normal`, `Emissive`) + UV wireframe toggle
 * - Direct **2D Texture & Mask Painting** synced live to the 3D viewport!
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
    var channel by remember { mutableStateOf(Texture2dChannel.BaseColor) }
    var showUvWire by remember { mutableStateOf(true) }
    val activeId = doc.state.activeObjectId
    val texSet = activeId?.let { doc.texturesByMesh[it]?.firstOrNull() }
    val cols = (texSet?.udimCols ?: 1).coerceAtLeast(1)
    val rows = (texSet?.udimRows ?: 1).coerceAtLeast(1)
    val displayTex: Texture2D? = when (channel) {
        Texture2dChannel.BaseColor -> texSet?.baseColor
        Texture2dChannel.Aorm -> texSet?.aorm
        Texture2dChannel.Normal -> texSet?.normal
        Texture2dChannel.Emissive -> texSet?.emissive
    }
    val bmp: ImageBitmap? = remember(displayTex, doc.textureRevision) {
        displayTex?.let { it.pixels.toViewportImageBitmap(it.width, it.height) }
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

@Composable
private fun Texture2dResizeCorner(onResizeDelta: (Float, Float) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val hover = rememberHover()
    var lastX by remember { mutableFloatStateOf(0f) }
    var lastY by remember { mutableFloatStateOf(0f) }
    val gripColor = if (hover.hovered) colors.accent else colors.textMuted.copy(alpha = 0.55f)
    Box(
        modifier = modifier
            .size(RESIZE_CORNER_SIZE)
            .hoverable(hover.source)
            .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR)))
            .canvasPointerDrag(
                onPress = { s ->
                    lastX = s.x
                    lastY = s.y
                },
                onDrag = { s ->
                    val dx = s.x - lastX
                    val dy = s.y - lastY
                    lastX = s.x
                    lastY = s.y
                    if (dx != 0f || dy != 0f) onResizeDelta(dx, dy)
                },
            ),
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
    onChannel: (Texture2dChannel) -> Unit,
    showUvWire: Boolean,
    onToggleUvWire: () -> Unit,
    expanded: Boolean,
    tileSummary: String?,
    onMoveDelta: ((Float, Float) -> Unit)?,
) {
    val colors = LocalColors.current
    var dragStartX by remember { mutableFloatStateOf(0f) }
    var dragStartY by remember { mutableFloatStateOf(0f) }
    val dragMod = if (onMoveDelta != null) {
        Modifier
            .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR)))
            .canvasPointerDrag(
                onPress = { s ->
                    dragStartX = s.x
                    dragStartY = s.y
                },
                onDrag = { s ->
                    val dx = s.x - dragStartX
                    val dy = s.y - dragStartY
                    if (dx != 0f || dy != 0f) onMoveDelta(dx, dy)
                },
            )
    } else {
        Modifier
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HEADER_HEIGHT)
            .background(colors.panelRaised)
            .then(dragMod)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (tileSummary != null) {
            Label(tileSummary, style = LocalType.current.small, color = colors.textSecondary)
        }
        Box(Modifier.weight(1f)) {
            DittoDropdown(
                selected = channel,
                options = Texture2dChannel.entries,
                label = { it.label },
                onSelect = onChannel,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        IconButton(
            icon = Icons.Grid,
            tooltip = "Toggle UV Overlay",
            selected = showUvWire,
            size = 22.dp,
            iconSize = 12.dp,
            onClick = onToggleUvWire,
        )
        IconButton(
            icon = Icons.ChevronDown,
            tooltip = if (expanded) "Restore Floating Size" else "Expand Full 2D View",
            selected = expanded,
            size = 22.dp,
            iconSize = 12.dp,
            modifier = Modifier.rotate(if (expanded) 0f else 180f),
            onClick = {
                doc.texture2dViewMode = if (expanded) Texture2dViewMode.Docked else Texture2dViewMode.Expanded
            },
        )
        IconButton(
            icon = Icons.Close,
            tooltip = "Close 2D View",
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

    fun paintSegmentTo(sx: Float, sy: Float, isPress: Boolean) {
        val (u, v) = screenToUv(sx, sy)
        val maxU = udimCols.toFloat()
        val maxV = udimRows.toFloat()
        if (u !in 0f..maxU || v !in 0f..maxV) {
            if (isPress) {
                lastPaintU = -1f
                lastPaintV = -1f
            }
            return
        }
        val radiusUv = brushRadiusUv()
        if (isPress || lastPaintU < 0f) {
            lastPaintU = u
            lastPaintV = v
            paint2dDabsOnActiveMesh(doc, listOf(u to v), radiusUv)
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
        paint2dDabsOnActiveMesh(doc, pts, radiusUv)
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
                    paintSegmentTo(info.x, info.y, isPress = true)
                },
                onPrimaryRelease = { _, _, _, _ ->
                    lastPaintU = -1f
                    lastPaintV = -1f
                },
                onExit = {
                    hoverX = -1f
                    hoverY = -1f
                },
                onStep = { step ->
                    hoverX = step.x
                    hoverY = step.y
                    if (step.wheelDeltaY != 0f) {
                        val oldSc = effectiveScale()
                        val newSc = (oldSc * ZOOM_BASE.pow(-step.wheelDeltaY)).coerceIn(MIN_ZOOM_SCALE, MAX_ZOOM_SCALE)
                        val uAt = (step.x - originX(oldSc)) / oldSc
                        val vTopAt = (step.y - originY(oldSc)) / oldSc
                        scalePx = newSc
                        panX = step.x - uAt * newSc - (widthPx - newSc * udimCols) * 0.5f
                        panY = step.y - vTopAt * newSc - (heightPx - newSc * udimRows) * 0.5f
                    }
                    val panButtons = (step.buttons and (PointerSteps.MIDDLE or PointerSteps.SECONDARY)) != 0
                    if (panButtons && (step.deltaX != 0f || step.deltaY != 0f)) {
                        panX += step.deltaX
                        panY += step.deltaY
                    } else if ((step.buttons and PointerSteps.PRIMARY) != 0 && (step.deltaX != 0f || step.deltaY != 0f)) {
                        paintSegmentTo(step.x, step.y, isPress = false)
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
            if (uvSnapshot != null && uvSnapshot.edgeCount > 0) {
                draw2dUvWire(uvSnapshot, ox, oy, sc, udimRows)
            }
            if (hoverX >= 0f && hoverY >= 0f) {
                val cursorR = (brushRadiusUv() * sc).coerceAtLeast(2f)
                val center = Offset(hoverX, hoverY)
                drawCircle(CURSOR_INNER_COLOR, radius = cursorR + 1f, center = center, style = Stroke(width = 1.5f))
                drawCircle(CURSOR_OUTER_COLOR, radius = cursorR, center = center, style = Stroke(width = 1.2f))
            }
        }
    }
}

private fun DrawScope.draw2dUvWire(snapshot: UvOverlaySnapshot, ox: Float, oy: Float, sc: Float, udimRows: Int) {
    val pairs = snapshot.edgePairs
    val count = snapshot.edgeCount
    val baseY = oy + udimRows * sc
    for (e in 0 until count) {
        val o = e * 4
        val x0 = ox + pairs[o] * sc
        val y0 = baseY - pairs[o + 1] * sc
        val x1 = ox + pairs[o + 2] * sc
        val y1 = baseY - pairs[o + 3] * sc
        drawLine(UV_WIRE_COLOR, Offset(x0, y0), Offset(x1, y1), strokeWidth = 0.8f)
    }
}

private fun paint2dDabsOnActiveMesh(doc: Ditto3dDocument, uvPoints: List<Pair<Float, Float>>, radiusUv: Float) {
    val meshId = doc.state.activeObjectId ?: return
    val brush = doc.state.paintBrush
    val falloff = FalloffCurve.entries.getOrElse(brush.falloffOrdinal) { FalloffCurve.Smooth }
    val paintMask = brush.tool == PaintToolKind.MaskPaint
    val eraser = brush.tool == PaintToolKind.Eraser
    doc.context.scope.launch {
        val tex = doc.actor.runOnKernel { scene ->
            val stack = doc.paint.ensureStackSync(scene, meshId)
            val layerId = if (paintMask) {
                doc.activePaintLayerId ?: doc.paint.resolvePaintableLayerId(stack)
            } else {
                doc.paint.resolvePaintableLayerId(stack)
            }
            val emMul = if (brush.paintEmissive) brush.emissiveStrength else 0f
            stack.setBrushEmissive(brush.emissiveR * emMul, brush.emissiveG * emMul, brush.emissiveB * emMul)
            for ((u, v) in uvPoints) {
                stack.paint2dUdimDab(
                    Paint2dUdimDabParams(
                        layerId = layerId,
                        u = u,
                        v = v,
                        channelMask = brush.channelMask,
                        r = brush.baseR,
                        g = brush.baseG,
                        b = brush.baseB,
                        metallic = brush.metallic,
                        roughness = brush.roughness,
                        height = (brush.height * 0.5f + 0.5f).coerceIn(0f, 1f),
                        radiusUv = radiusUv,
                        strength = (brush.strength * brush.flow).coerceIn(0.04f, 1f),
                        falloff = falloff,
                        eraser = eraser,
                        paintMask = paintMask,
                        maskValue = if (brush.maskPaintWhite) 1f else 0f,
                    ),
                )
            }
            stack.evaluateDirty()
            doc.paint.packStackTextures(meshId, stack)
        }
        doc.attachMeshTexture(meshId, tex)
    }
}
