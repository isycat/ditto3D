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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.kernel.EditOverlayFlags
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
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
private const val EDGE_IDX_V0 = 1
private const val EDGE_IDX_U1 = 2
private const val EDGE_IDX_V1 = 3
private const val CHECKER_OVERLAP_PX = 0.5f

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
private val UV_GIZMO_X_COLOR = Color(0xFFEF5350)
private val UV_GIZMO_Y_COLOR = Color(0xFF66BB6A)
private val UV_GIZMO_RING_COLOR = Color(0xFF7B9CFF)
private val UV_GIZMO_ACTIVE_COLOR = Color(0xFFFFCA28)
private val UV_GIZMO_CENTER_FILL = Color(0xCCFFFFFF)
private const val UV_GIZMO_LEN_PX = 58f
private const val UV_GIZMO_RING_PX = 50f
private const val UV_GIZMO_ARROW_PX = 10f
private const val UV_GIZMO_CAP_PX = 8f
private const val UV_GIZMO_CENTER_PX = 9f
private const val UV_GIZMO_HIT_PX = 14f
private const val UV_GIZMO_TICK_IN = 44f
private const val UV_GIZMO_TICK_OUT = 56f
private const val UV_GIZMO_STROKE_PX = 2.4f
private const val UV_GIZMO_ACTIVE_STROKE_PX = 3.4f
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
private const val MIN_UV_STROKE = 1e-5f
private const val NORMAL_EDGE_STROKE_PX = 1f
private const val STRETCH_EDGE_STROKE_PX = 1.5f
private const val CUT_EDGE_STROKE_PX = 1.7f
private const val SELECTED_EDGE_STROKE_PX = 2.0f
private const val SEAM_EDGE_STROKE_PX = 2.1f

private class CachedUvPaths(
    val normalPath: Path?,
    val stretchPaths: Array<Path?>,
    val cutPath: Path?,
    val seamPath: Path?,
    val selectedPath: Path?,
    val selectedPivotUv: Offset?,
)

private val UV_CHECKER_PATH: Path = buildUvCheckerPath()
private val UV_GRID_MINOR_PATH: Path = buildUvGridPath(major = false)
private val UV_GRID_MAJOR_PATH: Path = buildUvGridPath(major = true)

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
    var activeGizmoAxis by remember { mutableStateOf(UvGizmoAxis.Free) }
    var gizmoDragging by remember { mutableStateOf(false) }
    var lastRotateAngle by remember { mutableStateOf<Float?>(null) }
    var contextMenuPos by remember { mutableStateOf<Offset?>(null) }

    val backdropBitmap = remember(backdropMode, backdropTexture, textureRevision) {
        if (backdropMode == UvBackdropMode.Texture) backdropTexture?.previewBitmap() else null
    }
    val stretchOverlay = backdropMode == UvBackdropMode.Stretch
    val cachedPaths = remember(snapshot, stretchOverlay) {
        snapshot?.takeIf { it.edgeCount > 0 }?.let { buildCachedUvPaths(it, stretchOverlay) }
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
                    val isMarqueeTool = activeTool == UvToolKind.Select ||
                        activeTool == UvToolKind.CutSeam ||
                        activeTool == UvToolKind.WeldSeam
                    if (isMarqueeTool) {
                        marqueeStart = Offset(info.x, info.y)
                        marqueeEnd = Offset(info.x, info.y)
                        gizmoDragging = false
                    } else {
                        transformUndoSent = false
                        val sc = effectiveScale()
                        val pivot = cachedPaths?.selectedPivotUv?.let { Offset(originX(sc) + it.x * sc, originY(sc) + it.y * sc) }
                        activeGizmoAxis = if (pivot != null && (activeTool == UvToolKind.Move || activeTool == UvToolKind.Scale)) {
                            hitTestUvGizmoAxis(Offset(info.x, info.y), pivot)
                        } else {
                            UvGizmoAxis.Free
                        }
                        lastRotateAngle = if (pivot != null && activeTool == UvToolKind.Rotate) {
                            atan2(info.y - pivot.y, info.x - pivot.x)
                        } else {
                            null
                        }
                        gizmoDragging = true
                    }
                },
                onPrimaryClick = { x, y, shift, ctrl ->
                    contextMenuPos = null
                    marqueeStart = null
                    marqueeEnd = null
                    gizmoDragging = false
                    activeGizmoAxis = UvGizmoAxis.Free
                    lastRotateAngle = null
                    val uv = screenToUv(x, y)
                    interactions.onClickSelect(uv.x, uv.y, shift || ctrl)
                },
                onSecondaryClick = { x, y ->
                    if (contextMenuItems != null) {
                        contextMenuPos = Offset(x, y)
                    }
                },
                onPrimaryRelease = { x, y, wasDrag, shift ->
                    gizmoDragging = false
                    activeGizmoAxis = UvGizmoAxis.Free
                    lastRotateAngle = null
                    val isMarqueeTool = activeTool == UvToolKind.Select ||
                        activeTool == UvToolKind.CutSeam ||
                        activeTool == UvToolKind.WeldSeam
                    if (isMarqueeTool) {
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
                            UvToolKind.Select, UvToolKind.CutSeam, UvToolKind.WeldSeam -> {
                                marqueeEnd = Offset(step.x, step.y)
                            }
                            UvToolKind.Move -> {
                                val first = !transformUndoSent
                                transformUndoSent = true
                                val du = if (activeGizmoAxis == UvGizmoAxis.V) 0f else step.deltaX / sc
                                val dv = if (activeGizmoAxis == UvGizmoAxis.U) 0f else -step.deltaY / sc
                                interactions.onTransformStep(du, dv, 0f, 1f, 1f, first)
                            }
                            UvToolKind.Rotate -> {
                                val first = !transformUndoSent
                                transformUndoSent = true
                                val pivot = cachedPaths?.selectedPivotUv?.let { Offset(originX(sc) + it.x * sc, originY(sc) + it.y * sc) }
                                val dAngle = if (pivot != null) {
                                    val cur = atan2(step.y - pivot.y, step.x - pivot.x)
                                    val prev = lastRotateAngle ?: cur
                                    lastRotateAngle = cur
                                    wrapDeltaAngle(prev - cur)
                                } else {
                                    -step.deltaX * ROTATE_RAD_PER_PX
                                }
                                interactions.onTransformStep(0f, 0f, dAngle, 1f, 1f, first)
                            }
                            UvToolKind.Scale -> {
                                val first = !transformUndoSent
                                transformUndoSent = true
                                val sx = (1f + step.deltaX * SCALE_FACTOR_PER_PX).coerceIn(0.2f, 5f)
                                val sy = (1f - step.deltaY * SCALE_FACTOR_PER_PX).coerceIn(0.2f, 5f)
                                val uniform = (1f + (step.deltaX - step.deltaY) * SCALE_FACTOR_PER_PX).coerceIn(0.2f, 5f)
                                val (su, sv) = when (activeGizmoAxis) {
                                    UvGizmoAxis.U -> sx to 1f
                                    UvGizmoAxis.V -> 1f to sy
                                    UvGizmoAxis.Free -> uniform to uniform
                                }
                                interactions.onTransformStep(0f, 0f, 0f, su, sv, first)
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

            if (cachedPaths != null) {
                drawCachedUvPaths(cachedPaths, ox, oy, sc, stretchOverlay)
                if (activeTool in setOf(UvToolKind.Move, UvToolKind.Rotate, UvToolKind.Scale)) {
                    cachedPaths.selectedPivotUv?.let { p ->
                        val pivot = Offset(ox + p.x * sc, oy + p.y * sc)
                        drawUvTransformGizmo(pivot, activeTool, if (gizmoDragging) activeGizmoAxis else null, lastRotateAngle)
                    }
                }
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

private fun buildUvCheckerPath(): Path = Path().apply {
    val cell = 1f / CHECKER_SUBDIVS
    for (row in 0 until CHECKER_SUBDIVS) {
        val y0 = row * cell
        val y1 = y0 + cell
        var col = 1 - (row and 1)
        while (col < CHECKER_SUBDIVS) {
            val x0 = col * cell
            val x1 = x0 + cell
            moveTo(x0, y0)
            lineTo(x1, y0)
            lineTo(x1, y1)
            lineTo(x0, y1)
            close()
            col += 2
        }
    }
}

private fun buildUvGridPath(major: Boolean): Path = Path().apply {
    for (i in 1 until GRID_SUBDIVS) {
        val isMajor = i == GRID_SUBDIVS / 2
        if (isMajor != major) continue
        val d = i.toFloat() / GRID_SUBDIVS
        moveTo(d, 0f)
        lineTo(d, 1f)
        moveTo(0f, d)
        lineTo(1f, d)
    }
}

private fun DrawScope.drawUvChecker(tx: Float, ty: Float, sc: Float) {
    drawRect(UV_CHECKER_A, Offset(tx, ty), Size(sc + CHECKER_OVERLAP_PX, sc + CHECKER_OVERLAP_PX))
    withTransform({
        translate(left = tx, top = ty)
        scale(scaleX = sc, scaleY = sc, pivot = Offset.Zero)
    }) {
        drawPath(UV_CHECKER_PATH, UV_CHECKER_B)
    }
}

private fun DrawScope.drawUvTileGrid(tx: Float, ty: Float, sc: Float, borderColor: Color) {
    val strokeW = (1f / sc).coerceAtLeast(MIN_UV_STROKE)
    withTransform({
        translate(left = tx, top = ty)
        scale(scaleX = sc, scaleY = sc, pivot = Offset.Zero)
    }) {
        drawPath(UV_GRID_MINOR_PATH, UV_GRID_MINOR, style = Stroke(width = strokeW))
        drawPath(UV_GRID_MAJOR_PATH, UV_GRID_MAJOR, style = Stroke(width = strokeW))
    }
    drawRect(borderColor, Offset(tx, ty), Size(sc, sc), style = Stroke(width = 1.2f))
}

private const val UV_PIVOT_HALF = 0.5f

private class UvPathBuilder(private val stretchOverlay: Boolean, private val avgLen: Float) {
    var normal: Path? = null
    val stretch = arrayOfNulls<Path>(3)
    var cut: Path? = null
    var seam: Path? = null
    var selected: Path? = null
    var minU = Float.POSITIVE_INFINITY
    var maxU = Float.NEGATIVE_INFINITY
    var minV = Float.POSITIVE_INFINITY
    var maxV = Float.NEGATIVE_INFINITY

    fun addEdge(u0: Float, v0: Float, u1: Float, v1: Float, flags: Int) {
        val target = resolveTargetPath(u0, v0, u1, v1, flags)
        target.moveTo(u0, 1f - v0)
        target.lineTo(u1, 1f - v1)
    }

    private fun resolveTargetPath(u0: Float, v0: Float, u1: Float, v1: Float, flags: Int): Path = when {
        (flags and EditOverlayFlags.EDGE_SELECTED_BIT) != 0 -> {
            minU = min(minU, min(u0, u1))
            maxU = max(maxU, max(u0, u1))
            minV = min(minV, min(v0, v1))
            maxV = max(maxV, max(v0, v1))
            selected ?: Path().also { selected = it }
        }
        (flags and EditOverlayFlags.EDGE_SEAM_BIT) != 0 -> seam ?: Path().also { seam = it }
        (flags and EditOverlayFlags.EDGE_UV_CUT_BIT) != 0 -> cut ?: Path().also { cut = it }
        stretchOverlay -> {
            val bucket = stretchBucket(u1 - u0, v1 - v0, avgLen)
            stretch[bucket] ?: Path().also { stretch[bucket] = it }
        }
        else -> normal ?: Path().also { normal = it }
    }

    fun build(): CachedUvPaths = CachedUvPaths(
        normalPath = normal,
        stretchPaths = stretch,
        cutPath = cut,
        seamPath = seam,
        selectedPath = selected,
        selectedPivotUv = if (selected != null) Offset(UV_PIVOT_HALF * (minU + maxU), 1f - UV_PIVOT_HALF * (minV + maxV)) else null,
    )
}

private fun buildCachedUvPaths(snapshot: UvOverlaySnapshot, stretchOverlay: Boolean): CachedUvPaths {
    val pairs = snapshot.edgePairs
    val flags = snapshot.edgeFlags
    val count = minOf(snapshot.edgeCount, pairs.size / UV_EDGE_FLOATS, flags.size)
    val avgLen = if (stretchOverlay && count > 0) computeMeanUvEdgeLength(pairs, count) else 1f
    val builder = UvPathBuilder(stretchOverlay, avgLen)
    for (e in 0 until count) {
        val o = e * UV_EDGE_FLOATS
        builder.addEdge(pairs[o], pairs[o + EDGE_IDX_V0], pairs[o + EDGE_IDX_U1], pairs[o + EDGE_IDX_V1], flags[e].toInt())
    }
    return builder.build()
}

private val UV_STRETCH_COLORS = arrayOf(UV_STRETCH_LOW_COLOR, UV_STRETCH_MID_COLOR, UV_STRETCH_HIGH_COLOR)

private fun DrawScope.drawCachedUvPaths(cached: CachedUvPaths, ox: Float, oy: Float, sc: Float, stretchOverlay: Boolean) {
    val invSc = 1f / sc.coerceAtLeast(1f)
    withTransform({
        translate(left = ox, top = oy)
        scale(scaleX = sc, scaleY = sc, pivot = Offset.Zero)
    }) {
        if (stretchOverlay) {
            val sw = Stroke(width = (STRETCH_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE))
            for (i in cached.stretchPaths.indices) {
                cached.stretchPaths[i]?.let { drawPath(it, UV_STRETCH_COLORS[i], style = sw) }
            }
        } else {
            cached.normalPath?.let {
                drawPath(it, UV_EDGE_COLOR, style = Stroke(width = (NORMAL_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)))
            }
        }
        cached.cutPath?.let {
            drawPath(it, UV_CUT_EDGE_COLOR, style = Stroke(width = (CUT_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)))
        }
        cached.seamPath?.let {
            drawPath(it, UV_SEAM_EDGE_COLOR, style = Stroke(width = (SEAM_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)))
        }
        cached.selectedPath?.let {
            drawPath(it, UV_SELECTED_EDGE_COLOR, style = Stroke(width = (SELECTED_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)))
        }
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

private fun stretchBucket(du: Float, dv: Float, meanLen: Float): Int {
    val len = kotlin.math.hypot(du.toDouble(), dv.toDouble()).toFloat()
    val ratio = (len / meanLen).coerceIn(UV_STRETCH_RATIO_MIN, UV_STRETCH_RATIO_MAX)
    val t = (kotlin.math.abs(ratio - 1f) / UV_STRETCH_DIV).coerceIn(0f, 1f)
    return when {
        t < UV_STRETCH_LOW_T -> 0
        t < UV_STRETCH_MID_T -> 1
        else -> 2
    }
}

private enum class UvGizmoAxis { Free, U, V }

private fun wrapDeltaAngle(delta: Float): Float {
    var d = delta
    val twoPi = (2.0 * PI).toFloat()
    val piF = PI.toFloat()
    while (d > piF) d -= twoPi
    while (d < -piF) d += twoPi
    return d
}

private const val UV_GIZMO_CENTER_SLOP_PX = 3f
private const val UV_GIZMO_ARROW_WING = 0.55f
private const val UV_GIZMO_DOT_RADIUS_PX = 4f

private fun hitTestUvGizmoAxis(pt: Offset, pivot: Offset): UvGizmoAxis {
    val dx = pt.x - pivot.x
    val dy = pt.y - pivot.y
    val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
    val axisRange = UV_GIZMO_CENTER_PX..(UV_GIZMO_LEN_PX + UV_GIZMO_HIT_PX)
    return when {
        dist <= UV_GIZMO_CENTER_PX + UV_GIZMO_CENTER_SLOP_PX -> UvGizmoAxis.Free
        dx in axisRange && kotlin.math.abs(dy) <= UV_GIZMO_HIT_PX -> UvGizmoAxis.U
        -dy in axisRange && kotlin.math.abs(dx) <= UV_GIZMO_HIT_PX -> UvGizmoAxis.V
        else -> UvGizmoAxis.Free
    }
}

private fun DrawScope.drawUvTransformGizmo(pivot: Offset, tool: UvToolKind, activeAxis: UvGizmoAxis?, rotateAngle: Float?) {
    val uColor = if (activeAxis == UvGizmoAxis.U) UV_GIZMO_ACTIVE_COLOR else UV_GIZMO_X_COLOR
    val vColor = if (activeAxis == UvGizmoAxis.V) UV_GIZMO_ACTIVE_COLOR else UV_GIZMO_Y_COLOR
    val uStroke = if (activeAxis == UvGizmoAxis.U) UV_GIZMO_ACTIVE_STROKE_PX else UV_GIZMO_STROKE_PX
    val vStroke = if (activeAxis == UvGizmoAxis.V) UV_GIZMO_ACTIVE_STROKE_PX else UV_GIZMO_STROKE_PX
    when (tool) {
        UvToolKind.Move -> {
            val uEnd = Offset(pivot.x + UV_GIZMO_LEN_PX, pivot.y)
            val vEnd = Offset(pivot.x, pivot.y - UV_GIZMO_LEN_PX)
            val wing = UV_GIZMO_ARROW_PX * UV_GIZMO_ARROW_WING
            drawLine(uColor, pivot, uEnd, strokeWidth = uStroke)
            drawLine(uColor, uEnd, Offset(uEnd.x - UV_GIZMO_ARROW_PX, uEnd.y - wing), strokeWidth = uStroke)
            drawLine(uColor, uEnd, Offset(uEnd.x - UV_GIZMO_ARROW_PX, uEnd.y + wing), strokeWidth = uStroke)
            drawLine(vColor, pivot, vEnd, strokeWidth = vStroke)
            drawLine(vColor, vEnd, Offset(vEnd.x - wing, vEnd.y + UV_GIZMO_ARROW_PX), strokeWidth = vStroke)
            drawLine(vColor, vEnd, Offset(vEnd.x + wing, vEnd.y + UV_GIZMO_ARROW_PX), strokeWidth = vStroke)
            val cColor = if (activeAxis == UvGizmoAxis.Free) UV_GIZMO_ACTIVE_COLOR else UV_GIZMO_CENTER_FILL
            drawCircle(cColor, radius = UV_GIZMO_CENTER_PX, center = pivot, style = Stroke(width = 2f))
        }
        UvToolKind.Rotate -> {
            val ringColor = if (activeAxis != null) UV_GIZMO_ACTIVE_COLOR else UV_GIZMO_RING_COLOR
            val rStroke = if (activeAxis != null) UV_GIZMO_ACTIVE_STROKE_PX else UV_GIZMO_STROKE_PX
            drawCircle(ringColor, radius = UV_GIZMO_RING_PX, center = pivot, style = Stroke(width = rStroke))
            drawLine(ringColor, Offset(pivot.x + UV_GIZMO_TICK_IN, pivot.y), Offset(pivot.x + UV_GIZMO_TICK_OUT, pivot.y), strokeWidth = 2f)
            drawLine(ringColor, Offset(pivot.x - UV_GIZMO_TICK_IN, pivot.y), Offset(pivot.x - UV_GIZMO_TICK_OUT, pivot.y), strokeWidth = 2f)
            drawLine(ringColor, Offset(pivot.x, pivot.y - UV_GIZMO_TICK_IN), Offset(pivot.x, pivot.y - UV_GIZMO_TICK_OUT), strokeWidth = 2f)
            drawLine(ringColor, Offset(pivot.x, pivot.y + UV_GIZMO_TICK_IN), Offset(pivot.x, pivot.y + UV_GIZMO_TICK_OUT), strokeWidth = 2f)
            if (rotateAngle != null) {
                val spoke = Offset(
                    pivot.x + kotlin.math.cos(rotateAngle) * UV_GIZMO_RING_PX,
                    pivot.y + kotlin.math.sin(rotateAngle) * UV_GIZMO_RING_PX,
                )
                drawLine(UV_GIZMO_ACTIVE_COLOR, pivot, spoke, strokeWidth = 2f)
            }
            drawCircle(UV_GIZMO_CENTER_FILL, radius = UV_GIZMO_DOT_RADIUS_PX, center = pivot)
        }
        UvToolKind.Scale -> {
            val uEnd = Offset(pivot.x + UV_GIZMO_LEN_PX, pivot.y)
            val vEnd = Offset(pivot.x, pivot.y - UV_GIZMO_LEN_PX)
            val halfCap = UV_GIZMO_CAP_PX * 0.5f
            drawLine(uColor, pivot, uEnd, strokeWidth = uStroke)
            drawRect(uColor, Offset(uEnd.x - halfCap, uEnd.y - halfCap), Size(UV_GIZMO_CAP_PX, UV_GIZMO_CAP_PX))
            drawLine(vColor, pivot, vEnd, strokeWidth = vStroke)
            drawRect(vColor, Offset(vEnd.x - halfCap, vEnd.y - halfCap), Size(UV_GIZMO_CAP_PX, UV_GIZMO_CAP_PX))
            val cColor = if (activeAxis == UvGizmoAxis.Free) UV_GIZMO_ACTIVE_COLOR else UV_GIZMO_CENTER_FILL
            drawRect(
                cColor,
                Offset(pivot.x - UV_GIZMO_CENTER_PX, pivot.y - UV_GIZMO_CENTER_PX),
                Size(UV_GIZMO_CENTER_PX * 2f, UV_GIZMO_CENTER_PX * 2f),
                style = Stroke(width = 2f),
            )
        }
        else -> Unit
    }
}
