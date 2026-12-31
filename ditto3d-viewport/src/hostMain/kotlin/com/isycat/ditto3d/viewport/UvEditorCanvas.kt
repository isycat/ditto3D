package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DarkColors
import com.isycat.compose.ditto.GridLook
import com.isycat.compose.ditto.gridLine
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.kernel.EditOverlayFlags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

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
    /** Takes back what the drag did since it began. [onTransformFinish] does not follow. */
    val onTransformCancel: () -> Unit = onTransformFinish,
    val onUvSculptDab: (brushKind: Int, u: Float, v: Float, du: Float, dv: Float) -> Unit = { _, _, _, _, _ -> },
)

private val UV_CANVAS_BG = Color(0xFF111118)
private val UV_TILE_BG = Color(0xFF1A1926)
private val UV_CHECKER_A = Color(0xFF212030)
private val UV_CHECKER_B = Color(0xFF2B2A3E)
private val UV_EDGE_COLOR = Color(0xFF9C95C9)
private val UV_SELECTED_EDGE_COLOR = ViewportPalette.accent
private val UV_SEAM_EDGE_COLOR = Color(0xFFFF3838)
private val UV_CUT_EDGE_COLOR = Color(0xFFFF8C3B)
private val UV_SEAM_LINK_AMBIENT_COLOR = Color(0x2B67E8F9)
private val UV_SEAM_LINK_SELECTED_COLOR = Color(0x9938E8FF)
private val UV_SEAM_LINK_HOVER_COLOR = Color(0xB338E8FF)
private val UV_SEAM_CHAIN_HOVER_COLOR = Color(0xCC5CEEFF)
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
private const val UV_STRETCH_DIV = 1.5f
private const val UV_STRETCH_LOW_T = 0.35f
private const val UV_STRETCH_MID_T = 0.70f

private const val MIN_FITTED_TILE_PX = 120f
private const val MIN_ZOOM_PX = 80f
private const val MAX_ZOOM_PX = 32000f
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
private const val SELECTED_DOT_PX = 5f
private const val SEAM_EDGE_STROKE_PX = 2.1f
private const val SEAM_LINK_AMBIENT_STROKE_PX = 1.0f
private const val SEAM_LINK_ACTIVE_STROKE_PX = 1.5f
private const val SEAM_HOVER_EDGE_STROKE_PX = 2.3f
private const val SEAM_HOVER_DOT_RADIUS_PX = 2.6f
private const val SEAM_HOVER_HIT_PX = 10f
private const val SEAM_QUANT_SCALE = 2000f
private const val SEAM_CORNER_COS_LIMIT = 0.788f
private const val SEAM_MIN_LINK_DIST = 0.004f
private const val SEAM_CROSS_LEN_RATIO = 0.72f
private const val SEAM_SAME_LEN_RATIO = 0.78f
private const val SEAM_PAIR_WINDOW = 32
private const val MAX_AMBIENT_SEAM_LINKS = 96
private const val MAX_HOVER_LINK_SAMPLES = 5
private const val MAX_HOVER_ANCHOR_FLOATS = MAX_HOVER_LINK_SAMPLES * 4
private const val SEAM_BEZIER_BOW_FRAC = 0.14f
private const val SEAM_BEZIER_BOW_MAX = 0.045f
private const val SEAM_BEZIER_T1 = 0.33f
private const val SEAM_BEZIER_T2 = 0.67f
private const val SEAM_LINK_LEN_WEIGHT = 2.5f
private const val SEAM_LINK_DIST_WEIGHT = 0.35f
private const val SEAM_LONG_CHAIN_THRESHOLD = 0.28f
private const val SEAM_MAX_SPLIT_EDGES = 12000
private const val UV_KEY_MASK = 0xFFFFFFFFL
private const val UV_KEY_SHIFT = 32
private const val COORDS_PER_PT = 2
private const val MIN_CHAIN_FLOATS = 4
private const val MIN_PAIR_EDGES = 2
private const val JUNCTION_DEGREE = 2
private const val INIT_CHAIN_FLOATS = 16
private const val MIN_CLOSED_SEGS = 3
private const val MIN_SPLIT_LOOP_SEGS = 4
private const val EDGE_HASH_MIX = -7046029254386353131L
private const val SEAM_CHAIN_FLAG_SELECTED = 1
private const val SEAM_CHAIN_FLAG_CLOSED = 2
private const val SEAM_GRID_DIM = 16
private const val SEAM_GRID_CELLS = SEAM_GRID_DIM * SEAM_GRID_DIM
private const val SEAM_GRID_MIN_CHAINS = 16
private const val SEAM_CORNER_COS_SQ = SEAM_CORNER_COS_LIMIT * SEAM_CORNER_COS_LIMIT
private const val SEAM_MIN_LINK_DIST_SQ = SEAM_MIN_LINK_DIST * SEAM_MIN_LINK_DIST
private const val UV_STRETCH_EPS_SQ = UV_STRETCH_EPS * UV_STRETCH_EPS
private val UV_TILE_BORDER_STROKE = Stroke(width = 1.2f)

private val UV_TRANSFORM_TOOLS = setOf(UvToolKind.Move, UvToolKind.Rotate, UvToolKind.Scale)

private class SeamBounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float, val midX: Float, val midY: Float)

private class SeamChain(
    val loopId: Int,
    val pts: FloatArray,
    val segCount: Int,
    val arcLength: Float,
    val bounds: SeamBounds,
    val flags: Int,
) {
    val selected: Boolean get() = (flags and SEAM_CHAIN_FLAG_SELECTED) != 0
    val closed: Boolean get() = (flags and SEAM_CHAIN_FLAG_CLOSED) != 0
}

private class SeamSpatialGrid(val cellStart: IntArray, val cellChains: IntArray)

private class SeamPairIndex(
    val chains: List<SeamChain>,
    val pairOfChain: IntArray,
    val reversedPair: BooleanArray,
    val ambientPath: Path?,
    val selectedPath: Path?,
    val grid: SeamSpatialGrid?,
)

private class UvSeamHoverState {
    var hoveredChain by mutableIntStateOf(-1)
    var builtForPaths: CachedUvPaths? = null
    var builtChain: Int = -2
    val edgePath = Path()
    val linkPath = Path()
    val anchorCoords = FloatArray(MAX_HOVER_ANCHOR_FLOATS)
    var anchorCount: Int = 0
    val hitQuery = SeamHitQuery(0f, 0f, 0f, -1, 0f)
}

private class UvSeamPaths(val cut: Path?, val seam: Path?, val pairs: SeamPairIndex?)

/** What is selected: its lines, the vertices without a selected line, and the point it turns around. */
private class UvSelectionPaths(val lines: Path?, val dots: List<Offset>, val pivotUv: Offset?)

private class CachedUvPaths(
    val normalPath: Path?,
    val stretchPaths: Array<Path?>,
    val seams: UvSeamPaths,
    val selection: UvSelectionPaths,
    val meanLength: Float,
    /** All lines of a layout with too many of them for paths, which are missing then. */
    val wire: UvWire? = null,
)

/** The kinds of lines in a [UvWire] of the UV editor, from the lowest to the topmost. */
private const val LINE_NORMAL = 0
private const val LINE_STRETCH = 1
private const val LINE_CUT = 4
private const val LINE_SEAM = 5
private const val LINE_SELECTED = 6
private const val LINE_DOTS = 7

private val UV_LINE_STYLES = listOf(
    UvLineStyle(UV_EDGE_COLOR.toArgb(), NORMAL_EDGE_STROKE_PX, fades = true),
    UvLineStyle(UV_STRETCH_LOW_COLOR.toArgb(), STRETCH_EDGE_STROKE_PX),
    UvLineStyle(UV_STRETCH_MID_COLOR.toArgb(), STRETCH_EDGE_STROKE_PX),
    UvLineStyle(UV_STRETCH_HIGH_COLOR.toArgb(), STRETCH_EDGE_STROKE_PX),
    UvLineStyle(UV_CUT_EDGE_COLOR.toArgb(), CUT_EDGE_STROKE_PX),
    UvLineStyle(UV_SEAM_EDGE_COLOR.toArgb(), SEAM_EDGE_STROKE_PX),
    UvLineStyle(UV_SELECTED_EDGE_COLOR.toArgb(), SELECTED_EDGE_STROKE_PX),
    UvLineStyle(UV_SELECTED_EDGE_COLOR.toArgb(), SELECTED_DOT_PX),
)

/** What is drawn of [snapshot]. That of a dense layout is made in the background, and what was there stays until then. */
@Composable
private fun uvPathsOf(snapshot: UvOverlaySnapshot?, stretchOverlay: Boolean): CachedUvPaths? {
    val isDense = snapshot != null && snapshot.edgeCount > UvWire.DENSE_EDGES
    val light = remember(snapshot, stretchOverlay) {
        snapshot?.takeIf { !isDense && it.edgeCount > 0 }?.let { buildCachedUvPaths(it, stretchOverlay) }
    }
    val dense by produceState<CachedUvPaths?>(null, snapshot, stretchOverlay) {
        value = snapshot?.takeIf { isDense }?.let { withContext(Dispatchers.Default) { buildDenseUvPaths(it, stretchOverlay) } }
    }
    return if (isDense) dense else light
}

private val UV_CHECKER_PATH: Path = buildUvCheckerPath()
private val UV_GRID_MINOR_PATH: Path = buildUvGridPath(major = false)
private val UV_GRID_MAJOR_PATH: Path = buildUvGridPath(major = true)

/**
 * Interactive RizomUV-grade 2D UV Editor canvas:
 * - Renders UV tiles (`[0..udimTiles] × [0..1]`), optional checker or live painted PBR texture backdrop,
 *   and crisp vector UV edges (normal, seam, and selected islands highlighted in gold).
 * - Middle-drag or right-drag pans; mouse wheel zooms smoothly toward the cursor. Two fingers do both.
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
    /** How strong the lines within the tiles are. At 0 there are none. */
    gridOpacity: Float = GridLook.OPACITY,
    /** What lies over the canvas at its edges. The tiles start out in the room between. */
    clear: PaddingValues = PaddingValues(),
    textureRevision: Long = backdropTexture?.revision ?: 0L,
    texUdimCols: Int = 1,
    texUdimRows: Int = 1,
    contextMenuItems: (() -> List<MenuItem>)? = null,
) {
    val colors = LocalColors.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val clearLeft = with(density) { clear.calculateLeftPadding(direction).toPx() }
    val clearRight = with(density) { clear.calculateRightPadding(direction).toPx() }
    val clearTop = with(density) { clear.calculateTopPadding().toPx() }
    val clearBottom = with(density) { clear.calculateBottomPadding().toPx() }
    val clearAcross = clearLeft + clearRight
    val clearDown = clearTop + clearBottom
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
    val seamHover = remember { UvSeamHoverState() }

    val backdropBitmap = produceState<ImageBitmap?>(null, backdropMode, backdropTexture, textureRevision) {
        if (backdropMode != UvBackdropMode.Texture || backdropTexture == null) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.Default) { backdropTexture.previewBitmap() }
    }.value
    val stretchOverlay = backdropMode == UvBackdropMode.Stretch
    val cachedPaths = uvPathsOf(snapshot, stretchOverlay)

    fun effectiveScale(): Float {
        if (scalePx > 0f) return scalePx
        return min((widthPx - clearAcross) / udimTiles.coerceAtLeast(1), heightPx - clearDown).coerceAtLeast(MIN_FITTED_TILE_PX)
    }

    fun originX(sc: Float): Float = clearLeft + (widthPx - clearAcross - sc * udimTiles.coerceAtLeast(1)) * 0.5f + panX
    fun originY(sc: Float): Float = clearTop + (heightPx - clearDown - sc) * 0.5f + panY

    fun screenToUv(sx: Float, sy: Float): Offset {
        val sc = effectiveScale()
        val ox = originX(sc)
        val oy = originY(sc)
        return Offset((sx - ox) / sc, 1f - (sy - oy) / sc)
    }

    fun panBy(moved: Offset) {
        panX += moved.x
        panY += moved.y
    }

    fun zoomAt(at: Offset, factor: Float) {
        val nextScale = (effectiveScale() * factor).coerceIn(MIN_ZOOM_PX, MAX_ZOOM_PX)
        val under = screenToUv(at.x, at.y)
        scalePx = nextScale
        panX += at.x - under.x * nextScale - originX(nextScale)
        panY += at.y - (1f - under.y) * nextScale - originY(nextScale)
    }

    val wireImage = rememberUvWireImage(cachedPaths?.wire, UV_LINE_STYLES) {
        val sc = effectiveScale()
        UvWireView(originX(sc), originY(sc), sc, widthPx.roundToInt(), heightPx.roundToInt())
    }

    val currentInteractions by rememberUpdatedState(interactions)

    /** Ends a drag that moved something. The tool, the buttons and the canvas itself can all change before the button is lifted. */
    fun finishTransform() {
        if (!transformUndoSent) return
        transformUndoSent = false
        currentInteractions.onTransformFinish()
    }
    DisposableEffect(activeTool) { onDispose { finishTransform() } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(UV_CANVAS_BG)
            .onSizeChanged { sz ->
                widthPx = sz.width.toFloat().coerceAtLeast(1f)
                heightPx = sz.height.toFloat().coerceAtLeast(1f)
            }
            .viewportPointerSteps(
                onPrimaryPress = { info ->
                    contextMenuPos = null
                    finishTransform()
                    val isMarqueeTool = activeTool == UvToolKind.Select ||
                        activeTool == UvToolKind.CutSeam ||
                        activeTool == UvToolKind.WeldSeam
                    if (isMarqueeTool) {
                        marqueeStart = Offset(info.x, info.y)
                        marqueeEnd = Offset(info.x, info.y)
                        gizmoDragging = false
                    } else {
                        val sc = effectiveScale()
                        val pivot = cachedPaths?.selection?.pivotUv?.let { Offset(originX(sc) + it.x * sc, originY(sc) + it.y * sc) }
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
                    finishTransform()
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
                    }
                },
                onExit = { seamHover.hoveredChain = -1 },
                onGiveUp = {
                    if (transformUndoSent) currentInteractions.onTransformCancel()
                    transformUndoSent = false
                    gizmoDragging = false
                    activeGizmoAxis = UvGizmoAxis.Free
                    lastRotateAngle = null
                    marqueeStart = null
                    marqueeEnd = null
                },
                onPinch = { pinch ->
                    panBy(pinch.moved)
                    zoomAt(pinch.at, pinch.zoom)
                },
                onStep = { step ->
                    val sc = effectiveScale()
                    if (step.wheelDeltaY != 0f) zoomAt(Offset(step.x, step.y), WHEEL_ZOOM_BASE.pow(-step.wheelDeltaY))
                    val panButtons = (step.buttons and (PointerSteps.MIDDLE or PointerSteps.SECONDARY)) != 0
                    if (panButtons && (step.deltaX != 0f || step.deltaY != 0f)) {
                        panBy(Offset(step.deltaX, step.deltaY))
                    } else if ((step.buttons and PointerSteps.PRIMARY) != 0 && (step.deltaX != 0f || step.deltaY != 0f)) {
                        seamHover.hoveredChain = -1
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
                                val pivot = cachedPaths?.selection?.pivotUv?.let {
                                    Offset(originX(sc) + it.x * sc, originY(sc) + it.y * sc)
                                }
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
                    } else if (step.buttons == 0 && step.wheelDeltaY == 0f) {
                        val pairIndex = cachedPaths?.seams?.pairs
                        seamHover.hoveredChain = if (pairIndex != null) {
                            val cx = (step.x - originX(sc)) / sc
                            val cy = (step.y - originY(sc)) / sc
                            hitTestSeamChain(pairIndex, cx, cy, SEAM_HOVER_HIT_PX / sc, seamHover.hitQuery)
                        } else {
                            -1
                        }
                    }
                },
            ),
    ) {
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            val sc = effectiveScale()
            val tiles = udimTiles.coerceAtLeast(1)
            val ox = originX(sc)
            val oy = originY(sc)
            val cols = texUdimCols.coerceAtLeast(1)
            val rows = texUdimRows.coerceAtLeast(1)

            val viewW = size.width
            val viewH = size.height
            val rowVisible = oy + sc >= 0f && oy <= viewH
            for (tile in 0 until tiles) {
                val tx = ox + tile * sc
                if (!rowVisible || tx + sc < 0f || tx > viewW) continue
                val tileSrc = if (backdropBitmap != null && tile < cols) {
                    val tw = (backdropBitmap.width / cols).coerceAtLeast(1)
                    val th = (backdropBitmap.height / rows).coerceAtLeast(1)
                    IntOffset(tile * tw, (rows - 1) * th) to IntSize(tw, th)
                } else {
                    null
                }
                drawUvTileBackdrop(tx, oy, sc, backdropMode, backdropBitmap, tileSrc)
                drawUvTileGrid(tx, oy, sc, gridOpacity)
                drawRect(colors.borderStrong, Offset(tx, oy), Size(sc, sc), style = UV_TILE_BORDER_STROKE)
            }

            if (cachedPaths != null) {
                if (cachedPaths.wire != null) with(wireImage) { drawWire(ox, oy, sc) }
                drawCachedUvPaths(cachedPaths, seamHover, Offset(ox, oy), sc, stretchOverlay)
                if (activeTool in UV_TRANSFORM_TOOLS) {
                    cachedPaths.selection.pivotUv?.let { p ->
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
                    drawRect(UV_MARQUEE_BORDER, Offset(left, top), Size(w, h), style = UV_TILE_BORDER_STROKE)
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

private fun DrawScope.drawUvTileGrid(tx: Float, ty: Float, sc: Float, opacity: Float) {
    if (opacity <= 0f) return
    val strokeW = (1f / sc).coerceAtLeast(MIN_UV_STROKE)
    withTransform({
        translate(left = tx, top = ty)
        scale(scaleX = sc, scaleY = sc, pivot = Offset.Zero)
    }) {
        drawPath(UV_GRID_MINOR_PATH, DarkColors.gridLine.copy(alpha = GridLook.thin(opacity)), style = Stroke(width = strokeW))
        drawPath(UV_GRID_MAJOR_PATH, DarkColors.gridLine.copy(alpha = GridLook.strong(opacity)), style = Stroke(width = strokeW))
    }
}

private const val UV_PIVOT_HALF = 0.5f

private const val UV_STRETCH_LOW_LO = 1f - UV_STRETCH_LOW_T * UV_STRETCH_DIV
private const val UV_STRETCH_LOW_HI = 1f + UV_STRETCH_LOW_T * UV_STRETCH_DIV
private const val UV_STRETCH_MID_HI = 1f + UV_STRETCH_MID_T * UV_STRETCH_DIV

private class UvPathBuilder(private val stretchOverlay: Boolean, private val avgLen: Float) {
    private val lowLoSq = (UV_STRETCH_LOW_LO * avgLen).let { it * it }
    private val lowHiSq = (UV_STRETCH_LOW_HI * avgLen).let { it * it }
    private val midHiSq = (UV_STRETCH_MID_HI * avgLen).let { it * it }
    private val paths = arrayOfNulls<Path>(UV_LINE_STYLES.size)
    private val dots = ArrayList<Offset>()
    var minU = Float.POSITIVE_INFINITY
    var maxU = Float.NEGATIVE_INFINITY
    var minV = Float.POSITIVE_INFINITY
    var maxV = Float.NEGATIVE_INFINITY

    /** The kind of line that an edge is drawn as. */
    fun kindOf(u0: Float, v0: Float, u1: Float, v1: Float, flags: Int): Int = when {
        (flags and EditOverlayFlags.EDGE_SELECTED_BIT) != 0 -> {
            includeInPivot(u0, v0)
            includeInPivot(u1, v1)
            LINE_SELECTED
        }
        (flags and EditOverlayFlags.EDGE_SEAM_BIT) != 0 -> LINE_SEAM
        (flags and EditOverlayFlags.EDGE_UV_CUT_BIT) != 0 -> LINE_CUT
        stretchOverlay -> LINE_STRETCH + stretchBucketSq(u1 - u0, v1 - v0)
        else -> LINE_NORMAL
    }

    private fun stretchBucketSq(du: Float, dv: Float): Int {
        val lenSq = du * du + dv * dv
        return when {
            lenSq > lowLoSq && lenSq < lowHiSq -> 0
            lenSq < midHiSq -> 1
            else -> 2
        }
    }

    fun addEdge(u0: Float, v0: Float, u1: Float, v1: Float, flags: Int) {
        val kind = kindOf(u0, v0, u1, v1, flags)
        val target = paths[kind] ?: Path().also { paths[kind] = it }
        target.moveTo(u0, 1f - v0)
        target.lineTo(u1, 1f - v1)
    }

    fun addDots(places: FloatArray) {
        for (at in places.indices step COORDS_PER_PT) {
            includeInPivot(places[at], 1f - places[at + 1])
            dots.add(Offset(places[at], places[at + 1]))
        }
    }

    fun includeInPivot(u: Float, v: Float) {
        minU = min(minU, u)
        maxU = max(maxU, u)
        minV = min(minV, v)
        maxV = max(maxV, v)
    }

    fun build(seamPairs: SeamPairIndex?, wire: UvWire? = null): CachedUvPaths = CachedUvPaths(
        normalPath = paths[LINE_NORMAL],
        stretchPaths = paths.copyOfRange(LINE_STRETCH, LINE_CUT),
        seams = UvSeamPaths(cut = paths[LINE_CUT], seam = paths[LINE_SEAM], pairs = seamPairs),
        selection = UvSelectionPaths(
            lines = paths[LINE_SELECTED],
            dots = dots,
            pivotUv = if (minU <= maxU) Offset(UV_PIVOT_HALF * (minU + maxU), 1f - UV_PIVOT_HALF * (minV + maxV)) else null,
        ),
        meanLength = avgLen,
        wire = wire,
    )
}

private fun buildCachedUvPaths(snapshot: UvOverlaySnapshot, stretchOverlay: Boolean): CachedUvPaths {
    val pairs = snapshot.edgePairs
    val flags = snapshot.edgeFlags
    val count = snapshot.edges
    val builder = UvPathBuilder(stretchOverlay, meanUvEdgeLength(snapshot).coerceAtLeast(UV_STRETCH_EPS))
    for (e in 0 until count) {
        val o = e * UV_EDGE_FLOATS
        builder.addEdge(pairs[o], pairs[o + EDGE_IDX_V0], pairs[o + EDGE_IDX_U1], pairs[o + EDGE_IDX_V1], flags[e].toInt())
    }
    builder.addDots(snapshot.loneVertices())
    val seamPairs = buildSeamPairIndex(pairs, flags, count)
    return builder.build(seamPairs)
}

private fun buildDenseUvPaths(snapshot: UvOverlaySnapshot, stretchOverlay: Boolean): CachedUvPaths {
    val pairs = snapshot.edgePairs
    val flags = snapshot.edgeFlags
    val meanLength = meanUvEdgeLength(snapshot)
    val lone = snapshot.loneVertices()
    val builder = UvPathBuilder(stretchOverlay, meanLength.coerceAtLeast(UV_STRETCH_EPS))
    val wire = UvWire.of(snapshot, UV_LINE_STYLES.size, LINE_DOTS, meanLength, lone) { e ->
        val o = e * UV_EDGE_FLOATS
        builder.kindOf(pairs[o], pairs[o + EDGE_IDX_V0], pairs[o + EDGE_IDX_U1], pairs[o + EDGE_IDX_V1], flags[e].toInt())
    }
    for (at in lone.indices step COORDS_PER_PT) builder.includeInPivot(lone[at], 1f - lone[at + 1])
    return builder.build(buildSeamPairIndex(pairs, flags, snapshot.edges), wire)
}

private val UV_STRETCH_COLORS = arrayOf(UV_STRETCH_LOW_COLOR, UV_STRETCH_MID_COLOR, UV_STRETCH_HIGH_COLOR)

private fun DrawScope.drawCachedUvPaths(
    cached: CachedUvPaths,
    seamHover: UvSeamHoverState,
    origin: Offset,
    sc: Float,
    stretchOverlay: Boolean,
) {
    val invSc = 1f / sc.coerceAtLeast(1f)
    val hoveredIdx = seamHover.hoveredChain
    val pairIndex = cached.seams.pairs
    withTransform({
        translate(left = origin.x, top = origin.y)
        scale(scaleX = sc, scaleY = sc, pivot = Offset.Zero)
    }) {
        pairIndex?.ambientPath?.let {
            drawPath(
                it,
                UV_SEAM_LINK_AMBIENT_COLOR,
                style = Stroke(width = (SEAM_LINK_AMBIENT_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)),
            )
        }
        if (stretchOverlay) {
            val sw = Stroke(width = (STRETCH_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE))
            for (i in cached.stretchPaths.indices) {
                cached.stretchPaths[i]?.let { drawPath(it, UV_STRETCH_COLORS[i], style = sw) }
            }
        } else {
            cached.normalPath?.let {
                val stroke = Stroke(width = (NORMAL_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE))
                drawPath(it, UV_EDGE_COLOR, lineStrength(cached.meanLength * sc), stroke)
            }
        }
        cached.seams.cut?.let {
            drawPath(it, UV_CUT_EDGE_COLOR, style = Stroke(width = (CUT_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)))
        }
        cached.seams.seam?.let {
            drawPath(it, UV_SEAM_EDGE_COLOR, style = Stroke(width = (SEAM_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)))
        }
        cached.selection.lines?.let {
            drawPath(it, UV_SELECTED_EDGE_COLOR, style = Stroke(width = (SELECTED_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)))
        }
        pairIndex?.selectedPath?.let {
            drawPath(
                it,
                UV_SEAM_LINK_SELECTED_COLOR,
                style = Stroke(width = (SEAM_LINK_ACTIVE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)),
            )
        }
        if (cached.selection.dots.isNotEmpty()) {
            drawPoints(cached.selection.dots, PointMode.Points, UV_SELECTED_EDGE_COLOR, SELECTED_DOT_PX * invSc, StrokeCap.Square)
        }
        if (pairIndex != null && hoveredIdx in pairIndex.chains.indices) {
            drawHoveredSeamPair(cached, pairIndex, seamHover, hoveredIdx, invSc)
        }
    }
}

private fun DrawScope.drawHoveredSeamPair(
    cached: CachedUvPaths,
    pairIndex: SeamPairIndex,
    hover: UvSeamHoverState,
    hoveredIdx: Int,
    invSc: Float,
) {
    val twinIdx = pairIndex.pairOfChain[hoveredIdx]
    if (twinIdx < 0) return
    if (hover.builtForPaths !== cached || hover.builtChain != hoveredIdx) {
        rebuildHoveredSeamPaths(pairIndex, hover, hoveredIdx, twinIdx)
        hover.builtForPaths = cached
        hover.builtChain = hoveredIdx
    }
    drawPath(
        hover.edgePath,
        UV_SEAM_CHAIN_HOVER_COLOR,
        style = Stroke(width = (SEAM_HOVER_EDGE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)),
    )
    drawPath(
        hover.linkPath,
        UV_SEAM_LINK_HOVER_COLOR,
        style = Stroke(width = (SEAM_LINK_ACTIVE_STROKE_PX * invSc).coerceAtLeast(MIN_UV_STROKE)),
    )
    val dotR = (SEAM_HOVER_DOT_RADIUS_PX * invSc).coerceAtLeast(MIN_UV_STROKE)
    val coords = hover.anchorCoords
    var idx = 0
    while (idx + 1 < hover.anchorCount) {
        drawCircle(UV_SEAM_CHAIN_HOVER_COLOR, radius = dotR, center = Offset(coords[idx], coords[idx + 1]))
        idx += COORDS_PER_PT
    }
}

private fun rebuildHoveredSeamPaths(pairIndex: SeamPairIndex, hover: UvSeamHoverState, idxA: Int, idxB: Int) {
    hover.edgePath.reset()
    hover.linkPath.reset()
    val chainA = pairIndex.chains[idxA]
    val chainB = pairIndex.chains[idxB]
    appendChainToPath(hover.edgePath, chainA)
    appendChainToPath(hover.edgePath, chainB)
    val reversed = pairIndex.reversedPair[idxA]
    val samples = if (chainA.arcLength >= SEAM_LONG_CHAIN_THRESHOLD) MAX_HOVER_LINK_SAMPLES else 1
    var anchorOut = 0
    for (s in 0 until samples) {
        val t = (s + UV_PIVOT_HALF) / samples
        val tB = if (reversed) 1f - t else t
        val ax = sampleChainCoord(chainA, t, isY = false)
        val ay = sampleChainCoord(chainA, t, isY = true)
        val bx = sampleChainCoord(chainB, tB, isY = false)
        val by = sampleChainCoord(chainB, tB, isY = true)
        appendSeamLinkCurve(hover.linkPath, ax, ay, bx, by)
        if (anchorOut + EDGE_IDX_V1 < hover.anchorCoords.size) {
            hover.anchorCoords[anchorOut] = ax
            hover.anchorCoords[anchorOut + EDGE_IDX_V0] = ay
            hover.anchorCoords[anchorOut + EDGE_IDX_U1] = bx
            hover.anchorCoords[anchorOut + EDGE_IDX_V1] = by
            anchorOut += UV_EDGE_FLOATS
        }
    }
    hover.anchorCount = anchorOut
}

private fun appendChainToPath(path: Path, chain: SeamChain) {
    val pts = chain.pts
    if (pts.size < MIN_CHAIN_FLOATS) return
    path.moveTo(pts[0], pts[1])
    var i = COORDS_PER_PT
    while (i + 1 < pts.size) {
        path.lineTo(pts[i], pts[i + 1])
        i += COORDS_PER_PT
    }
}

private fun sampleChainCoord(chain: SeamChain, t: Float, isY: Boolean): Float {
    val pts = chain.pts
    val segs = chain.segCount
    if (segs <= 0 || pts.size < MIN_CHAIN_FLOATS) return if (isY) chain.bounds.midY else chain.bounds.midX
    val scaled = t.coerceIn(0f, 1f) * segs
    val segIdx = scaled.toInt().coerceIn(0, segs - 1)
    val frac = scaled - segIdx
    val base = segIdx * COORDS_PER_PT + if (isY) 1 else 0
    return pts[base] + (pts[base + COORDS_PER_PT] - pts[base]) * frac
}

private fun appendSeamLinkCurve(path: Path, ax: Float, ay: Float, bx: Float, by: Float) {
    val dx = bx - ax
    val dy = by - ay
    val dist = sqrt(dx * dx + dy * dy)
    if (dist < SEAM_MIN_LINK_DIST) return
    val sign = if (ax + ay <= bx + by) 1f else -1f
    val bow = min(dist * SEAM_BEZIER_BOW_FRAC, SEAM_BEZIER_BOW_MAX) * sign
    val nx = -dy / dist
    val ny = dx / dist
    path.moveTo(ax, ay)
    path.cubicTo(
        ax + dx * SEAM_BEZIER_T1 + nx * bow,
        ay + dy * SEAM_BEZIER_T1 + ny * bow,
        ax + dx * SEAM_BEZIER_T2 + nx * bow,
        ay + dy * SEAM_BEZIER_T2 + ny * bow,
        bx,
        by,
    )
}

private fun quantUvKey(x: Float, y: Float): Long {
    val qx = (x * SEAM_QUANT_SCALE).roundToInt().toLong()
    val qy = (y * SEAM_QUANT_SCALE).roundToInt().toLong()
    return (qx shl UV_KEY_SHIFT) or (qy and UV_KEY_MASK)
}

private class SplitSeamEdges(val coords: FloatArray, val k0: LongArray, val k1: LongArray, val selected: BooleanArray, val count: Int)

private class SeamGraph(
    val split: SplitSeamEdges,
    val v0: IntArray,
    val v1: IntArray,
    val vertCount: Int,
    val adjStart: IntArray,
    val adjEdges: IntArray,
)

private fun collectSplitSeamEdges(pairs: FloatArray, flags: ByteArray, count: Int): SplitSeamEdges? {
    val seamMask = EditOverlayFlags.EDGE_SEAM_BIT or EditOverlayFlags.EDGE_UV_CUT_BIT
    val boundaryBit = EditOverlayFlags.EDGE_BOUNDARY_BIT
    val selBit = EditOverlayFlags.EDGE_SELECTED_BIT
    var rawCount = 0
    for (e in 0 until count) {
        val fl = flags[e].toInt()
        if ((fl and seamMask) != 0 && (fl and boundaryBit) == 0) {
            rawCount++
            if (rawCount > SEAM_MAX_SPLIT_EDGES) return null
        }
    }
    if (rawCount < MIN_PAIR_EDGES) return null
    val hashes = LongArray(rawCount)
    val rawEdges = IntArray(rawCount)
    val rawK0 = LongArray(rawCount)
    val rawK1 = LongArray(rawCount)
    val rawHash = LongArray(rawCount)
    var write = 0
    for (e in 0 until count) {
        val fl = flags[e].toInt()
        if ((fl and seamMask) != 0 && (fl and boundaryBit) == 0) {
            val o = e * UV_EDGE_FLOATS
            val ka = quantUvKey(pairs[o], 1f - pairs[o + EDGE_IDX_V0])
            val kb = quantUvKey(pairs[o + EDGE_IDX_U1], 1f - pairs[o + EDGE_IDX_V1])
            val h = undirectedEdgeHash(ka, kb)
            hashes[write] = h
            rawEdges[write] = e
            rawK0[write] = ka
            rawK1[write] = kb
            rawHash[write] = h
            write++
        }
    }
    hashes.sort()
    val coords = FloatArray(rawCount * UV_EDGE_FLOATS)
    val k0 = LongArray(rawCount)
    val k1 = LongArray(rawCount)
    val sel = BooleanArray(rawCount)
    var out = 0
    for (i in 0 until rawCount) {
        val ka = rawK0[i]
        val kb = rawK1[i]
        if (ka != kb && isUniqueSortedHash(hashes, rawCount, rawHash[i])) {
            val e = rawEdges[i]
            val o = e * UV_EDGE_FLOATS
            val dst = out * UV_EDGE_FLOATS
            coords[dst] = pairs[o]
            coords[dst + EDGE_IDX_V0] = 1f - pairs[o + EDGE_IDX_V0]
            coords[dst + EDGE_IDX_U1] = pairs[o + EDGE_IDX_U1]
            coords[dst + EDGE_IDX_V1] = 1f - pairs[o + EDGE_IDX_V1]
            k0[out] = ka
            k1[out] = kb
            sel[out] = (flags[e].toInt() and selBit) != 0
            out++
        }
    }
    return if (out >= MIN_PAIR_EDGES) SplitSeamEdges(coords, k0, k1, sel, out) else null
}

private fun isUniqueSortedHash(sorted: LongArray, len: Int, key: Long): Boolean {
    val pos = binarySearchLong(sorted, len, key)
    if (pos < 0) return false
    val prevSame = pos > 0 && sorted[pos - 1] == key
    val nextSame = pos + 1 < len && sorted[pos + 1] == key
    return !prevSame && !nextSame
}

private fun binarySearchLong(sorted: LongArray, len: Int, key: Long): Int {
    var lo = 0
    var hi = len - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        val v = sorted[mid]
        when {
            v < key -> lo = mid + 1
            v > key -> hi = mid - 1
            else -> return mid
        }
    }
    return -1
}

private fun undirectedEdgeHash(a: Long, b: Long): Long {
    val lo = min(a, b)
    val hi = max(a, b)
    return (lo * EDGE_HASH_MIX) xor hi
}

private fun buildSeamPairIndex(pairs: FloatArray, flags: ByteArray, count: Int): SeamPairIndex? {
    val split = collectSplitSeamEdges(pairs, flags, count) ?: return null
    val rawChains = traceSeamChains(split)
    if (rawChains.isEmpty()) return null
    val chains = rawChains.toMutableList()
    val order = chains.indices.sortedByDescending { chains[it].arcLength }
    var pairOf = IntArray(chains.size) { -1 }
    var revOf = BooleanArray(chains.size)
    matchSeamChains(chains, order, pairOf, revOf, crossLoopOnly = true)
    matchSeamChains(chains, order, pairOf, revOf, crossLoopOnly = false)
    val expanded = splitUnpairedClosedLoops(chains, pairOf, revOf)
    if (expanded != null) {
        pairOf = expanded.first
        revOf = expanded.second
    }
    return buildSeamConnectorPaths(chains, pairOf, revOf)
}

private fun buildSeamGraph(split: SplitSeamEdges): SeamGraph {
    val n = split.count
    val rawKeys = LongArray(n * COORDS_PER_PT)
    for (i in 0 until n) {
        rawKeys[i * COORDS_PER_PT] = split.k0[i]
        rawKeys[i * COORDS_PER_PT + 1] = split.k1[i]
    }
    rawKeys.sort()
    var unique = 0
    for (i in rawKeys.indices) {
        if (i == 0 || rawKeys[i] != rawKeys[i - 1]) rawKeys[unique++] = rawKeys[i]
    }
    val v0 = IntArray(n)
    val v1 = IntArray(n)
    val deg = IntArray(unique)
    for (i in 0 until n) {
        val a = binarySearchLong(rawKeys, unique, split.k0[i])
        val b = binarySearchLong(rawKeys, unique, split.k1[i])
        v0[i] = a
        v1[i] = b
        deg[a]++
        deg[b]++
    }
    val adjStart = IntArray(unique + 1)
    for (v in 0 until unique) adjStart[v + 1] = adjStart[v] + deg[v]
    val cursor = adjStart.copyOf()
    val adjEdges = IntArray(n * COORDS_PER_PT)
    for (i in 0 until n) {
        adjEdges[cursor[v0[i]]++] = i
        adjEdges[cursor[v1[i]]++] = i
    }
    return SeamGraph(split, v0, v1, unique, adjStart, adjEdges)
}

private fun traceSeamChains(split: SplitSeamEdges): List<SeamChain> {
    val graph = buildSeamGraph(split)
    val loopOfVert = assignSeamLoopIds(graph)
    val isCorner = BooleanArray(graph.vertCount) { isCornerOrJunction(it, graph) }
    val used = BooleanArray(split.count)
    val chains = ArrayList<SeamChain>()
    for (i in 0 until split.count) {
        if (!used[i] && (isCorner[graph.v0[i]] || isCorner[graph.v1[i]])) {
            chains.add(walkSeamChain(i, graph, isCorner, used, loopOfVert))
        }
    }
    for (i in 0 until split.count) {
        if (!used[i]) {
            chains.add(walkSeamChain(i, graph, isCorner, used, loopOfVert))
        }
    }
    return chains
}

private fun assignSeamLoopIds(graph: SeamGraph): IntArray {
    val loopOf = IntArray(graph.vertCount) { -1 }
    val queue = IntArray(graph.vertCount)
    var nextLoop = 0
    for (v in 0 until graph.vertCount) {
        if (loopOf[v] < 0) {
            markSeamLoopBfs(v, nextLoop++, graph, loopOf, queue)
        }
    }
    return loopOf
}

private fun markSeamLoopBfs(start: Int, lid: Int, graph: SeamGraph, loopOf: IntArray, queue: IntArray) {
    var head = 0
    var tail = 0
    loopOf[start] = lid
    queue[tail++] = start
    while (head < tail) {
        val cur = queue[head++]
        for (p in graph.adjStart[cur] until graph.adjStart[cur + 1]) {
            val ei = graph.adjEdges[p]
            val nb = if (graph.v0[ei] == cur) graph.v1[ei] else graph.v0[ei]
            if (loopOf[nb] < 0) {
                loopOf[nb] = lid
                queue[tail++] = nb
            }
        }
    }
}

private fun isCornerOrJunction(v: Int, graph: SeamGraph): Boolean {
    val s = graph.adjStart[v]
    if (graph.adjStart[v + 1] - s != JUNCTION_DEGREE) return true
    val e0 = graph.adjEdges[s]
    val e1 = graph.adjEdges[s + 1]
    val o0 = e0 * UV_EDGE_FLOATS
    val o1 = e1 * UV_EDGE_FLOATS
    val c = graph.split.coords
    val dx0 = if (graph.v0[e0] == v) c[o0 + EDGE_IDX_U1] - c[o0] else c[o0] - c[o0 + EDGE_IDX_U1]
    val dy0 = if (graph.v0[e0] == v) c[o0 + EDGE_IDX_V1] - c[o0 + EDGE_IDX_V0] else c[o0 + EDGE_IDX_V0] - c[o0 + EDGE_IDX_V1]
    val dx1 = if (graph.v0[e1] == v) c[o1 + EDGE_IDX_U1] - c[o1] else c[o1] - c[o1 + EDGE_IDX_U1]
    val dy1 = if (graph.v0[e1] == v) c[o1 + EDGE_IDX_V1] - c[o1 + EDGE_IDX_V0] else c[o1 + EDGE_IDX_V0] - c[o1 + EDGE_IDX_V1]
    val l0Sq = dx0 * dx0 + dy0 * dy0
    val l1Sq = dx1 * dx1 + dy1 * dy1
    if (l0Sq < UV_STRETCH_EPS_SQ || l1Sq < UV_STRETCH_EPS_SQ) return true
    val dot = -(dx0 * dx1 + dy0 * dy1)
    return dot <= 0f || dot * dot < SEAM_CORNER_COS_SQ * (l0Sq * l1Sq)
}

private class SeamCoordBuf(initialCapacity: Int = INIT_CHAIN_FLOATS) {
    private var data = FloatArray(initialCapacity)
    var size: Int = 0
        private set

    fun add2(x: Float, y: Float) {
        if (size + COORDS_PER_PT > data.size) data = data.copyOf(data.size * 2)
        data[size++] = x
        data[size++] = y
    }

    fun toArray(): FloatArray = if (size == data.size) data else data.copyOf(size)
}

private fun appendEdgeStart(ptBuf: SeamCoordBuf, coords: FloatArray, offset: Int, forward: Boolean) {
    if (forward) {
        ptBuf.add2(coords[offset], coords[offset + EDGE_IDX_V0])
        ptBuf.add2(coords[offset + EDGE_IDX_U1], coords[offset + EDGE_IDX_V1])
    } else {
        ptBuf.add2(coords[offset + EDGE_IDX_U1], coords[offset + EDGE_IDX_V1])
        ptBuf.add2(coords[offset], coords[offset + EDGE_IDX_V0])
    }
}

private fun stepChainEdge(ptBuf: SeamCoordBuf, graph: SeamGraph, edge: Int, curV: Int): Int {
    val o = edge * UV_EDGE_FLOATS
    val coords = graph.split.coords
    return if (graph.v0[edge] == curV) {
        ptBuf.add2(coords[o + EDGE_IDX_U1], coords[o + EDGE_IDX_V1])
        graph.v1[edge]
    } else {
        ptBuf.add2(coords[o], coords[o + EDGE_IDX_V0])
        graph.v0[edge]
    }
}

private fun nextUnusedEdge(v: Int, graph: SeamGraph, used: BooleanArray): Int {
    for (p in graph.adjStart[v] until graph.adjStart[v + 1]) {
        val ei = graph.adjEdges[p]
        if (!used[ei]) return ei
    }
    return -1
}

private fun walkSeamChain(startEdge: Int, graph: SeamGraph, isCorner: BooleanArray, used: BooleanArray, loopOfVert: IntArray): SeamChain {
    val split = graph.split
    val startFromV0 = isCorner[graph.v0[startEdge]] || !isCorner[graph.v1[startEdge]]
    val ptBuf = SeamCoordBuf()
    appendEdgeStart(ptBuf, split.coords, startEdge * UV_EDGE_FLOATS, startFromV0)
    var curV = if (startFromV0) graph.v1[startEdge] else graph.v0[startEdge]
    val originV = if (startFromV0) graph.v0[startEdge] else graph.v1[startEdge]
    used[startEdge] = true
    var anySelected = split.selected[startEdge]
    var segCount = 1
    while (!isCorner[curV] && curV != originV) {
        val nextEdge = nextUnusedEdge(curV, graph, used)
        if (nextEdge < 0) break
        used[nextEdge] = true
        anySelected = anySelected || split.selected[nextEdge]
        curV = stepChainEdge(ptBuf, graph, nextEdge, curV)
        segCount++
    }
    return finalizeSeamChain(
        loopId = loopOfVert[originV],
        pts = ptBuf.toArray(),
        segCount = segCount,
        selected = anySelected,
        closed = curV == originV && segCount >= MIN_CLOSED_SEGS,
    )
}

private fun finalizeSeamChain(loopId: Int, pts: FloatArray, segCount: Int, selected: Boolean, closed: Boolean): SeamChain {
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var arcLen = 0f
    var i = 0
    while (i + 1 < pts.size) {
        val x = pts[i]
        val y = pts[i + 1]
        minX = min(minX, x)
        minY = min(minY, y)
        maxX = max(maxX, x)
        maxY = max(maxY, y)
        if (i >= COORDS_PER_PT) {
            val dx = x - pts[i - COORDS_PER_PT]
            val dy = y - pts[i - 1]
            arcLen += sqrt(dx * dx + dy * dy)
        }
        i += COORDS_PER_PT
    }
    val midIdx = (segCount / COORDS_PER_PT) * COORDS_PER_PT
    val midX = pts[midIdx.coerceIn(0, pts.size - COORDS_PER_PT)]
    val midY = pts[(midIdx + 1).coerceIn(1, pts.size - 1)]
    val flags = (if (selected) SEAM_CHAIN_FLAG_SELECTED else 0) or (if (closed) SEAM_CHAIN_FLAG_CLOSED else 0)
    return SeamChain(loopId, pts, segCount, arcLen, SeamBounds(minX, minY, maxX, maxY, midX, midY), flags)
}

private class ChainMatchCtx(
    val chains: List<SeamChain>,
    val order: List<Int>,
    val pairOf: IntArray,
    val crossLoopOnly: Boolean,
    val minRatio: Float,
) {
    private fun scoreTwin(ca: SeamChain, cb: SeamChain, ratio: Float): Float {
        val dx = ca.bounds.midX - cb.bounds.midX
        val dy = ca.bounds.midY - cb.bounds.midY
        val d2 = dx * dx + dy * dy
        if (d2 < SEAM_MIN_LINK_DIST_SQ) return Float.POSITIVE_INFINITY
        val dist = sqrt(d2)
        val segErr = abs(ca.segCount - cb.segCount).toFloat() / max(ca.segCount, cb.segCount).coerceAtLeast(1)
        return (1f - ratio) * SEAM_LINK_LEN_WEIGHT + segErr + dist * SEAM_LINK_DIST_WEIGHT
    }

    fun findBestTwin(posA: Int, a: Int): Int {
        val ca = chains[a]
        val endPos = min(order.size, posA + SEAM_PAIR_WINDOW)
        var bestB = -1
        var bestScore = Float.POSITIVE_INFINITY
        for (posB in (posA + 1) until endPos) {
            val b = order[posB]
            val cb = chains[b]
            val maxL = max(ca.arcLength, cb.arcLength).coerceAtLeast(UV_STRETCH_EPS)
            val ratio = min(ca.arcLength, cb.arcLength) / maxL
            if (ratio < minRatio) break
            val eligible = b != a && pairOf[b] < 0 && (crossLoopOnly != (ca.loopId == cb.loopId))
            if (eligible) {
                val score = scoreTwin(ca, cb, ratio)
                if (score < bestScore) {
                    bestScore = score
                    bestB = b
                }
            }
        }
        return bestB
    }
}

private fun matchSeamChains(chains: List<SeamChain>, order: List<Int>, pairOf: IntArray, revOf: BooleanArray, crossLoopOnly: Boolean) {
    val minRatio = if (crossLoopOnly) SEAM_CROSS_LEN_RATIO else SEAM_SAME_LEN_RATIO
    val ctx = ChainMatchCtx(chains, order, pairOf, crossLoopOnly, minRatio)
    for (posA in order.indices) {
        val a = order[posA]
        if (pairOf[a] < 0) {
            val bestB = ctx.findBestTwin(posA, a)
            if (bestB >= 0) {
                val rev = isTwinReversed(chains[a], chains[bestB])
                pairOf[a] = bestB
                pairOf[bestB] = a
                revOf[a] = rev
                revOf[bestB] = rev
            }
        }
    }
}

private fun isTwinReversed(a: SeamChain, b: SeamChain): Boolean {
    val ap = a.pts
    val bp = b.pts
    val aEnd = ap.size - COORDS_PER_PT
    val bEnd = bp.size - COORDS_PER_PT
    val dFwd = dist2(ap[0], ap[1], bp[0], bp[1]) + dist2(ap[aEnd], ap[aEnd + 1], bp[bEnd], bp[bEnd + 1])
    val dRev = dist2(ap[0], ap[1], bp[bEnd], bp[bEnd + 1]) + dist2(ap[aEnd], ap[aEnd + 1], bp[0], bp[1])
    return dRev < dFwd
}

private fun dist2(ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = ax - bx
    val dy = ay - by
    return dx * dx + dy * dy
}

private fun splitUnpairedClosedLoops(
    chains: MutableList<SeamChain>,
    pairOf: IntArray,
    revOf: BooleanArray,
): Pair<IntArray, BooleanArray>? {
    val toSplit = ArrayList<Int>()
    for (i in chains.indices) {
        if (pairOf[i] < 0 && chains[i].closed && chains[i].segCount >= MIN_SPLIT_LOOP_SEGS) {
            toSplit.add(i)
        }
    }
    if (toSplit.isEmpty()) return null
    val newPair = pairOf.copyOf(chains.size + toSplit.size)
    val newRev = revOf.copyOf(chains.size + toSplit.size)
    for (idx in toSplit) {
        val c = chains[idx]
        val halfSegs = c.segCount / COORDS_PER_PT
        val splitFloat = halfSegs * COORDS_PER_PT
        val ptsA = c.pts.copyOfRange(0, splitFloat + COORDS_PER_PT)
        val ptsB = c.pts.copyOfRange(splitFloat, c.pts.size)
        val chainA = finalizeSeamChain(c.loopId, ptsA, halfSegs, c.selected, closed = false)
        val chainB = finalizeSeamChain(c.loopId, ptsB, c.segCount - halfSegs, c.selected, closed = false)
        val newIdx = chains.size
        chains[idx] = chainA
        chains.add(chainB)
        val rev = isTwinReversed(chainA, chainB)
        newPair[idx] = newIdx
        newPair[newIdx] = idx
        newRev[idx] = rev
        newRev[newIdx] = rev
    }
    return newPair to newRev
}

private fun buildSeamConnectorPaths(chains: List<SeamChain>, pairOf: IntArray, revOf: BooleanArray): SeamPairIndex? {
    val pairsList = ArrayList<Int>()
    for (i in chains.indices) {
        val twin = pairOf[i]
        if (twin > i) pairsList.add(i)
    }
    if (pairsList.isEmpty()) return null
    pairsList.sortByDescending { chains[it].arcLength }
    var ambient: Path? = null
    var selected: Path? = null
    var ambientCount = 0
    for (a in pairsList) {
        val b = pairOf[a]
        val ca = chains[a]
        val cb = chains[b]
        val isSel = ca.selected || cb.selected
        if (isSel) {
            val p = selected ?: Path().also { selected = it }
            appendSeamLinkCurve(p, ca.bounds.midX, ca.bounds.midY, cb.bounds.midX, cb.bounds.midY)
        } else if (ambientCount < MAX_AMBIENT_SEAM_LINKS) {
            val p = ambient ?: Path().also { ambient = it }
            appendSeamLinkCurve(p, ca.bounds.midX, ca.bounds.midY, cb.bounds.midX, cb.bounds.midY)
            ambientCount++
        }
    }
    val grid = if (chains.size > SEAM_GRID_MIN_CHAINS) buildSeamSpatialGrid(chains, pairOf) else null
    return SeamPairIndex(chains, pairOf, revOf, ambient, selected, grid)
}

private fun seamCell(coord: Float): Int = (coord * SEAM_GRID_DIM).toInt().coerceIn(0, SEAM_GRID_DIM - 1)

private fun buildSeamSpatialGrid(chains: List<SeamChain>, pairOf: IntArray): SeamSpatialGrid {
    val counts = IntArray(SEAM_GRID_CELLS)
    for (i in chains.indices) {
        if (pairOf[i] < 0) continue
        val b = chains[i].bounds
        val x0 = seamCell(b.minX)
        val x1 = seamCell(b.maxX)
        val y0 = seamCell(b.minY)
        val y1 = seamCell(b.maxY)
        for (cy in y0..y1) {
            val row = cy * SEAM_GRID_DIM
            for (cx in x0..x1) counts[row + cx]++
        }
    }
    val cellStart = IntArray(SEAM_GRID_CELLS + 1)
    for (c in 0 until SEAM_GRID_CELLS) cellStart[c + 1] = cellStart[c] + counts[c]
    val cursor = cellStart.copyOf()
    val cellChains = IntArray(cellStart[SEAM_GRID_CELLS])
    for (i in chains.indices) {
        if (pairOf[i] < 0) continue
        val b = chains[i].bounds
        val x0 = seamCell(b.minX)
        val x1 = seamCell(b.maxX)
        val y0 = seamCell(b.minY)
        val y1 = seamCell(b.maxY)
        for (cy in y0..y1) {
            val row = cy * SEAM_GRID_DIM
            for (cx in x0..x1) {
                cellChains[cursor[row + cx]++] = i
            }
        }
    }
    return SeamSpatialGrid(cellStart, cellChains)
}

private fun SeamBounds.containsWithin(x: Float, y: Float, radius: Float): Boolean =
    x >= minX - radius && x <= maxX + radius && y >= minY - radius && y <= maxY + radius

private fun isCloserChain(d2: Float, i: Int, bestD2: Float, bestIdx: Int): Boolean {
    if (d2 < bestD2) return true
    return bestIdx >= 0 && d2 == bestD2 && i < bestIdx
}

private class SeamHitQuery(var x: Float, var y: Float, var radius: Float, var index: Int, var distSq: Float)

private fun scanSeamCell(chains: List<SeamChain>, grid: SeamSpatialGrid, cell: Int, query: SeamHitQuery) {
    val start = grid.cellStart[cell]
    val end = grid.cellStart[cell + 1]
    val cellChains = grid.cellChains
    for (p in start until end) {
        val i = cellChains[p]
        if (!chains[i].bounds.containsWithin(query.x, query.y, query.radius)) continue
        val d2 = minDistSqToChain(chains[i].pts, query.x, query.y)
        if (isCloserChain(d2, i, query.distSq, query.index)) {
            query.distSq = d2
            query.index = i
        }
    }
}

private fun hitTestSeamChain(pairIndex: SeamPairIndex, x: Float, y: Float, radius: Float, query: SeamHitQuery): Int {
    val r2 = radius * radius
    val chains = pairIndex.chains
    val grid = pairIndex.grid ?: return hitTestSeamChainLinear(pairIndex, x, y, radius, r2)
    val cx0 = seamCell(x - radius)
    val cx1 = seamCell(x + radius)
    val cy0 = seamCell(y - radius)
    val cy1 = seamCell(y + radius)
    query.x = x
    query.y = y
    query.radius = radius
    query.index = -1
    query.distSq = r2
    for (cy in cy0..cy1) {
        val row = cy * SEAM_GRID_DIM
        for (cx in cx0..cx1) {
            scanSeamCell(chains, grid, row + cx, query)
        }
    }
    return query.index
}

private fun hitTestSeamChainLinear(pairIndex: SeamPairIndex, x: Float, y: Float, radius: Float, r2: Float): Int {
    var bestIdx = -1
    var bestD2 = r2
    val chains = pairIndex.chains
    for (i in chains.indices) {
        if (pairIndex.pairOfChain[i] < 0 || !chains[i].bounds.containsWithin(x, y, radius)) continue
        val d2 = minDistSqToChain(chains[i].pts, x, y)
        if (d2 < bestD2) {
            bestD2 = d2
            bestIdx = i
        }
    }
    return bestIdx
}

private fun minDistSqToChain(pts: FloatArray, px: Float, py: Float): Float {
    var best = Float.POSITIVE_INFINITY
    var i = 0
    while (i + EDGE_IDX_V1 < pts.size) {
        val ax = pts[i]
        val ay = pts[i + EDGE_IDX_V0]
        val dx = pts[i + EDGE_IDX_U1] - ax
        val dy = pts[i + EDGE_IDX_V1] - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 > UV_STRETCH_EPS) (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f) else 0f
        val ex = px - (ax + dx * t)
        val ey = py - (ay + dy * t)
        val d2 = ex * ex + ey * ey
        if (d2 < best) best = d2
        i += COORDS_PER_PT
    }
    return best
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
    val centerLim = UV_GIZMO_CENTER_PX + UV_GIZMO_CENTER_SLOP_PX
    val axisMax = UV_GIZMO_LEN_PX + UV_GIZMO_HIT_PX
    return when {
        dx * dx + dy * dy <= centerLim * centerLim -> UvGizmoAxis.Free
        dx >= UV_GIZMO_CENTER_PX && dx <= axisMax && abs(dy) <= UV_GIZMO_HIT_PX -> UvGizmoAxis.U
        -dy >= UV_GIZMO_CENTER_PX && -dy <= axisMax && abs(dx) <= UV_GIZMO_HIT_PX -> UvGizmoAxis.V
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
