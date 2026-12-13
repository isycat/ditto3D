package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** A direction on the ViewCube (face, edge, or corner) in Y-up world coordinates, each axis -1, 0, or 1. */
data class CubeView(val x: Int, val y: Int, val z: Int) {
    operator fun plus(other: CubeView): CubeView = CubeView(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: CubeView): CubeView = CubeView(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Int): CubeView = CubeView(x * scale, y * scale, z * scale)

    val direction: Vec3 get() = Vec3(x.toFloat(), y.toFloat(), z.toFloat())
}

enum class CubeSpin(val fromDeg: Float, val toDeg: Float, val quarters: Int) {
    ANTICLOCKWISE(SPIN_MIDDLE + SPIN_GAP, SPIN_MIDDLE + SPIN_GAP + SPIN_SWEEP, -1),
    CLOCKWISE(SPIN_MIDDLE - SPIN_GAP, SPIN_MIDDLE - SPIN_GAP - SPIN_SWEEP, 1),
}

/**
 * Interactive 3D ViewCube matching dittoCAD's orientation cube: projected shaded faces with
 * perspective-warped labels, 9 click zones per face (faces, edges, corners), lavender hover
 * highlight, colored X/Y/Z axes with faint occluded runs, and curved quarter-turn spin arrows.
 */
@Composable
fun ViewCube(
    camera: OrbitCamera,
    onLookFrom: (CubeView) -> Unit,
    onSpinQuarter: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onDragOrbit: ((deltaX: Float, deltaY: Float) -> Unit)? = null,
) {
    val latestCamera by rememberUpdatedState(camera)
    ViewCube(
        cameraProvider = { latestCamera },
        onLookFrom = onLookFrom,
        onSpinQuarter = onSpinQuarter,
        modifier = modifier,
        onDragOrbit = onDragOrbit,
    )
}

@Composable
fun ViewCube(
    cameraProvider: () -> OrbitCamera,
    onLookFrom: (CubeView) -> Unit,
    onSpinQuarter: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onDragOrbit: ((deltaX: Float, deltaY: Float) -> Unit)? = null,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val measurer = rememberTextMeasurer()
    var hovered by remember { mutableStateOf<CubeView?>(null) }
    var spinHovered by remember { mutableStateOf<CubeSpin?>(null) }
    var inside by remember { mutableStateOf(false) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val latestCameraProvider by rememberUpdatedState(cameraProvider)
    val labelStyle = remember(type, colors) { type.label.copy(color = colors.text) }
    val faceLayouts = remember(measurer, labelStyle) {
        CUBE_FACES.associateWith { measurer.measure(it.label, labelStyle) }
    }
    val axesSpec = remember(colors) {
        listOf(
            AxisSpec(Vec3.UNIT_X, colors.axisX, "X"),
            AxisSpec(Vec3.UNIT_Y, colors.axisY, "Y"),
            AxisSpec(Vec3.UNIT_Z, colors.axisZ, "Z"),
        )
    }
    val letterLayouts = remember(measurer, type, colors, axesSpec) {
        axesSpec.map { axis ->
            measurer.measure(
                axis.letter,
                type.label.copy(
                    color = axis.color,
                    shadow = Shadow(color = colors.window, offset = Offset.Zero, blurRadius = LETTER_HALO_PX),
                ),
            )
        }
    }
    val paths = remember { Path() to Path() }

    val inputModifier = Modifier
        .onSizeChanged { canvasSize = it }
        .viewportPointerSteps(
            onStep = { step ->
                val w = canvasSize.width.toFloat()
                val h = canvasSize.height.toFloat()
                if (w > 0f && h > 0f) {
                    inside = true
                    val isDragging = (step.buttons and PointerSteps.PRIMARY) != 0 && onDragOrbit != null
                    if (isDragging) {
                        hovered = null
                        spinHovered = null
                        onDragOrbit(step.deltaX, step.deltaY)
                    } else {
                        val at = Offset(step.x, step.y)
                        val spin = spinAt(at, w, h, shown = true)
                        spinHovered = spin
                        hovered = if (spin == null) viewAt(latestCameraProvider(), at, w, h) else null
                    }
                }
            },
            onPrimaryClick = { px, py, _, _ ->
                val w = canvasSize.width.toFloat()
                val h = canvasSize.height.toFloat()
                if (w > 0f && h > 0f) {
                    val at = Offset(px, py)
                    val spin = spinAt(at, w, h, shown = inside)
                    val cam = latestCameraProvider()
                    if (spin != null) {
                        val sign = if (cam.facing().y < 0f) -1 else 1
                        onSpinQuarter(spin.quarters * sign)
                    } else {
                        viewAt(cam, at, w, h)?.let(onLookFrom)
                    }
                }
            },
            onExit = {
                inside = false
                hovered = null
                spinHovered = null
            },
        )

    Canvas(modifier = modifier.size(CUBE_SIZE).graphicsLayer().then(inputModifier)) {
        val sight = CubeSight(latestCameraProvider(), size)
        drawAxisLetters(sight, axesSpec, letterLayouts, behind = true)
        drawVisibleFaces(sight, hovered, faceLayouts, paths, colors)
        drawAxes(sight, axesSpec)
        drawAxisLetters(sight, axesSpec, letterLayouts, behind = false)
        if (inside) {
            for (spin in CubeSpin.entries) {
                val color = if (spin == spinHovered) colors.accent else colors.textSecondary.copy(alpha = SPIN_ALPHA)
                drawSpinArrow(spin, color, SPIN_STROKE.toPx(), SPIN_HEAD.toPx())
            }
        }
    }
}

private data class AxisSpec(val dir: Vec3, val color: Color, val letter: String)

private fun DrawScope.drawAxisLetters(sight: CubeSight, axes: List<AxisSpec>, layouts: List<TextLayoutResult>, behind: Boolean) {
    for (i in axes.indices) {
        val dir = axes[i].dir
        if (hiddenAlong(dir, AXIS_LENGTH + LETTER_GAP, sight.facing) != behind) continue
        val layout = layouts[i]
        val pos = sight.along(dir, AXIS_LENGTH + LETTER_GAP)
        drawText(layout, topLeft = Offset(pos.x - layout.size.width * HALF, pos.y - layout.size.height * HALF))
    }
}

private fun DrawScope.drawVisibleFaces(
    sight: CubeSight,
    hovered: CubeView?,
    faceLayouts: Map<CubeFace, TextLayoutResult>,
    paths: Pair<Path, Path>,
    colors: toolkit.ui.EditorColors,
) {
    val edgeWidth = EDGE_STROKE.toPx()
    for (face in CUBE_FACES) {
        val dot = face.outward.dot(sight.facing)
        if (dot <= FACING_EPS) continue
        val quad = face.onScreen(sight)
        val outline = quad.outline(paths.first)
        drawPath(outline, colors.panelRaised)
        if (hovered != null) {
            val cell = CELLS.firstOrNull { (c, r) -> face.viewOf(c, r) == hovered }
            if (cell != null) {
                drawPath(quad.cell(cell.first, cell.second, paths.second), colors.accent.copy(alpha = LIT_ALPHA))
            }
        }
        drawPath(outline, colors.borderStrong, style = Stroke(edgeWidth))
        val layout = faceLayouts.getValue(face)
        val alpha = (dot * LEGIBILITY).coerceIn(0f, 1f)
        withTransform({ transform(quad.labelMatrix(layout.size.width.toFloat(), layout.size.height.toFloat())) }) {
            drawText(layout, alpha = alpha)
        }
    }
}

private fun DrawScope.drawAxes(sight: CubeSight, axes: List<AxisSpec>) {
    val strokePx = AXIS_STROKE.toPx()
    for (axis in axes) {
        axisStretches(axis.dir, sight.facing) { from, to, faint ->
            drawLine(
                color = axis.color.copy(alpha = if (faint) BEHIND_ALPHA else 1f),
                start = sight.along(axis.dir, from),
                end = sight.along(axis.dir, to),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
        }
    }
}

private fun DrawScope.drawSpinArrow(spin: CubeSpin, color: Color, strokePx: Float, headPx: Float) {
    val points = List(SPIN_STEPS + 1) { step ->
        val deg = spin.fromDeg + (spin.toDeg - spin.fromDeg) * step / SPIN_STEPS
        spinPoint(size, deg)
    }
    for (i in 0 until points.lastIndex) {
        drawLine(color, points[i], points[i + 1], strokePx, cap = StrokeCap.Round)
    }
    val tip = points.last()
    val diff = tip - points[points.lastIndex - 1]
    val len = max(diff.getDistance(), 1e-4f)
    val along = Offset(diff.x / len, diff.y / len)
    val perp = Offset(-along.y, along.x) * (headPx * HEAD_WIDTH_RATIO)
    val base = tip - along * (headPx * HALF)
    val headPath = Path().apply {
        val p0 = tip + along * (headPx * HALF)
        val p1 = base + perp
        val p2 = base - perp
        moveTo(p0.x, p0.y)
        lineTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
        close()
    }
    drawPath(headPath, color)
}

private fun spinPoint(size: Size, degrees: Float): Offset {
    val radians = (degrees / DEGREES_PER_RAD).toFloat()
    val radius = size.minDimension * HALF * SPIN_RADIUS
    return Offset(size.width * HALF + radius * cos(radians), size.height * HALF - radius * sin(radians))
}

internal fun spinAt(at: Offset, width: Float, height: Float, shown: Boolean): CubeSpin? {
    if (!shown) return null
    val half = minOf(width, height) * HALF
    val from = at - Offset(width * HALF, height * HALF)
    if (abs(from.getDistance() / half - SPIN_RADIUS) > SPIN_REACH) return null
    val angle = (atan2(-from.y, from.x) * DEGREES_PER_RAD).toFloat()
    return CubeSpin.entries.firstOrNull { spin ->
        angle in (minOf(spin.fromDeg, spin.toDeg) - SPIN_SLACK)..(maxOf(spin.fromDeg, spin.toDeg) + SPIN_SLACK)
    }
}

internal fun viewAt(camera: OrbitCamera, at: Offset, width: Float, height: Float): CubeView? {
    val sight = CubeSight(camera, Size(width, height))
    for (face in CUBE_FACES) {
        if (face.outward.dot(sight.facing) <= FACING_EPS) continue
        val uv = face.onScreen(sight).fractionsAt(at) ?: continue
        return face.viewOf(band(uv.first), band(uv.second))
    }
    return null
}

private fun band(fraction: Float): Int = BANDS.indexOfFirst { (from, to) -> fraction in from..to }.coerceAtLeast(0)

private class CubeFace(val normal: CubeView, val right: CubeView, val up: CubeView, val label: String) {
    val outward: Vec3 = normal.direction
    private val topLeft = (normal - right + up).direction
    private val topRight = (normal + right + up).direction
    private val bottomLeft = (normal - right - up).direction

    fun viewOf(column: Int, row: Int): CubeView = normal + right * (column - 1) + up * (1 - row)

    fun onScreen(sight: CubeSight): Quad {
        val origin = sight.point(topLeft)
        return Quad(origin, sight.point(topRight) - origin, sight.point(bottomLeft) - origin)
    }
}

private class Quad(val origin: Offset, val across: Offset, val down: Offset) {
    fun at(u: Float, v: Float): Offset = origin + across * u + down * v

    fun outline(path: Path): Path = quadIn(path, at(0f, 0f), at(1f, 0f), at(1f, 1f), at(0f, 1f))

    fun cell(column: Int, row: Int, path: Path): Path {
        val (u0, u1) = BANDS[column]
        val (v0, v1) = BANDS[row]
        return quadIn(path, at(u0, v0), at(u1, v0), at(u1, v1), at(u0, v1))
    }

    fun fractionsAt(point: Offset): Pair<Float, Float>? {
        val det = across.x * down.y - across.y * down.x
        if (abs(det) < EDGE_ON_EPS) return null
        val from = point - origin
        val u = (from.x * down.y - from.y * down.x) / det
        val v = (across.x * from.y - across.y * from.x) / det
        return if (u in 0f..1f && v in 0f..1f) u to v else null
    }

    fun labelMatrix(width: Float, height: Float): Matrix {
        val perUnit = max(width / TEXT_WIDTH, height / TEXT_HEIGHT)
        val corner = at(HALF - width / perUnit * HALF, HALF - height / perUnit * HALF)
        return Matrix().apply {
            values[Matrix.ScaleX] = across.x / perUnit
            values[Matrix.SkewY] = across.y / perUnit
            values[Matrix.SkewX] = down.x / perUnit
            values[Matrix.ScaleY] = down.y / perUnit
            values[Matrix.TranslateX] = corner.x
            values[Matrix.TranslateY] = corner.y
        }
    }
}

private class CubeSight(camera: OrbitCamera, size: Size) {
    val facing: Vec3 = camera.facing()
    private val right = camera.right()
    private val up = camera.up()
    private val center = Offset(size.width * HALF, size.height * HALF)
    private val scale = size.minDimension * HALF / sqrt(3f) * CUBE_FILL

    fun point(p: Vec3): Offset = point(p.x, p.y, p.z)

    fun along(dir: Vec3, dist: Float): Offset = point(
        CORNER.x + dir.x * dist,
        CORNER.y + dir.y * dist,
        CORNER.z + dir.z * dist,
    )

    private fun point(x: Float, y: Float, z: Float): Offset {
        val across = x * right.x + y * right.y + z * right.z
        val upward = x * up.x + y * up.y + z * up.z
        return Offset(center.x + across * scale, center.y - upward * scale)
    }
}

private inline fun axisStretches(dir: Vec3, facing: Vec3, each: (from: Float, to: Float, hidden: Boolean) -> Unit) {
    var start = 0f
    val halfStep = AXIS_LENGTH / AXIS_STEPS * HALF
    var hiding = hiddenAlong(dir, halfStep, facing)
    for (step in 1 until AXIS_STEPS) {
        val from = step * AXIS_LENGTH / AXIS_STEPS
        val faint = hiddenAlong(dir, from + halfStep, facing)
        if (faint != hiding) {
            each(start, from, hiding)
            start = from
            hiding = faint
        }
    }
    each(start, AXIS_LENGTH, hiding)
}

private fun hiddenAlong(dir: Vec3, dist: Float, facing: Vec3): Boolean =
    hidden(CORNER.x + dir.x * dist, CORNER.y + dir.y * dist, CORNER.z + dir.z * dist, facing)

private fun hidden(x: Float, y: Float, z: Float, facing: Vec3): Boolean {
    var near = 0f
    var far = Float.POSITIVE_INFINITY
    for (axis in 0 until 3) {
        val at = when (axis) {
            0 -> x
            1 -> y
            else -> z
        }
        val along = when (axis) {
            0 -> facing.x
            1 -> facing.y
            else -> facing.z
        }
        if (abs(along) < ALONG_FACE_EPS) {
            if (abs(at) >= INSIDE_CUBE) return false
        } else {
            val a = (-INSIDE_CUBE - at) / along
            val b = (INSIDE_CUBE - at) / along
            near = max(near, minOf(a, b))
            far = minOf(far, max(a, b))
        }
    }
    return near < far
}

private fun quadIn(path: Path, a: Offset, b: Offset, c: Offset, d: Offset): Path = path.apply {
    rewind()
    moveTo(a.x, a.y)
    lineTo(b.x, b.y)
    lineTo(c.x, c.y)
    lineTo(d.x, d.y)
    close()
}

// Y-up world convention: Front = +Z, Back = -Z, Right = +X, Left = -X, Top = +Y, Bottom = -Y.
private val CUBE_FACES = listOf(
    CubeFace(CubeView(0, 0, 1), CubeView(1, 0, 0), CubeView(0, 1, 0), "Front"),
    CubeFace(CubeView(0, 0, -1), CubeView(-1, 0, 0), CubeView(0, 1, 0), "Back"),
    CubeFace(CubeView(1, 0, 0), CubeView(0, 0, -1), CubeView(0, 1, 0), "Right"),
    CubeFace(CubeView(-1, 0, 0), CubeView(0, 0, 1), CubeView(0, 1, 0), "Left"),
    CubeFace(CubeView(0, 1, 0), CubeView(1, 0, 0), CubeView(0, 0, -1), "Top"),
    CubeFace(CubeView(0, -1, 0), CubeView(1, 0, 0), CubeView(0, 0, 1), "Bottom"),
)

private const val BAND = 0.22f
private val BANDS = listOf(0f to BAND, BAND to 1f - BAND, 1f - BAND to 1f)
private val CELLS = (0..2).flatMap { col -> (0..2).map { row -> col to row } }
private val CORNER = Vec3(-1f, -1f, -1f)

private val CUBE_SIZE = 120.dp
private val EDGE_STROKE = 1.dp
private val AXIS_STROKE = 2.dp
private val SPIN_STROKE = 2.dp
private val SPIN_HEAD = 7.dp

private const val CUBE_FILL = 0.68f
private const val AXIS_LENGTH = 2.65f
private const val LETTER_GAP = 0.36f
private const val LETTER_HALO_PX = 4f
private const val AXIS_STEPS = 27
private const val BEHIND_ALPHA = 0.28f
private const val INSIDE_CUBE = 0.9999f
private const val ALONG_FACE_EPS = 1e-6f
private const val LIT_ALPHA = 0.52f
private const val HALF = 0.5f
private const val TEXT_WIDTH = 0.64f
private const val TEXT_HEIGHT = 0.30f
private const val LEGIBILITY = 1.85f
private const val FACING_EPS = 1e-5f
private const val EDGE_ON_EPS = 1e-3f

private const val SPIN_RADIUS = 0.78f
private const val SPIN_MIDDLE = 45f
private const val SPIN_GAP = 7f
private const val SPIN_SWEEP = 28f
private const val SPIN_REACH = 0.11f
private const val SPIN_SLACK = 5f
private const val SPIN_STEPS = 12
private const val SPIN_ALPHA = 0.58f
private const val HEAD_WIDTH_RATIO = 0.6f
private const val DEGREES_PER_RAD = 180.0 / PI
