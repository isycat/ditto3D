package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.UvOverlayView
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import java.lang.foreign.ValueLayout
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Immutable CPU-side snapshot of a mesh's 2D UV edges for zero-race rendering in [UvEditorCanvas].
 * Each edge stores 4 floats `[u0, v0, u1, v1]` in [edgePairs] and 1 bitmask byte in [edgeFlags].
 */
class UvOverlaySnapshot(val edgePairs: FloatArray, val edgeFlags: ByteArray, val edgeCount: Int)

private const val UV_EDGE_FLOATS = 4
private const val UV_EDGE_STRIDE_BYTES = 16L
private const val OFFSET_V0_BYTES = 4L
private const val OFFSET_U1_BYTES = 8L
private const val OFFSET_V1_BYTES = 12L
private const val EDGE_IDX_V0 = 1
private const val EDGE_IDX_U1 = 2
private const val EDGE_IDX_V1 = 3
private const val CHECKER_OVERLAP_PX = 0.5f

fun UvOverlayView.toSnapshot(): UvOverlaySnapshot {
    val count = edgeCount.coerceAtLeast(0)
    val pairs = FloatArray(count * UV_EDGE_FLOATS)
    val flags = ByteArray(count)
    for (e in 0 until count) {
        val base = e.toLong() * UV_EDGE_STRIDE_BYTES
        val o = e * UV_EDGE_FLOATS
        pairs[o] = uvEdgePairs.get(ValueLayout.JAVA_FLOAT, base)
        pairs[o + EDGE_IDX_V0] = uvEdgePairs.get(ValueLayout.JAVA_FLOAT, base + OFFSET_V0_BYTES)
        pairs[o + EDGE_IDX_U1] = uvEdgePairs.get(ValueLayout.JAVA_FLOAT, base + OFFSET_U1_BYTES)
        pairs[o + EDGE_IDX_V1] = uvEdgePairs.get(ValueLayout.JAVA_FLOAT, base + OFFSET_V1_BYTES)
        flags[e] = uvEdgeFlags.get(ValueLayout.JAVA_BYTE, e.toLong())
    }
    return UvOverlaySnapshot(pairs, flags, count)
}

/**
 * Interactive 2D RizomUV-style canvas callbacks handled by the editor document on the kernel thread.
 */
data class UvCanvasInteractions(
    val onClickSelect: (u: Float, v: Float, additive: Boolean) -> Unit,
    val onBoxSelect: (minU: Float, minV: Float, maxU: Float, maxV: Float, additive: Boolean) -> Unit,
    val onTransformStep: (du: Float, dv: Float, rotRad: Float, scaleU: Float, scaleV: Float, recordUndo: Boolean) -> Unit,
    val onTransformFinish: () -> Unit,
    val onUvSculptDab: (brushKind: Int, u: Float, v: Float, du: Float, dv: Float) -> Unit = { _, _, _, _, _ -> },
)

private val UV_CANVAS_BG = Color(0xFF111118)
private val UV_TILE_BG = Color(0xFF1A1926)
private val UV_CHECKER_A = Color(0xFF212030)
private val UV_CHECKER_B = Color(0xFF2B2A3E)
private val UV_GRID_MINOR = Color(0xFF312F46)
private val UV_GRID_MAJOR = Color(0xFF494668)
private val UV_EDGE_COLOR = Color(0xFF9C95C9)
private val UV_SELECTED_EDGE_COLOR = Color(0xFFFF38D6)
private val UV_SEAM_EDGE_COLOR = Color(0xFFFF3838)
private val UV_CUT_EDGE_COLOR = Color(0xFFFF8C3B)
private val UV_MARQUEE_FILL = Color(0x30BCB1F1)
private val UV_MARQUEE_BORDER = Color(0xFFBCB1F1)
private val UV_STRETCH_LOW_COLOR = Color(0xFF3B82F6)
private val UV_STRETCH_MID_COLOR = Color(0xFF22C55E)
private val UV_STRETCH_HIGH_COLOR = Color(0xFFEF4444)
private const val UV_STRETCH_EPS = 1e-5f
private const val UV_STRETCH_RATIO_MIN = 0.25f
private const val UV_STRETCH_RATIO_MAX = 3.0f
private const val UV_STRETCH_DIV = 1.5f
private const val UV_STRETCH_LOW_T = 0.35f
private const val UV_STRETCH_MID_T = 0.70f

private const val DEFAULT_TILE_FRACTION = 0.72f
private const val MIN_ZOOM_PX = 80f
private const val MAX_ZOOM_PX = 6000f
private const val WHEEL_ZOOM_BASE = 1.12f
private const val CHECKER_SUBDIVS = 16
private const val GRID_SUBDIVS = 4
private const val ROTATE_RAD_PER_PX = (PI / 180.0).toFloat()
private const val SCALE_FACTOR_PER_PX = 0.005f

/**
 * Interactive RizomUV-grade 2D UV Editor canvas:
 * - Renders UV tiles (`[0..udimTiles] × [0..1]`), optional checker or live painted PBR texture backdrop,
 *   and crisp vector UV edges (normal, seam, and selected islands highlighted in gold).
 * - Middle-drag or right-drag pans; mouse wheel zooms smoothly toward the cursor.
 * - Left-click selects the UV island under the cursor (`Shift` adds); left-drag marquee-selects in
 *   [UvToolKind.Select] or directly moves / rotates / scales selected UV islands in transform modes.
 */
@Composable
fun UvEditorCanvas(
    snapshot: UvOverlaySnapshot?,
    backdropTexture: Texture2D?,
    backdropMode: UvBackdropMode,
    activeTool: UvToolKind,
    udimTiles: Int,
    interactions: UvCanvasInteractions,
    modifier: Modifier = Modifier,
    leftClearance: Dp = 0.dp,
    textureRevision: Long = backdropTexture?.revision ?: 0L,
    texUdimCols: Int = 1,
    texUdimRows: Int = 1,
    contextMenuItems: (() -> List<MenuItem>)? = null,
) {
    val colors = LocalColors.current
    val leftClearancePx = with(LocalDensity.current) { leftClearance.toPx() }
    var widthPx by remember { mutableFloatStateOf(1f) }
    var heightPx by remember { mutableFloatStateOf(1f) }
    var scalePx by remember { mutableFloatStateOf(0f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    var marqueeStart by remember { mutableStateOf<Offset?>(null) }
    var marqueeEnd by remember { mutableStateOf<Offset?>(null) }
    var transformUndoSent by remember { mutableStateOf(false) }
    var contextMenuPos by remember { mutableStateOf<Offset?>(null) }

    val backdropBitmap: ImageBitmap? = remember(backdropTexture, textureRevision) {
        backdropTexture?.let { it.pixels.toViewportImageBitmap(it.width, it.height) }
    }

    fun effectiveScale(): Float {
        val availW = (widthPx - leftClearancePx).coerceAtLeast(120f)
        return if (scalePx > 1f) scalePx else (min(availW, heightPx) * DEFAULT_TILE_FRACTION).coerceAtLeast(120f)
    }

    fun originX(sc: Float): Float = leftClearancePx + ((widthPx - leftClearancePx) - sc * udimTiles.coerceAtLeast(1)) * 0.5f + panX
    fun originY(sc: Float): Float = (heightPx - sc) * 0.5f + panY

    fun screenToUv(sx: Float, sy: Float): Offset {
        val sc = effectiveScale()
        val ox = originX(sc)
        val oy = originY(sc)
        return Offset((sx - ox) / sc, 1f - (sy - oy) / sc)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(UV_CANVAS_BG)
            .onSizeChanged { sz ->
                widthPx = sz.width.toFloat().coerceAtLeast(1f)
                heightPx = sz.height.toFloat().coerceAtLeast(1f)
                if (scalePx <= 1f) {
                    scalePx = (min(widthPx, heightPx) * DEFAULT_TILE_FRACTION).coerceAtLeast(120f)
                }
            }
            .viewportPointerSteps(
                onPrimaryPress = { info ->
                    contextMenuPos = null
                    if (activeTool == UvToolKind.Select) {
                        marqueeStart = Offset(info.x, info.y)
                        marqueeEnd = Offset(info.x, info.y)
                    } else {
                        transformUndoSent = false
                    }
                },
                onPrimaryClick = { x, y, shift, ctrl ->
                    contextMenuPos = null
                    marqueeStart = null
                    marqueeEnd = null
                    val uv = screenToUv(x, y)
                    interactions.onClickSelect(uv.x, uv.y, shift || ctrl)
                },
                onSecondaryClick = { x, y ->
                    if (contextMenuItems != null) {
                        contextMenuPos = Offset(x, y)
                    }
                },
                onPrimaryRelease = { x, y, wasDrag, shift ->
                    if (activeTool == UvToolKind.Select) {
                        val start = marqueeStart
                        marqueeStart = null
                        marqueeEnd = null
                        if (wasDrag && start != null) {
                            val a = screenToUv(start.x, start.y)
                            val b = screenToUv(x, y)
                            interactions.onBoxSelect(
                                min(a.x, b.x),
                                min(a.y, b.y),
                                max(a.x, b.x),
                                max(a.y, b.y),
                                shift,
                            )
                        }
                    } else if (wasDrag && transformUndoSent) {
                        transformUndoSent = false
                        interactions.onTransformFinish()
                    }
                },
                onStep = { step ->
                    val sc = effectiveScale()
                    if (step.wheelDeltaY != 0f) {
                        val factor = WHEEL_ZOOM_BASE.pow(-step.wheelDeltaY)
                        val nextScale = (sc * factor).coerceIn(MIN_ZOOM_PX, MAX_ZOOM_PX)
                        val uvBefore = screenToUv(step.x, step.y)
                        scalePx = nextScale
                        val tiles = udimTiles.coerceAtLeast(1)
                        panX = step.x - uvBefore.x * nextScale - leftClearancePx -
                            ((widthPx - leftClearancePx) - nextScale * tiles) * 0.5f
                        panY = step.y - (1f - uvBefore.y) * nextScale - (heightPx - nextScale) * 0.5f
                    }
                    val panButtons = (step.buttons and (PointerSteps.MIDDLE or PointerSteps.SECONDARY)) != 0
                    if (panButtons && (step.deltaX != 0f || step.deltaY != 0f)) {
                        panX += step.deltaX
                        panY += step.deltaY
                    } else if ((step.buttons and PointerSteps.PRIMARY) != 0 && (step.deltaX != 0f || step.deltaY != 0f)) {
                        when (activeTool) {
                            UvToolKind.Select -> {
                                marqueeEnd = Offset(step.x, step.y)
                            }
                            UvToolKind.Move -> {
                                val first = !transformUndoSent
                                transformUndoSent = true
                                interactions.onTransformStep(step.deltaX / sc, -step.deltaY / sc, 0f, 1f, 1f, first)
                            }
                            UvToolKind.Rotate -> {
                                val first = !transformUndoSent
                                transformUndoSent = true
                                interactions.onTransformStep(0f, 0f, -step.deltaX * ROTATE_RAD_PER_PX, 1f, 1f, first)
                            }
                            UvToolKind.Scale -> {
                                val first = !transformUndoSent
                                transformUndoSent = true
                                val factor = (1f + (step.deltaX - step.deltaY) * SCALE_FACTOR_PER_PX).coerceIn(0.2f, 5f)
                                interactions.onTransformStep(0f, 0f, 0f, factor, factor, first)
                            }
                            UvToolKind.SculptGrab, UvToolKind.SculptRelax, UvToolKind.SculptPinch -> {
                                transformUndoSent = true
                                val uv = screenToUv(step.x, step.y)
                                val kind = when (activeTool) {
                                    UvToolKind.SculptRelax -> 1
                                    UvToolKind.SculptPinch -> 2
                                    else -> 0
                                }
                                interactions.onUvSculptDab(kind, uv.x, uv.y, step.deltaX / sc, -step.deltaY / sc)
                            }
                        }
                    }
                },
            ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val sc = effectiveScale()
            val tiles = udimTiles.coerceAtLeast(1)
            val ox = originX(sc)
            val oy = originY(sc)
            val cols = texUdimCols.coerceAtLeast(1)
            val rows = texUdimRows.coerceAtLeast(1)

            for (tile in 0 until tiles) {
                val tx = ox + tile * sc
                val tileSrc = if (backdropBitmap != null && tile < cols) {
                    val tw = (backdropBitmap.width / cols).coerceAtLeast(1)
                    val th = (backdropBitmap.height / rows).coerceAtLeast(1)
                    IntOffset(tile * tw, (rows - 1) * th) to IntSize(tw, th)
                } else {
                    null
                }
                drawUvTileBackdrop(tx, oy, sc, backdropMode, backdropBitmap, tileSrc)
                drawUvTileGrid(tx, oy, sc, colors.borderStrong)
            }

            if (snapshot != null && snapshot.edgeCount > 0) {
                drawUvEdges(snapshot, ox, oy, sc, stretchOverlay = backdropMode == UvBackdropMode.Stretch)
            }

            val mStart = marqueeStart
            val mEnd = marqueeEnd
            if (mStart != null && mEnd != null) {
                val left = min(mStart.x, mEnd.x)
                val top = min(mStart.y, mEnd.y)
                val w = max(mStart.x, mEnd.x) - left
                val h = max(mStart.y, mEnd.y) - top
                if (w > 2f || h > 2f) {
                    drawRect(UV_MARQUEE_FILL, Offset(left, top), Size(w, h))
                    drawRect(UV_MARQUEE_BORDER, Offset(left, top), Size(w, h), style = Stroke(width = 1.2f))
                }
            }
        }
        val menuAt = contextMenuPos
        if (menuAt != null && contextMenuItems != null) {
            Box(Modifier.offset { IntOffset(menuAt.x.roundToInt(), menuAt.y.roundToInt()) }) {
                ActionBarPopupMenu(onDismiss = { contextMenuPos = null }, items = contextMenuItems(), preferAbove = false)
            }
        }
    }
}

private fun DrawScope.drawUvTileBackdrop(
    tx: Float,
    ty: Float,
    sc: Float,
    mode: UvBackdropMode,
    texture: ImageBitmap?,
    srcSlice: Pair<IntOffset, IntSize>? = null,
) {
    drawRect(UV_TILE_BG, Offset(tx, ty), Size(sc, sc))
    when (mode) {
        UvBackdropMode.Checker -> drawUvChecker(tx, ty, sc)
        UvBackdropMode.Texture -> if (texture != null && srcSlice != null) {
            drawImage(
                image = texture,
                srcOffset = srcSlice.first,
                srcSize = srcSlice.second,
                dstOffset = IntOffset(tx.roundToInt(), ty.roundToInt()),
                dstSize = IntSize(sc.roundToInt().coerceAtLeast(1), sc.roundToInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.Medium,
            )
        } else {
            drawUvChecker(tx, ty, sc)
        }
        UvBackdropMode.Stretch -> Unit
        UvBackdropMode.None -> Unit
    }
}

private fun DrawScope.drawUvChecker(tx: Float, ty: Float, sc: Float) {
    val cell = sc / CHECKER_SUBDIVS
    val cellSize = Size(cell + CHECKER_OVERLAP_PX, cell + CHECKER_OVERLAP_PX)
    for (row in 0 until CHECKER_SUBDIVS) {
        for (col in 0 until CHECKER_SUBDIVS) {
            val colr = if ((row + col) % 2 == 0) UV_CHECKER_A else UV_CHECKER_B
            drawRect(colr, Offset(tx + col * cell, ty + row * cell), cellSize)
        }
    }
}

private fun DrawScope.drawUvTileGrid(tx: Float, ty: Float, sc: Float, borderColor: Color) {
    for (i in 1 until GRID_SUBDIVS) {
        val d = sc * i / GRID_SUBDIVS
        val c = if (i == GRID_SUBDIVS / 2) UV_GRID_MAJOR else UV_GRID_MINOR
        drawLine(c, Offset(tx + d, ty), Offset(tx + d, ty + sc), strokeWidth = 1f)
        drawLine(c, Offset(tx, ty + d), Offset(tx + sc, ty + d), strokeWidth = 1f)
    }
    drawRect(borderColor, Offset(tx, ty), Size(sc, sc), style = Stroke(width = 1.2f))
}

private fun DrawScope.drawUvEdges(snapshot: UvOverlaySnapshot, ox: Float, oy: Float, sc: Float, stretchOverlay: Boolean) {
    val pairs = snapshot.edgePairs
    val flags = snapshot.edgeFlags
    val count = snapshot.edgeCount
    val avgLen = if (stretchOverlay && count > 0) computeMeanUvEdgeLength(pairs, count) else 1f
    val highlightBits = EditOverlayView.EDGE_SELECTED_BIT or EditOverlayView.EDGE_SEAM_BIT or EditOverlayView.EDGE_UV_CUT_BIT
    for (e in 0 until count) {
        if ((flags[e].toInt() and highlightBits) != 0) continue
        val o = e * UV_EDGE_FLOATS
        val u0 = pairs[o]
        val v0 = pairs[o + EDGE_IDX_V0]
        val u1 = pairs[o + EDGE_IDX_U1]
        val v1 = pairs[o + EDGE_IDX_V1]
        val col = if (stretchOverlay) stretchEdgeColor(u1 - u0, v1 - v0, avgLen) else UV_EDGE_COLOR
        drawLine(
            color = col,
            start = Offset(ox + u0 * sc, oy + (1f - v0) * sc),
            end = Offset(ox + u1 * sc, oy + (1f - v1) * sc),
            strokeWidth = if (stretchOverlay) 1.5f else 1f,
        )
    }
    drawUvHighlightedEdges(snapshot, ox, oy, sc)
}

private fun DrawScope.drawUvHighlightedEdges(snapshot: UvOverlaySnapshot, ox: Float, oy: Float, sc: Float) {
    val pairs = snapshot.edgePairs
    val flags = snapshot.edgeFlags
    for (e in 0 until snapshot.edgeCount) {
        val f = flags[e].toInt()
        val isSel = (f and EditOverlayView.EDGE_SELECTED_BIT) != 0
        val isSeam = (f and EditOverlayView.EDGE_SEAM_BIT) != 0
        val isCut = (f and EditOverlayView.EDGE_UV_CUT_BIT) != 0
        if (!isSel && !isSeam && !isCut) continue
        val o = e * UV_EDGE_FLOATS
        val col = when {
            isSel -> UV_SELECTED_EDGE_COLOR
            isSeam -> UV_SEAM_EDGE_COLOR
            else -> UV_CUT_EDGE_COLOR
        }
        val strokeW = when {
            isSel -> 2.0f
            isSeam -> 2.1f
            else -> 1.7f
        }
        drawLine(
            color = col,
            start = Offset(ox + pairs[o] * sc, oy + (1f - pairs[o + EDGE_IDX_V0]) * sc),
            end = Offset(ox + pairs[o + EDGE_IDX_U1] * sc, oy + (1f - pairs[o + EDGE_IDX_V1]) * sc),
            strokeWidth = strokeW,
        )
    }
}

private fun computeMeanUvEdgeLength(pairs: FloatArray, count: Int): Float {
    var sum = 0.0
    for (e in 0 until count) {
        val o = e * UV_EDGE_FLOATS
        val du = (pairs[o + EDGE_IDX_U1] - pairs[o]).toDouble()
        val dv = (pairs[o + EDGE_IDX_V1] - pairs[o + EDGE_IDX_V0]).toDouble()
        sum += kotlin.math.hypot(du, dv)
    }
    return (sum / count.coerceAtLeast(1)).toFloat().coerceAtLeast(UV_STRETCH_EPS)
}

private fun stretchEdgeColor(du: Float, dv: Float, meanLen: Float): Color {
    val len = kotlin.math.hypot(du.toDouble(), dv.toDouble()).toFloat()
    val ratio = (len / meanLen).coerceIn(UV_STRETCH_RATIO_MIN, UV_STRETCH_RATIO_MAX)
    val t = (kotlin.math.abs(ratio - 1f) / UV_STRETCH_DIV).coerceIn(0f, 1f)
    return when {
        t < UV_STRETCH_LOW_T -> UV_STRETCH_LOW_COLOR
        t < UV_STRETCH_MID_T -> UV_STRETCH_MID_COLOR
        else -> UV_STRETCH_HIGH_COLOR
    }
}
